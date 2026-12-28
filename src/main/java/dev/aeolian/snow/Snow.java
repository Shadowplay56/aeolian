package dev.aeolian.snow;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.Climate;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.core.Wind;
import dev.aeolian.core.WorkScheduler;
import dev.aeolian.core.WorldState;
import dev.aeolian.drift.ArrayField;
import dev.aeolian.drift.DriftField;
import dev.aeolian.drift.DriftSolver;
import dev.aeolian.seasons.Seasons;
import dev.aeolian.water.Puddles;
import java.util.SplittableRandom;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Snow falls, drifts, packs down and melts. While nobody is near, all of it is worked out from the temperature alone. */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class Snow {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Aeolian.MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Aeolian.MOD_ID);

    public static final DeferredBlock<ThinIceBlock> THIN_ICE = BLOCKS.registerBlock("thin_ice", ThinIceBlock::new,
            () -> BlockBehaviour.Properties.ofFullCopy(Blocks.ICE).strength(0.2F).sound(SoundType.GLASS).noLootTable());
    static final Supplier<AttachmentType<SnowCover>> COVER = ATTACHMENTS.register("snow_cover",
            () -> AttachmentType.builder(SnowCover::new).serialize(SnowCover.CODEC, cover -> !cover.isEmpty()).build());

    private static final int COLUMNS_PER_STEP = 32;
    /** Neighbours read the same columns, so many at once cost little more than a few. */
    private static final int POLLS_PER_STEP = 64;
    /** After more than this many days, nobody knows what the weather was like in between. */
    private static final double SHORT_VISIT = 1;
    /** Snow doesn't drift for longer than this at once, or a chunk nobody visited for a year would keep the server busy. */
    private static final double MOST_DRIFT_DAYS = 0.25;
    private static final double SIMULATE_SECONDS = 10;
    /** Blocks to look for something that gives shade, */
    private static final int SHADE_REACH = 12;
    /** when the sun stands 30 degrees high. */
    private static final double SUN_SLOPE = 0.58;
    private static final SplittableRandom RANDOM = new SplittableRandom();
    private static final SimplexNoise PATCHES = new SimplexNoise(RandomSource.create(5));
    private static final double PATCH_SCALE = 0.05;
    /** Its multiples spread evenly between whole numbers. */
    private static final double GOLDEN_RATIO = 0.618034;

    private Snow() {}

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ATTACHMENTS.register(modBus);
        Blizzard.register(modBus);
    }

    /** Brings the snow and ice of one chunk up to date, a slice at a time. */
    public static final class Visit implements WorkScheduler.Work {
        private final ServerLevel level;
        private final LevelChunk chunk;
        private final double from;
        private final double to;
        private final double days;
        private final boolean away;
        private final SnowYear year;
        /** What season and hour add to the temperature right now. */
        private final double now;
        private final double season;
        private final Roofs roofs;
        private int column;
        private boolean lake;
        private boolean drifts;
        private int polls = -1;

        /** @param from the day up to which the chunk is already up to date */
        public Visit(ServerLevel level, LevelChunk chunk, double from, double to) {
            this.level = level;
            this.chunk = chunk;
            this.from = from;
            this.to = to;
            days = to - from;
            away = days > SHORT_VISIT;
            year = new SnowYear(Climate::season, from, to);
            season = Climate.season(to);
            now = season + Climate.timeOfDay(to);
            roofs = new Roofs(level, chunk, away);
        }

        @Override
        public boolean step() {
            if (column < 256) {
                SnowField field = new SnowField(level);
                for (int i = 0; i < COLUMNS_PER_STEP; i++, column++) update(field, chunk.getPos().getBlockX(column & 15), chunk.getPos().getBlockZ(column >> 4));
                return false;
            }
            if (lake) {
                lake = false;
                LakeIce.update(level, chunk, from, to, RANDOM);
                return false;
            }
            return drift();
        }

        private void update(SnowField field, int x, int z) {
            AeolianConfig.Preset preset = AeolianConfig.preset();
            SnowField.Column column = field.column(x, z);
            BlockState ground = chunk.getBlockState(column.groundPos());
            if (LakeIce.isLake(ground)) lake = true;
            if (column.layers == 0) field.uncover(column);
            Biome biome = chunk.getNoiseBiome(x >> 2, column.y >> 2, z >> 2).value();
            boolean dry = !biome.hasPrecipitation();
            double place = Climate.place(level, biome, column.y);
            boolean falling = !away && !dry && level.isRaining() && place + now < 0;
            updateTreetop(column, place, !dry && (falling || away));
            if (dry && column.layers == 0) return;

            double fresh = falling ? days * preset.snowPerDay.get() : 0;
            if (field.ground(x, z) != DriftField.Ground.OPEN) {
                if (column.layers > 0 && field.isLit(column)) field.set(column, 0);
                else if (Roofs.isSlope(ground) && RANDOM.nextDouble() < fresh / preset.roofShed.get()) roofs.shed(field, solver(field), column);
                return;
            }
            double melt = preset.snowMelt.get();
            if (place + season > 0 && column.layers > 0) {
                melt *= preset.shadeMelt.get() + (1 - preset.shadeMelt.get()) * sunlight(level, x, column.y, z);
                if (!away) Puddles.pour(chunk, x, z, Math.min(column.layers, melt * (place + season) * days) * preset.meltWater.get());
            }
            double deep = year.snow(column.layers + fresh, place, away && !dry ? preset.snowPerDay.get() * preset.snowyShare.get() : 0, preset.snowSettleDays.get(), melt);
            int layers = roofs.carry(field, column, (int) (deep + patch(x, z)));
            if (layers != column.layers) field.set(column, layers);
            if (column.layers > 0 && place + now < 0) drifts = true;
        }

        /** Rounds up in some patches this time and in others next time. Single columns would look like holes in the snow. */
        private double patch(int x, int z) {
            return Mth.frac(PATCHES.getValue(x * PATCH_SCALE, z * PATCH_SCALE) + GOLDEN_RATIO * Math.floor(to / AeolianServer.DAYS_PER_VISIT));
        }

        /** Evergreen trees turn white. What lies below them is not affected. */
        private void updateTreetop(SnowField.Column column, double place, boolean mayFall) {
            int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, column.x & 15, column.z & 15);
            if (top < column.y) return;
            BlockState leaves = chunk.getBlockState(new BlockPos(column.x, top, column.z));
            if (!(leaves.getBlock() instanceof LeavesBlock)) return;
            BlockPos pos = new BlockPos(column.x, top + 1, column.z);
            BlockState above = chunk.getBlockState(pos);
            boolean white = place + season < 0 && !leaves.is(Seasons.BARE_BRANCHES);
            if (above.is(Blocks.SNOW) && !white && !PlacedBlocks.isPlaced(level, pos)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), AeolianServer.SILENT);
            else if (above.isAir() && white && mayFall) level.setBlock(pos, Blocks.SNOW.defaultBlockState(), AeolianServer.SILENT);
            else return;
            AeolianServer.scheduler().countChanges(1);
        }

        private DriftSolver solver(SnowField field) {
            Wind wind = WorldState.get(level.getServer()).wind(level);
            return new DriftSolver(field, RANDOM, wind.dx(), wind.dz(), DriftSolver.Material.SNOW);
        }

        private boolean drift() {
            if (polls < 0) {
                double usual = AeolianConfig.WIND_STRENGTH.get();
                double sweeps = usual == 0 ? 0 : AeolianConfig.SNOW_SWEEPS_PER_DAY.get() * WorldState.get(level.getServer()).wind(level).strength() / usual;
                polls = drifts ? (int) (Math.min(days, MOST_DRIFT_DAYS) * sweeps * 256 + RANDOM.nextDouble()) : 0;
            }
            DriftSolver solver = solver(new SnowField(level));
            for (int i = 0; i < POLLS_PER_STEP && polls > 0; i++, polls--) {
                solver.poll(chunk.getPos().getBlockX(RANDOM.nextInt(16)), chunk.getPos().getBlockZ(RANDOM.nextInt(16)));
            }
            return polls == 0;
        }
    }

    /** How much of a day's sun gets here, from 0 to 1. It crosses the sky from east to west, so only what stands on those two sides gives shade. */
    static double sunlight(ServerLevel level, int x, int y, int z) {
        // Below evergreen trees not even the noon sun gets through.
        double noon = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) > y + SnowField.DEEPEST / SnowField.FULL ? 0 : 0.5;
        return noon + (isShaded(level, x, y, z, 1) ? 0 : 0.25) + (isShaded(level, x, y, z, -1) ? 0 : 0.25);
    }

    private static boolean isShaded(ServerLevel level, int x, int y, int z, int side) {
        for (int i = 1; i <= SHADE_REACH; i++) if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, x + i * side, z) - y > i * SUN_SLOPE + 1) return true;
        return false;
    }

    /** Lets the wind blow over the snow around a chunk for this many sweeps at once. A debug tool. Returns how many layers moved. */
    public static int simulate(ServerLevel level, ChunkPos center, int chunkRadius, int sweeps) {
        if (!AeolianConfig.enabled(Part.SNOW)) return 0;
        long start = System.nanoTime();
        SnowField field = new SnowField(level);
        int size = (2 * chunkRadius + 1) * 16;
        int fromX = center.getMinBlockX() - chunkRadius * 16;
        int fromZ = center.getMinBlockZ() - chunkRadius * 16;
        ArrayField copy = field.copy(fromX, fromZ, size);
        Wind wind = WorldState.get(level.getServer()).wind(level);
        DriftSolver solver = new DriftSolver(copy, RANDOM, wind.dx(), wind.dz(), DriftSolver.Material.SNOW);
        int moved = 0;
        for (int sweep = 0; sweep < sweeps && (System.nanoTime() - start) / 1e9 < SIMULATE_SECONDS; sweep++) {
            for (int i = size * size; i > 0; i--) if (solver.poll(fromX + RANDOM.nextInt(size), fromZ + RANDOM.nextInt(size))) moved++;
        }
        if (moved > 0) field.apply(copy, fromX, fromZ);
        return moved;
    }

    /** Layers of fallen snow here, for /aeolian debug temperature. */
    public static int depth(ServerLevel level, BlockPos pos) {
        return new SnowField(level).column(pos.getX(), pos.getZ()).layers;
    }

    /** Whoever shovels away the last snow finds the plant that was below it. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onBreak(BreakBlockEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !event.getState().is(Blocks.SNOW) && !event.getState().is(Blocks.SNOW_BLOCK)) return;
        BlockPos pos = event.getPos().immutable();
        AeolianServer.scheduler().submitUrgent(pos, () -> {
            SnowField field = new SnowField(level);
            field.uncover(field.column(pos.getX(), pos.getZ()));
            return true;
        });
    }
}
