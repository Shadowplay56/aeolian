package dev.aeolian.earlygame;

import dev.aeolian.core.AeolianConfig;
import java.util.function.LongPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Deserts have no trees, but every start needs logs. So the land is divided into squares, and each square with any desert in it
 * gets one dead tree: at 7 chunks a side that is one within about 150 blocks.
 */
public final class DeadTreeFeature extends Feature<NoneFeatureConfiguration> {
    DeadTreeFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        ChunkPos chunk = ChunkPos.containing(context.origin());
        BiomeSource biomes = context.chunkGenerator().getBiomeSource();
        Climate.Sampler climate = level.getLevel().getChunkSource().randomState().sampler();
        LongPredicate isDesert = pos -> biomes.getNoiseBiome(QuartPos.fromBlock(ChunkPos.getX(pos) * 16 + 8), QuartPos.fromBlock(80), QuartPos.fromBlock(ChunkPos.getZ(pos) * 16 + 8), climate).is(Biomes.DESERT);
        if (!isChosen(level.getSeed(), chunk.x(), chunk.z(), AeolianConfig.preset().deadTreeSpacing.get(), isDesert)) return false;

        RandomSource random = context.random();
        for (int tries = 0; tries < 32; tries++) {
            int x = chunk.getMinBlockX() + random.nextInt(16);
            int z = chunk.getMinBlockZ() + random.nextInt(16);
            BlockPos ground = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1, z);
            if (level.getBlockState(ground).is(BlockTags.SAND) && level.getFluidState(ground.above()).isEmpty()) {
                grow(level, ground.above(), random);
                return true;
            }
        }
        return false;
    }

    /** Whether this chunk has the tree of its square: the first desert chunk in an order that only depends on the seed. */
    static boolean isChosen(long seed, int chunkX, int chunkZ, int spacing, LongPredicate isDesert) {
        int fromX = Math.floorDiv(chunkX, spacing) * spacing;
        int fromZ = Math.floorDiv(chunkZ, spacing) * spacing;
        long own = rank(seed, chunkX, chunkZ);
        if (!isDesert.test(ChunkPos.pack(chunkX, chunkZ))) return false;
        for (int x = fromX; x < fromX + spacing; x++) {
            for (int z = fromZ; z < fromZ + spacing; z++) {
                if (rank(seed, x, z) < own && isDesert.test(ChunkPos.pack(x, z))) return false;
            }
        }
        return true;
    }

    private static long rank(long seed, int x, int z) {
        return it.unimi.dsi.fastutil.HashCommon.murmurHash3(seed ^ ChunkPos.pack(x, z));
    }

    private void grow(WorldGenLevel level, BlockPos foot, RandomSource random) {
        BlockState trunk = Blocks.STRIPPED_OAK_WOOD.defaultBlockState();
        int height = 4 + random.nextInt(3);
        for (int y = 0; y < height; y++) setBlock(level, foot.above(y), trunk);
        Direction first = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        for (int i = 0; i < 3; i++) {
            Direction side = i == 0 ? first : i == 1 ? first.getOpposite() : first.getClockWise();
            BlockPos branch = foot.above(height - 1 - i).relative(side);
            if (level.isEmptyBlock(branch)) setBlock(level, branch, trunk.setValue(RotatedPillarBlock.AXIS, side.getAxis()));
            if (i == 0 && level.isEmptyBlock(branch.relative(side).above())) setBlock(level, branch.relative(side).above(), trunk);
        }
    }
}
