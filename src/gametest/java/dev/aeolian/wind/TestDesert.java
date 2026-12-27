package dev.aeolian.wind;

import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/** A square desert on a sandstone plate high above the test world, with a rim that is not desert. Each test uses its own far-away spot. */
final class TestDesert {
    static final int FLOOR = 64;
    static final int TOP = 140;
    private static final int SILENT = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE;

    final ServerLevel level;
    final Dunes dunes;
    final int chunks;
    final int size;
    final int x0;
    final int z0;
    private final GameTestHelper helper;

    TestDesert(GameTestHelper helper, int spot, int chunks) {
        this.helper = helper;
        this.level = helper.getLevel();
        this.dunes = Dunes.of(level);
        this.chunks = chunks;
        this.size = chunks * 16;
        this.x0 = 16000 + spot * 1600;
        this.z0 = 16000;
        for (int x = -1; x <= chunks; x++) for (int z = -1; z <= chunks; z++) level.setChunkForced((x0 >> 4) + x, (z0 >> 4) + z, true);
    }

    /** Waits for the chunks, then lays down the given number of sand blocks. */
    GameTestSequence whenReady(int sand, ResourceKey<Biome> biome) {
        return whenReady(sand, biome, biome);
    }

    /** The left half of the sand is yellow, the right half red. */
    GameTestSequence whenReady(int sand, ResourceKey<Biome> left, ResourceKey<Biome> right) {
        return helper.startSequence().thenWaitUntil(() -> {
            for (int x = -1; x <= chunks; x++) {
                for (int z = -1; z <= chunks; z++) {
                    helper.assertTrue(level.shouldTickBlocksAt(ChunkPos.pack((x0 >> 4) + x, (z0 >> 4) + z)), "waiting for chunks");
                }
            }
        }).thenExecute(() -> {
            var biomes = level.registryAccess().lookupOrThrow(Registries.BIOME);
            for (int x = -1; x <= chunks; x++) {
                for (int z = -1; z <= chunks; z++) {
                    boolean rim = x < 0 || z < 0 || x == chunks || z == chunks;
                    LevelChunk chunk = level.getChunk((x0 >> 4) + x, (z0 >> 4) + z);
                    var holder = biomes.getOrThrow(rim ? Biomes.PLAINS : x < chunks / 2 ? left : right);
                    chunk.fillBiomesFromNoise((qx, qy, qz, sampler) -> holder, level.getChunkSource().randomState().sampler());
                    dunes.infos.remove(chunk.getPos().pack());
                }
            }
            for (int x = -16; x < size + 16; x++) {
                for (int z = -16; z < size + 16; z++) {
                    boolean rim = x < 0 || z < 0 || x >= size || z >= size;
                    set(x, FLOOR - 1, z, Blocks.SANDSTONE.defaultBlockState());
                    for (int y = 0; y < sand && !rim; y++) set(x, FLOOR + y, z, (x < size / 2 ? Blocks.SAND : Blocks.RED_SAND).defaultBlockState());
                }
            }
        });
    }

    BlockPos pos(int x, int y, int z) {
        return new BlockPos(x0 + x, y, z0 + z);
    }

    void set(int x, int y, int z, BlockState state) {
        level.setBlock(pos(x, y, z), state, SILENT);
    }

    BlockState get(int x, int y, int z) {
        return level.getBlockState(pos(x, y, z));
    }

    int count(Predicate<BlockState> what) {
        int count = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = -16; x < size + 16; x++) {
            for (int z = -16; z < size + 16; z++) {
                LevelChunk chunk = level.getChunk((x0 + x) >> 4, (z0 + z) >> 4);
                for (int y = FLOOR - 8; y < TOP; y++) if (what.test(chunk.getBlockState(cursor.set(x0 + x, y, z0 + z)))) count++;
            }
        }
        return count;
    }

    int surface(int x, int z) {
        return dunes.view().surface(x0 + x, z0 + z);
    }

    Dunes.Result simulate(int sweeps) {
        return dunes.simulate(new ChunkPos((x0 >> 4) + chunks / 2, (z0 >> 4) + chunks / 2), chunks / 2 + 2, sweeps);
    }

    void release() {
        for (int x = -1; x <= chunks; x++) for (int z = -1; z <= chunks; z++) level.setChunkForced((x0 >> 4) + x, (z0 >> 4) + z, false);
    }
}
