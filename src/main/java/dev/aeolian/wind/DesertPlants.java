package dev.aeolian.wind;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.ChunkData;
import dev.aeolian.core.DriftedSand;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.core.SandAge;
import dev.aeolian.drift.DriftField;
import java.util.List;
import java.util.random.RandomGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** Dead bushes and cacti slowly come back on sand that lies still, up to about as many as new land has. */
final class DesertPlants {
    private static final int TRIES = 32;

    private DesertPlants() {}

    /**
     * Catches up to the given time on the wind's clock.
     *
     * @param area the dune chunks around this one, itself included. Plants grow in clusters, so one chunk alone says little about how many there are.
     */
    static void regrow(ServerLevel level, SandField field, LevelChunk chunk, List<LevelChunk> area, double windDay, RandomGenerator random) {
        SandAge age = chunk.getData(ChunkData.SAND_AGE);
        age.notAfter(windDay);
        double days = windDay - age.regrownUntil;
        age.regrownUntil = windDay;
        chunk.markUnsaved();
        if (!(days > 0)) return; // also when this chunk was never looked at before
        // At most its own full set at once, or a chunk nobody visited for a year would make up for all its neighbours.
        double share = Math.min(1, days / AeolianConfig.preset().plantRegrowDays.get());
        for (Block plant : new Block[] {Blocks.DEAD_BUSH, Blocks.CACTUS}) {
            int growing = (int) (usual(level, chunk, plant) * share + random.nextDouble());
            if (growing == 0) continue;
            double missing = 0;
            for (LevelChunk other : area) missing += usual(level, other, plant) - count(other, plant);
            grow(level, field, chunk, age, windDay, plant, Math.min(growing, (int) Math.round(missing)), random);
        }
    }

    /** How many of this plant new land has per chunk. */
    private static double usual(ServerLevel level, LevelChunk chunk, Block plant) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        boolean badlands = level.getBiome(chunk.getPos().getMiddleBlockPosition(level.getSeaLevel())).is(BiomeTags.IS_BADLANDS);
        if (plant == Blocks.CACTUS) return (badlands ? preset.badlandsCactiPerChunk : preset.cactiPerChunk).get();
        return (badlands ? preset.badlandsBushesPerChunk : preset.bushesPerChunk).get();
    }

    private static int count(LevelChunk chunk, Block plant) {
        int count = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 256; i++) {
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, i & 15, i >> 4) + 1;
            // A bush stands on the surface. A cactus is solid, so it is the surface, and it survives below a dune.
            boolean found = chunk.getBlockState(cursor.set(i & 15, y, i >> 4)).is(plant);
            do found |= chunk.getBlockState(cursor.set(i & 15, --y, i >> 4)).is(plant);
            while (DriftedSand.isSand(chunk.getBlockState(cursor)));
            if (found) count++;
        }
        return count;
    }

    private static void grow(ServerLevel level, SandField field, LevelChunk chunk, SandAge age, double windDay, Block plant, int amount, RandomGenerator random) {
        int stillDays = AeolianConfig.preset().plantStillDays.get();
        for (int tries = amount * TRIES; amount > 0 && tries > 0; tries--) {
            int x = chunk.getPos().getMinBlockX() + random.nextInt(16);
            int z = chunk.getPos().getMinBlockZ() + random.nextInt(16);
            if (age.stillDays(x, z, windDay) < stillDays || field.ground(x, z) != DriftField.Ground.OPEN) continue;
            BlockPos pos = new BlockPos(x, field.surface(x, z), z);
            BlockState state = plant.defaultBlockState();
            // Blown sand on a village street is not natural ground, it only looks like it.
            if (!DriftedSand.isSand(level.getBlockState(pos.below())) || DriftedSand.get(chunk, x, z) > 0 || PlacedBlocks.isBuilt(level, pos.below())
                    || !state.canSurvive(level, pos) || !field.place(pos, state)) continue;
            amount--;
        }
    }
}
