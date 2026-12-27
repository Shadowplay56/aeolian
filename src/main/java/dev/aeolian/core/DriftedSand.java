package dev.aeolian.core;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import java.nio.ByteBuffer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Counts how many blocks of blown sand lie on ground whose own sand must stay: structure pieces and land outside the dune biomes.
 * That way wind can uncover a village again without digging into its floor, and a beach next to a desert stays a beach.
 *
 * <p>shortcut: only sand dug by players is counted off, so after an explosion the wind may take as much of the floor instead.
 * Count explosions too if villages visibly suffer.
 */
public final class DriftedSand {
    static final MapCodec<DriftedSand> CODEC = Codec.BYTE_BUFFER.xmap(DriftedSand::new, sand -> ByteBuffer.wrap(sand.counts)).fieldOf("counts");

    private final byte[] counts = new byte[256];

    DriftedSand() {}

    private DriftedSand(ByteBuffer saved) {
        saved.get(counts, 0, Math.min(counts.length, saved.remaining()));
    }

    boolean isEmpty() {
        for (byte count : counts) if (count != 0) return false;
        return true;
    }

    private static int index(int x, int z) {
        return (z & 15) << 4 | x & 15;
    }

    public static int get(LevelChunk chunk, int x, int z) {
        DriftedSand sand = chunk.getExistingDataOrNull(ChunkData.DRIFTED);
        return sand == null ? 0 : sand.counts[index(x, z)] & 255;
    }

    public static void add(LevelChunk chunk, int x, int z, int change) {
        byte[] counts = chunk.getData(ChunkData.DRIFTED).counts;
        counts[index(x, z)] = (byte) Math.clamp((counts[index(x, z)] & 255) + change, 0, 255);
        chunk.markUnsaved();
    }

    public static boolean isSand(BlockState state) {
        return state.is(Blocks.SAND) || state.is(Blocks.RED_SAND);
    }

    /** Whether this block is blown sand lying on top of such ground. */
    static boolean isDrifted(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
        if (chunk == null || !isSand(chunk.getBlockState(pos))) return false;
        return pos.getY() > chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX() & 15, pos.getZ() & 15) - get(chunk, pos.getX(), pos.getZ());
    }

    /** Called when a player digs this block away. */
    static void forget(ServerLevel level, BlockPos pos) {
        if (isDrifted(level, pos)) add(level.getChunkAt(pos), pos.getX(), pos.getZ(), -1);
    }
}
