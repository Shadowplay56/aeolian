package dev.aeolian.seasons;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.ChunkData;
import dev.aeolian.core.Climate;
import dev.aeolian.core.WorkScheduler;
import dev.aeolian.core.Wind;
import dev.aeolian.core.WorldState;
import dev.aeolian.drift.DriftSolver;
import it.unimi.dsi.fastutil.HashCommon;
import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;

/**
 * Leaves fall in autumn and come back in spring. Which ones are gone depends only on the day, the place and the block, so a chunk
 * that was not loaded for a year needs no history. What has fallen drifts with the wind and rots when it is warm.
 */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class Leaves {
    private static final int CHANGES_PER_STEP = 64;
    private static final int POLLS_PER_STEP = 8;
    private static final int LANDINGS = 4;
    /** Leaves don't drift for longer than this at once, or a chunk nobody visited for a year would keep the server busy. */
    private static final double MOST_DRIFT_DAYS = 0.25;
    private static final double SIMULATE_SECONDS = 10;
    private static final SplittableRandom RANDOM = new SplittableRandom();

    private Leaves() {}

    /** Brings the leaves of one chunk up to date, a slice at a time. */
    public static final class Visit implements WorkScheduler.Work {
        private final ServerLevel level;
        private final long chunkPos;
        private final double day;
        private final LeafYear year;
        private boolean started;
        private int section;
        private int block;
        private boolean piles;
        private double days;
        private int polls = -1;

        public Visit(ServerLevel level, long chunkPos, double day) {
            this.level = level;
            this.chunkPos = chunkPos;
            this.day = day;
            this.year = Seasons.leafYear(day);
        }

        @Override
        public boolean step() {
            LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(chunkPos), ChunkPos.getZ(chunkPos));
            if (chunk == null) return true;
            if (!started) {
                started = true;
                days = Math.max(0, day - chunk.getData(ChunkData.LAST_DAY));
                rot(chunk);
                chunk.setData(ChunkData.LAST_DAY, day);
                return false;
            }
            while (section < chunk.getSectionsCount()) if (update(chunk)) return false;
            return drift(chunk);
        }

        private void rot(LevelChunk chunk) {
            LeafField field = new LeafField(level);
            double[] seasons = seasonsSince();
            double halfLife = AeolianConfig.preset().pileHalfLife.get();
            for (int i = 0; i < 256; i++) {
                int x = chunk.getPos().getBlockX(i & 15);
                int z = chunk.getPos().getBlockZ(i >> 4);
                int layers = field.layers(x, z);
                if (layers == 0) continue;
                piles = true;
                int y = field.surface(x, z) / LeafPileBlock.FULL;
                double place = Climate.place(level, chunk.getNoiseBiome(x >> 2, y >> 2, z >> 2).value(), y);
                int left = (int) (layers * Math.pow(0.5, warmDays(place, seasons) / halfLife) + RANDOM.nextDouble());
                if (left < layers) field.remove(x, z, layers - left);
            }
        }

        /** What the season added on each day since the last visit, at most for one year. */
        private double[] seasonsSince() {
            double[] seasons = new double[(int) Math.clamp(Math.ceil(days), 1, 4 * AeolianConfig.DAYS_PER_SEASON.get())];
            for (int back = 0; back < seasons.length; back++) seasons[back] = Climate.season(day - back);
            return seasons;
        }

        /** How many days above freezing this place had since the last visit. */
        private double warmDays(double place, double[] seasons) {
            int warm = 0;
            for (double season : seasons) if (place + season > 0) warm++;
            return Math.min(days, seasons.length) * warm / seasons.length;
        }

        /** Works on one section. Returns false if there was nothing to look at. */
        private boolean update(LevelChunk chunk) {
            LevelChunkSection blocks = chunk.getSection(section);
            int minY = chunk.getSectionYFromSectionIndex(section) << 4;
            if (block == 0 && (blocks.hasOnlyAir() || !needsWork(blocks, minY))) {
                section++;
                return false;
            }
            LeafField field = new LeafField(level);
            Wind wind = WorldState.get(level.getServer()).wind(level);
            DriftSolver solver = new DriftSolver(field, RANDOM, wind.dx(), wind.dz(), DriftSolver.Material.LEAVES);
            int changes = 0;
            for (; block < 4096; block++) {
                if (changes == CHANGES_PER_STEP) return true;
                int x = block & 15;
                int z = block >> 4 & 15;
                int y = block >> 8;
                BlockState state = blocks.getBlockState(x, y, z);
                Tree tree = Tree.of(state);
                boolean bare = state.is(Seasons.BARE_BRANCHES);
                if (tree == null && !bare) continue;
                double share = year.bare(Climate.place(level, blocks.getNoiseBiome(x >> 2, y >> 2, z >> 2).value(), minY + y));
                BlockPos pos = chunk.getPos().getBlockAt(x, minY + y, z);
                if (isGone(pos, share) == bare) continue;
                level.setBlock(pos, bare ? BareBranchesBlock.leavesOf(state) : BareBranchesBlock.from(state, tree), LeafField.SILENT);
                AeolianServer.scheduler().countChanges(1);
                changes++;
                // In spring, what is still missing fell months ago.
                if (!bare && (!year.warming() || share == 1)) fall(field, solver, wind, pos, tree, share);
            }
            block = 0;
            section++;
            return true;
        }

        private boolean needsWork(LevelChunkSection blocks, int minY) {
            double[] range = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
            blocks.getBiomes().getAll(biome -> {
                range[0] = Math.min(range[0], Climate.place(level, biome.value(), minY + 15));
                range[1] = Math.max(range[1], Climate.place(level, biome.value(), minY));
            });
            boolean someGone = year.bare(range[0]) > 0;
            boolean someThere = year.bare(range[1]) < 1;
            return blocks.maybeHas(state -> someThere && state.is(Seasons.BARE_BRANCHES) || someGone && Tree.of(state) != null);
        }

        private void fall(LeafField field, DriftSolver solver, Wind wind, BlockPos pos, Tree tree, double share) {
            if (share < 1) {
                level.sendParticles(ColorParticleOption.create(ParticleTypes.TINTED_LEAVES, 0xFF000000 | tree.autumn), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 1, 0.3, 0, 0.3, 0);
            }
            if (RANDOM.nextDouble() >= AeolianConfig.preset().pilePerLeaf.get()) return;
            int ground = field.surface(pos.getX(), pos.getZ()) / LeafPileBlock.FULL;
            // Grass takes no leaves, so a leaf looks for a free spot.
            for (int i = 0; i < LANDINGS; i++) {
                double blown = Math.max(0, pos.getY() - ground) * wind.strength() * RANDOM.nextDouble(1.5);
                int x = pos.getX() + (int) Math.round(blown * wind.dx()) + RANDOM.nextInt(-1, 2);
                int z = pos.getZ() + (int) Math.round(blown * wind.dz()) + RANDOM.nextInt(-1, 2);
                // The surface may be a roof or a cliff above the tree.
                if (field.surface(x, z) > pos.getY() * LeafPileBlock.FULL || !solver.add(x, z)) continue;
                piles = true;
                return;
            }
        }

        private boolean drift(LevelChunk chunk) {
            WorldState state = WorldState.get(level.getServer());
            Wind wind = state.wind(level);
            if (polls < 0) {
                double usual = AeolianConfig.WIND_STRENGTH.get();
                double sweeps = usual == 0 ? 0 : AeolianConfig.LEAF_SWEEPS_PER_DAY.get() * wind.strength() / usual;
                polls = piles ? (int) (Math.min(days, MOST_DRIFT_DAYS) * sweeps * 256 + RANDOM.nextDouble()) : 0;
            }
            DriftSolver solver = new DriftSolver(new LeafField(level), RANDOM, wind.dx(), wind.dz(), DriftSolver.Material.LEAVES);
            for (int i = 0; i < POLLS_PER_STEP && polls > 0; i++, polls--) {
                solver.poll(chunk.getPos().getBlockX(RANDOM.nextInt(16)), chunk.getPos().getBlockZ(RANDOM.nextInt(16)));
            }
            return polls == 0;
        }
    }

    /** Every leaf has its own moment to fall and to come back. */
    static boolean isGone(BlockPos pos, double share) {
        return (HashCommon.mix(pos.asLong()) >>> 11) * 0x1.0p-53 < share;
    }

    /** Lets the wind blow over the fallen leaves around a chunk for this many sweeps at once. A debug tool. Returns how many moved. */
    public static int simulate(ServerLevel level, ChunkPos center, int chunkRadius, int sweeps) {
        long start = System.nanoTime();
        LeafField field = new LeafField(level);
        Wind wind = WorldState.get(level.getServer()).wind(level);
        DriftSolver solver = new DriftSolver(field, RANDOM, wind.dx(), wind.dz(), DriftSolver.Material.LEAVES);
        int size = (2 * chunkRadius + 1) * 16;
        int moved = 0;
        for (int sweep = 0; sweep < sweeps && (System.nanoTime() - start) / 1e9 < SIMULATE_SECONDS; sweep++) {
            for (int i = size * size; i > 0; i--) {
                if (solver.poll(center.getMinBlockX() - chunkRadius * 16 + RANDOM.nextInt(size), center.getMinBlockZ() - chunkRadius * 16 + RANDOM.nextInt(size))) moved++;
            }
        }
        return moved;
    }

    @SubscribeEvent
    static void onFall(LivingFallEvent event) {
        LivingEntity entity = event.getEntity();
        if (!LeafPileBlock.isFull(entity.level().getBlockState(entity.blockPosition()))) return;
        event.setDamageMultiplier(0);
        entity.level().playSound(null, entity.blockPosition(), SoundEvents.AZALEA_LEAVES_FALL, SoundSource.BLOCKS, 1, 0.8F);
    }
}
