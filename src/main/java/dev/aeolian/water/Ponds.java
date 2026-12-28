package dev.aeolian.water;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.ChunkData;
import dev.aeolian.core.Climate;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.core.WorkScheduler;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.VanillaGameEvent;
import net.neoforged.neoforge.event.level.block.CreateFluidSourceEvent;
import org.jspecify.annotations.Nullable;

/**
 * Small natural ponds lose their water layer by layer when it is dry, and get it back. A layer goes as a whole, or the game would fill it up again.
 * How many layers are gone follows from {@link Climate#dryness}. Only where the water was has to be remembered.
 */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class Ponds implements WorkScheduler.Work {
    private final ServerLevel level;
    private final LevelChunk chunk;

    public Ponds(ServerLevel level, LevelChunk chunk) {
        this.level = level;
        this.chunk = chunk;
    }

    /** One layer of each pond. */
    @Override
    public boolean step() {
        return !fill() && !dry();
    }

    /** Layers that should be gone from ponds around here. */
    private double missing(BlockPos pos) {
        return AeolianConfig.enabled(Part.WATER) ? Climate.dryness(level, pos) * AeolianConfig.preset().pondLayers.get() : 0;
    }

    private boolean dry() {
        // Only the biome differs within a chunk, and this is just to save work.
        if (missing(chunk.getPos().getMiddleBlockPosition(level.getSeaLevel())) < 0.5) return false;
        int most = AeolianConfig.preset().pondSize.get();
        Set<BlockPos> seen = new HashSet<>();
        boolean changed = false;
        for (int i = 0; i < 256; i++) {
            BlockPos pos = chunk.getPos().getBlockAt(i & 15, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, i & 15, i >> 4), i >> 4);
            if (seen.contains(pos) || !isSource(level, pos)) continue;
            Set<BlockPos> layer = connected(pos, most, seen, next -> isSource(level, next));
            if (layer == null || missing(Collections.min(layer)) < 1 + layersAbove(layer) || !isPond(layer)) continue;
            layer.forEach(this::remove);
            layer.forEach(this::wakeStreams);
            changed = true;
        }
        return changed;
    }

    private boolean fill() {
        PlacedBlocks.Marks dried = chunk.getExistingDataOrNull(ChunkData.DRIED);
        if (dried == null || dried.isEmpty()) return false;
        Set<BlockPos> seen = new HashSet<>();
        boolean changed = false;
        for (int section : dried.sections()) {
            for (BlockPos pos : dried.in(chunk.getPos(), section)) {
                if (seen.contains(pos)) continue;
                Set<BlockPos> layer = connected(pos, Integer.MAX_VALUE, seen, this::isDried);
                if (layer == null) continue;
                // The deepest layer comes first.
                if (layer.stream().anyMatch(at -> isDried(at.below())) || missing(Collections.min(layer)) >= 1 + layersAbove(layer)) continue;
                layer.forEach(this::putBack);
                changed = true;
            }
        }
        return changed;
    }

    /** All blocks beside each other for which this is true, which are {@code seen} then. Null if there are more than {@code most}. */
    private static @Nullable Set<BlockPos> connected(BlockPos start, int most, Set<BlockPos> seen, Predicate<BlockPos> belongs) {
        Set<BlockPos> found = new LinkedHashSet<>(Set.of(start));
        ArrayDeque<BlockPos> open = new ArrayDeque<>(found);
        boolean large = false;
        while (!open.isEmpty() && !large) {
            BlockPos pos = open.poll();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = pos.relative(side);
                if (!belongs.test(next) || !found.add(next)) continue;
                open.add(next);
                // Small ones are always seen as a whole, so this is the rest of a large one.
                large |= found.size() > most || seen.contains(next);
            }
        }
        seen.addAll(found);
        return large ? null : found;
    }

    /** Whether nobody has made this water, it is all there is at this height, and no field needs it. */
    private boolean isPond(Collection<BlockPos> layer) {
        int poured = 0;
        for (BlockPos pos : layer) {
            // Part of a deeper lake, or it goes on where nobody can see.
            if (isSource(level, pos.above()) || PlacedBlocks.isBuilt(level, pos)) return false;
            if (isMarked(level, pos, ChunkData.POURED)) poured++;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = pos.relative(side);
                if (chunkAt(level, next) == null || level.getBlockState(next).is(Blocks.FARMLAND)) return false;
            }
        }
        return poured * 2 < layer.size();
    }

    private int layersAbove(Collection<BlockPos> layer) {
        int most = 0;
        for (BlockPos pos : layer) {
            int above = 0;
            while (isDried(pos.above(above + 1))) above++;
            most = Math.max(most, above);
        }
        return most;
    }

    private void remove(BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        mark(level, pos, ChunkData.DRIED, true);
        set(pos, state.hasProperty(BlockStateProperties.WATERLOGGED) ? state.setValue(BlockStateProperties.WATERLOGGED, false) : Blocks.AIR.defaultBlockState());
        if (!level.getBlockState(pos.above()).is(Blocks.LILY_PAD)) return;
        // It sinks with the water, down to the bed of the pond.
        set(pos.above(), Blocks.AIR.defaultBlockState());
        set(pos, Blocks.LILY_PAD.defaultBlockState());
    }

    private void putBack(BlockPos pos) {
        mark(level, pos, ChunkData.DRIED, false);
        BlockState state = level.getBlockState(pos);
        if (state.is(Blocks.LILY_PAD) && level.getBlockState(pos.above()).isAir()) set(pos.above(), state);
        if (state.hasProperty(BlockStateProperties.WATERLOGGED)) set(pos, state.setValue(BlockStateProperties.WATERLOGGED, true));
        else if (state.canBeReplaced() || state.is(Blocks.LILY_PAD)) set(pos, Blocks.WATER.defaultBlockState());
        else return;
        // Somebody may have dug into the bank meanwhile.
        FluidState water = level.getFluidState(pos);
        level.scheduleTick(pos, water.getType(), water.getType().getTickDelay(level));
    }

    private void set(BlockPos pos, BlockState state) {
        level.setBlock(pos, state, AeolianServer.SILENT);
        AeolianServer.scheduler().countChanges(1);
    }

    /** What flowed out of the pond runs dry. */
    private void wakeStreams(BlockPos pos) {
        for (Direction side : Direction.values()) {
            BlockPos next = pos.relative(side);
            FluidState fluid = level.getFluidState(next);
            if (!fluid.isEmpty() && !fluid.isSource()) level.scheduleTick(next, fluid.getType(), fluid.getType().getTickDelay(level));
        }
    }

    private boolean isDried(BlockPos pos) {
        return isMarked(level, pos, ChunkData.DRIED);
    }

    private static boolean isSource(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = chunkAt(level, pos);
        if (chunk == null) return false;
        FluidState fluid = chunk.getFluidState(pos);
        return fluid.isSource() && fluid.is(FluidTags.WATER);
    }

    private static @Nullable LevelChunk chunkAt(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    private static boolean isMarked(ServerLevel level, BlockPos pos, Supplier<AttachmentType<PlacedBlocks.Marks>> marks) {
        LevelChunk chunk = chunkAt(level, pos);
        PlacedBlocks.Marks data = chunk == null ? null : chunk.getExistingDataOrNull(marks);
        return data != null && data.get(pos);
    }

    private static void mark(ServerLevel level, BlockPos pos, Supplier<AttachmentType<PlacedBlocks.Marks>> marks, boolean marked) {
        LevelChunk chunk = chunkAt(level, pos);
        if (chunk == null) return;
        chunk.getData(marks).set(pos, marked);
        chunk.markUnsaved();
    }

    /** Buckets don't tell the placed blocks about their water. */
    @SubscribeEvent
    static void onPour(VanillaGameEvent event) {
        if (!event.getVanillaEvent().is(GameEvent.FLUID_PLACE) || !(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = BlockPos.containing(event.getEventPosition());
        if (isSource(level, pos)) mark(level, pos, ChunkData.POURED, true);
    }

    /** Two buckets can fill a whole basin. The game asks this about the water beside the block it wants to fill. */
    @SubscribeEvent
    static void onNewSource(CreateFluidSourceEvent event) {
        ServerLevel level = event.getLevel();
        if (!isMarked(level, event.getPos(), ChunkData.POURED)) return;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos next = event.getPos().relative(side);
            if (level.getFluidState(next).is(FluidTags.WATER) && !level.getFluidState(next).isSource()) mark(level, next, ChunkData.POURED, true);
        }
    }
}
