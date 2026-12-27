package dev.aeolian.snow;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.Climate;
import dev.aeolian.core.PlacedBlocks;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.random.RandomGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/**
 * Ice on lakes and rivers. How thick it should be follows from the frost of this winter and the distance to the shore, so nothing
 * has to be remembered. Thickness 3 and 4 are the game's own ice.
 */
final class LakeIce {
    private static final int THICKEST = 4;
    /** A hole freezes over again by this many steps per day. */
    private static final double STEPS_PER_DAY = 2;

    private LakeIce() {}

    static boolean isLake(BlockState surface) {
        return surface.is(Blocks.WATER) && surface.getFluidState().isSource() || surface.is(Snow.THIN_ICE) || surface.is(Blocks.ICE);
    }

    /** Water plants and bubbles that reach the surface don't freeze, but they are no shore either. */
    private static boolean isShore(BlockState surface) {
        return !isLake(surface) && (!surface.getFluidState().is(FluidTags.WATER) || surface.blocksMotion());
    }

    private static int thickness(BlockState surface) {
        return surface.is(Snow.THIN_ICE) ? surface.getValue(ThinIceBlock.THICKNESS) : surface.is(Blocks.ICE) ? ThinIceBlock.THICKEST + 1 : 0;
    }

    static void update(ServerLevel level, LevelChunk chunk, double from, double to, RandomGenerator random) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        int reach = preset.iceReach.get();
        int size = 16 + 2 * reach;
        int[] shore = distanceToShore(level, chunk, reach, size);
        SnowYear year = new SnowYear(Climate::season, to - 4 * AeolianConfig.DAYS_PER_SEASON.get(), to);
        double most = THICKEST * preset.iceFrost.get() + reach * preset.iceShoreLead.get();
        Map<Biome, Double> frosts = new IdentityHashMap<>();
        double days = to - from;
        for (int i = 0; i < 256; i++) {
            int x = i & 15;
            int z = i >> 4;
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos pos = chunk.getPos().getBlockAt(x, y, z);
            BlockState now = chunk.getBlockState(pos);
            if (!isLake(now)) continue;
            Biome biome = chunk.getNoiseBiome(pos.getX() >> 2, y >> 2, pos.getZ() >> 2).value();
            double place = Climate.place(level, biome, y);
            double frost = frosts.computeIfAbsent(biome, b -> year.frost(place, preset.iceThaw.get(), most));
            int distance = shore[(z + reach) * size + x + reach];
            boolean coldAllYear = place <= 0;
            int wanted = 0;
            if (coldAllYear || distance <= reach) {
                wanted = Math.clamp((int) Math.floor((frost - (coldAllYear ? 0 : (distance - 1) * preset.iceShoreLead.get())) / preset.iceFrost.get()), 0, ThinIceBlock.THICKEST + 1);
            }
            int thickness = thickness(now);
            if (thickness != wanted && level.getBrightness(LightLayer.BLOCK, pos.above()) >= preset.snowLight.get()) wanted = 0;
            if (thickness == wanted) continue;
            int steps = (int) (days * STEPS_PER_DAY + random.nextDouble());
            int next = thickness + Math.clamp(wanted - thickness, -steps, steps);
            if (next == thickness || PlacedBlocks.isPlaced(level, pos)) continue;
            // Never freeze a swimmer or a boat in. Things that float there are pushed up.
            if (thickness == 0 && !level.getEntities((Entity) null, new AABB(pos), entity -> !(entity instanceof ItemEntity)).isEmpty()) continue;
            level.setBlock(pos, ice(next), AeolianServer.SILENT);
            AeolianServer.scheduler().countChanges(1);
        }
    }

    private static BlockState ice(int thickness) {
        return thickness == 0 ? Blocks.WATER.defaultBlockState() : thickness > ThinIceBlock.THICKEST ? Blocks.ICE.defaultBlockState()
                : Snow.THIN_ICE.get().defaultBlockState().setValue(ThinIceBlock.THICKNESS, thickness);
    }

    /** Steps to the nearest land for each column of the chunk and a margin around it. More than {@code reach} means far out. */
    private static int[] distanceToShore(ServerLevel level, LevelChunk chunk, int reach, int size) {
        int[] distance = new int[size * size];
        IntArrayFIFOQueue open = new IntArrayFIFOQueue();
        int fromX = chunk.getPos().getMinBlockX() - reach;
        int fromZ = chunk.getPos().getMinBlockZ() - reach;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        LevelChunk near = chunk;
        for (int i = 0; i < distance.length; i++) {
            int x = fromX + i % size;
            int z = fromZ + i / size;
            int chunkX = SectionPos.blockToSectionCoord(x);
            int chunkZ = SectionPos.blockToSectionCoord(z);
            if (near == null || near.getPos().x() != chunkX || near.getPos().z() != chunkZ) near = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            distance[i] = reach + 1;
            // Land that is not loaded can't be seen, so it counts as water.
            if (near == null || !isShore(near.getBlockState(cursor.set(x, near.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15), z)))) continue;
            distance[i] = 0;
            open.enqueue(i);
        }
        while (!open.isEmpty()) {
            int i = open.dequeueInt();
            if (distance[i] == reach) continue;
            int x = i % size;
            if (x > 0) spread(distance, open, i, i - 1);
            if (x < size - 1) spread(distance, open, i, i + 1);
            if (i >= size) spread(distance, open, i, i - size);
            if (i < distance.length - size) spread(distance, open, i, i + size);
        }
        return distance;
    }

    private static void spread(int[] distance, IntArrayFIFOQueue open, int from, int to) {
        if (distance[to] <= distance[from] + 1) return;
        distance[to] = distance[from] + 1;
        open.enqueue(to);
    }
}
