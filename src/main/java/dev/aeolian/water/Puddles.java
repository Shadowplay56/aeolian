package dev.aeolian.water;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.Climate;
import dev.aeolian.core.WorkScheduler;
import dev.aeolian.snow.SnowField;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jspecify.annotations.Nullable;

/**
 * Rain and melted snow. Every column has an amount of water, in eighths of a block, which runs downhill, soaks away and dries up.
 * It never becomes a water source.
 */
public final class Puddles {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Aeolian.MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Aeolian.MOD_ID);

    public static final DeferredBlock<PuddleBlock> PUDDLE = BLOCKS.registerBlock("puddle", PuddleBlock::new, () -> BlockBehaviour.Properties.of()
            .replaceable().noCollision().instabreak().noOcclusion().noLootTable().sound(SoundType.WET_SPONGE).pushReaction(PushReaction.DESTROY));
    private static final Supplier<AttachmentType<PuddleMap>> MAP = ATTACHMENTS.register("puddles",
            () -> AttachmentType.builder(PuddleMap::new).serialize(PuddleMap.CODEC, map -> !map.isEmpty()).build());

    /** After more than this many days, whatever stood here is long gone. */
    private static final double SHORT_VISIT = 1;
    private static final double HOURS_PER_DAY = 24;
    /** From this much water on, a puddle looks one, two or three deep. */
    private static final double[] VISIBLE = {2, 3.5, 5};
    /** A muddy path is a path again below this. */
    private static final double DRY = 0.5;
    /** Flat ground is not quite flat, or it would be wet everywhere or nowhere. From the deepest hollow to the highest bump, in eighths of a block. Less than one block, or a bump could dam a ditch. */
    private static final double RELIEF = 7;
    private static final double RELIEF_SCALE = 0.11;
    private static final SimplexNoise BUMPS = new SimplexNoise(RandomSource.create(7));
    /** More than one block of water seeps away. Pits would stay wet for weeks, and two chunks could hand it to each other forever. */
    private static final double MOST = 8;
    private static final int HINT_REACH = 24;

    private Puddles() {}

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ATTACHMENTS.register(modBus);
    }

    /** Adds water to this column. */
    public static void pour(LevelChunk chunk, int x, int z, double amount) {
        if (!AeolianConfig.enabled(Part.WATER) || amount <= 0) return;
        PuddleMap map = chunk.getData(MAP);
        map.set(x, z, map.water(x, z) + amount);
        chunk.markUnsaved();
    }

    /** Water on the ground here, in eighths of a block. */
    public static double water(ServerLevel level, BlockPos pos) {
        PuddleMap map = map(level, pos.getX(), pos.getZ());
        return map == null ? 0 : map.water(pos.getX(), pos.getZ());
    }

    private static @Nullable PuddleMap map(ServerLevel level, int x, int z) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
        return chunk == null ? null : chunk.getExistingDataOrNull(MAP);
    }

    static boolean canStandOn(BlockGetter level, BlockPos pos, BlockState ground) {
        return ground.is(Blocks.DIRT_PATH) || ground.is(Blocks.FARMLAND) || ground.is(Blocks.MUD)
                || !ground.is(BlockTags.LOGS) && !isDrain(ground) && Block.isFaceFull(ground.getCollisionShape(level, pos), Direction.UP);
    }

    private static boolean isDrain(BlockState surface) {
        return !surface.getFluidState().isEmpty() || surface.is(BlockTags.ICE);
    }

    private static boolean isSoil(BlockState ground) {
        return ground.is(BlockTags.DIRT) || ground.is(BlockTags.SAND) || ground.is(Blocks.GRAVEL) || ground.is(Blocks.FARMLAND) || ground.is(Blocks.DIRT_PATH) || ground.is(Blocks.MUD) || ground.is(BlockTags.LEAVES);
    }

    /** Lets the water of one chunk run, soak away and dry up, a slice at a time. */
    public static final class Visit implements WorkScheduler.Work {
        /** One column of the neighbours on each side, so that water runs on into them. */
        private static final int SIZE = 18;
        private static final int ROWS_PER_STEP = 6;
        private static final int COLUMNS_PER_STEP = 64;
        private static final int PASSES = 8;

        private final ServerLevel level;
        private final LevelChunk chunk;
        private final double days;
        /** What season and hour add to the temperature right now. */
        private final double now;
        private final boolean rain;
        /** Nobody was here for a while, or the module is off. */
        private final boolean gone;
        private final WaterFlow flow = new WaterFlow(SIZE);
        private int row;
        private boolean ran;
        private int column;

        /** @param from the day up to which the chunk is already up to date */
        public Visit(ServerLevel level, LevelChunk chunk, double from, double to) {
            this.level = level;
            this.chunk = chunk;
            days = to - from;
            now = Climate.season(to) + Climate.timeOfDay(to);
            gone = days > SHORT_VISIT || !AeolianConfig.enabled(Part.WATER);
            rain = !gone && level.isRaining();
        }

        @Override
        public boolean step() {
            PuddleMap map = chunk.getExistingDataOrNull(MAP);
            if (!rain && (map == null || map.isEmpty())) return true;
            if (row < SIZE) {
                SnowField field = new SnowField(level);
                for (int i = 0; i < ROWS_PER_STEP; i++, row++) for (int x = 0; x < SIZE; x++) read(field, x, row);
                return false;
            }
            if (!ran) {
                ran = true;
                if (!gone) flow.run(PASSES);
                for (int i = 0; i < SIZE * SIZE; i++) write(i % SIZE, i / SIZE);
                return false;
            }
            SnowField field = new SnowField(level);
            for (int i = 0; i < COLUMNS_PER_STEP; i++, column++) show(field, chunk.getPos().getBlockX(column & 15), chunk.getPos().getBlockZ(column >> 4));
            return column == 256;
        }

        private int blockX(int x) {
            return chunk.getPos().getMinBlockX() + x - 1;
        }

        private int blockZ(int z) {
            return chunk.getPos().getMinBlockZ() + z - 1;
        }

        private void read(SnowField field, int x, int z) {
            int i = x + z * SIZE;
            SnowField.Column at = field.column(blockX(x), blockZ(z));
            if (at.chunk == null) {
                flow.ground[i] = Double.NaN;
                return;
            }
            flow.ground[i] = at.y * 8 + RELIEF / 2 * BUMPS.getValue(at.x * RELIEF_SCALE, at.z * RELIEF_SCALE);
            flow.drain[i] = isDrain(at.chunk.getBlockState(at.groundPos()));
            PuddleMap map = at.chunk.getExistingDataOrNull(MAP);
            if (map != null) {
                flow.water[i] = map.water(at.x, at.z);
                if (at.chunk != chunk) {
                    flow.exit[i] = map.way(at.x, at.z);
                    flow.exitRim[i] = map.rim(at.x, at.z);
                }
            }
            if (!rain || at.chunk != chunk) return;
            Biome biome = chunk.getNoiseBiome(at.x >> 2, at.y >> 2, at.z >> 2).value();
            if (biome.hasPrecipitation() && Climate.place(level, biome, at.y) + now >= 0) flow.water[i] += AeolianConfig.preset().rainWater.get() * days;
        }

        private void write(int x, int z) {
            double water = Math.min(MOST, flow.water[x + z * SIZE]);
            boolean inside = x > 0 && z > 0 && x < SIZE - 1 && z < SIZE - 1;
            LevelChunk to = inside ? chunk : level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(blockX(x)), SectionPos.blockToSectionCoord(blockZ(z)));
            if (to == null || water == 0 && !inside && to.getExistingDataOrNull(MAP) == null) return;
            to.getData(MAP).set(blockX(x), blockZ(z), water);
            if (inside) to.getData(MAP).setWay(blockX(x), blockZ(z), flow.way[x + z * SIZE], flow.rim[x + z * SIZE]);
            to.markUnsaved();
        }

        /** Soaks away, dries up, and shows what is left. */
        private void show(SnowField field, int x, int z) {
            AeolianConfig.Preset preset = AeolianConfig.preset();
            PuddleMap map = chunk.getData(MAP);
            SnowField.Column at = field.column(x, z);
            BlockPos ground = at.groundPos();
            BlockState soil = chunk.getBlockState(ground);
            Biome biome = chunk.getNoiseBiome(x >> 2, at.y >> 2, z >> 2).value();
            double degrees = Climate.place(level, biome, at.y) + now;
            double water = map.water(x, z);
            if (gone) water = 0;
            else if (degrees > 0) water = Math.max(0, water - days * ((isSoil(soil) ? preset.soak.get() : 0) + (rain ? 0 : preset.evaporation.get() * degrees)));
            map.set(x, z, water);

            boolean deep = water >= preset.deepWater.get();
            if (deep && soil.is(Blocks.DIRT_PATH)) {
                map.setMuddyPath(x, z, true);
                change(ground, Blocks.MUD.defaultBlockState());
            } else if (water < DRY && map.isMuddyPath(x, z)) {
                map.setMuddyPath(x, z, false);
                if (soil.is(Blocks.MUD)) change(ground, Blocks.DIRT_PATH.defaultBlockState());
            }
            BlockPos pos = ground.above();
            BlockState here = chunk.getBlockState(pos);
            if (deep && here.is(BlockTags.CROPS)) drown(pos);
            else if (here.isAir() || here.is(PUDDLE)) {
                int depth = 0;
                while (depth < VISIBLE.length && water >= VISIBLE[depth]) depth++;
                BlockState puddle = depth > 0 && biome.hasPrecipitation() && canStandOn(level, ground, soil) ? PUDDLE.get().defaultBlockState().setValue(PuddleBlock.DEPTH, depth) : Blocks.AIR.defaultBlockState();
                if (puddle != here) change(pos, puddle);
            }
        }

        private void change(BlockPos pos, BlockState state) {
            level.setBlock(pos, state, AeolianServer.SILENT);
            AeolianServer.scheduler().countChanges(1);
        }

        private void drown(BlockPos crop) {
            level.sendParticles(ParticleTypes.SPLASH, crop.getX() + 0.5, crop.getY() + 0.1, crop.getZ() + 0.5, 6, 0.3, 0, 0.3, 0);
            double kept = Math.pow(1 - AeolianConfig.preset().drowning.get(), days * HOURS_PER_DAY);
            if (level.getRandom().nextDouble() < kept) return;
            level.destroyBlock(crop, true);
            level.playSound(null, crop, SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, 0.4F, 1);
            for (ServerPlayer player : level.players()) {
                if (player.blockPosition().closerThan(crop, HINT_REACH)) player.sendOverlayMessage(Component.translatable("aeolian.water.drowning"));
            }
        }
    }
}
