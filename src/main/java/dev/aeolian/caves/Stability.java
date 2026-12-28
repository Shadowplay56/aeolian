package dev.aeolian.caves;

import dev.aeolian.core.AeolianConfig;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

/**
 * Tells which rock ceilings hold: those near a wall, a pillar or a support beam. It only reads blocks, so the client can show the same
 * answer as the server. What isn't loaded counts as solid rock.
 */
public final class Stability {
    /** Beams carry an uneven ceiling, this many blocks higher or lower than the rock right above them. */
    private static final int UNEVEN = 2;
    /** How far above and below to look for beams. */
    private static final int BEAMS_ABOVE = 16;
    private static final int BEAMS_BELOW = 8;

    private final Level level;
    /** What stood here before, for a look back at how it was. */
    private final Map<BlockPos, BlockState> before;
    private final int reach = AeolianConfig.preset().supportReach.get();
    private final int wallHeight = AeolianConfig.preset().supportWall.get();
    private final int beamSpan = AeolianConfig.preset().beamSpan.get();
    /** Lying beams with something to rest on at both ends. */
    private final Set<BlockPos> beams = new HashSet<>();

    private @Nullable ChunkAccess chunk;
    private long chunkPos = Long.MIN_VALUE;

    /** Looks at the ceilings in this box as they are now. */
    public Stability(Level level, BoundingBox box) {
        this(level, box, Map.of());
    }

    Stability(Level level, BoundingBox box, Map<BlockPos, BlockState> before) {
        this.level = level;
        this.before = before;
        for (BlockPos beam : findBeams(box)) if (isHeld(beam)) beams.add(beam);
    }

    Set<BlockPos> beams() {
        return beams;
    }

    private BlockState state(BlockPos pos) {
        BlockState old = before.get(pos);
        if (old != null) return old;
        ChunkAccess chunk = chunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
        return chunk == null ? Blocks.STONE.defaultBlockState() : chunk.getBlockState(pos);
    }

    private @Nullable ChunkAccess chunk(int x, int z) {
        long key = SectionPos.asLong(x, 0, z);
        if (key != chunkPos) {
            chunk = level.getChunk(x, z, ChunkStatus.FULL, false);
            chunkPos = key;
        }
        return chunk;
    }

    /** Whether anybody could stand here. Water and lava carry what is above them. */
    boolean isOpen(BlockPos pos) {
        BlockState state = state(pos);
        return state.isAir() || state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty();
    }

    public boolean isCeiling(BlockPos pos) {
        return state(pos).is(Caves.CAVES_IN) && isOpen(pos.below());
    }

    /** The first thing overhead, or null if there is nothing within this height. */
    public @Nullable BlockPos overhead(BlockPos from, int height) {
        if (!isOpen(from)) return null;
        for (int up = 1; up <= height; up++) if (!isOpen(from.above(up))) return from.above(up);
        return null;
    }

    public boolean holds(BlockPos ceiling) {
        return span(ceiling, reach) <= reach;
    }

    /** Blocks from here to the nearest support, or one more than the limit if there is none that near. */
    int span(BlockPos ceiling, int limit) {
        int nearest = limit + 1;
        for (BlockPos beam : beams) {
            if (Math.abs(beam.getY() + 1 - ceiling.getY()) <= UNEVEN) nearest = Math.min(nearest, distance(beam, ceiling));
        }
        int depth = 1;
        while (depth < wallHeight && isOpen(ceiling.below(depth + 1))) depth++;
        for (int ring = 1; ring < nearest; ring++) {
            for (int i = -ring; i < ring; i++) {
                if (isWall(ceiling.offset(i, -1, -ring), depth) || isWall(ceiling.offset(ring, -1, i), depth)
                        || isWall(ceiling.offset(-i, -1, ring), depth) || isWall(ceiling.offset(-ring, -1, -i), depth)) return ring;
            }
        }
        return nearest;
    }

    private static int distance(BlockPos a, BlockPos b) {
        return Math.max(Math.abs(a.getX() - b.getX()), Math.abs(a.getZ() - b.getZ()));
    }

    /** A wall goes down to the floor or at least {@link #wallHeight} blocks, or every bump in the ceiling would be one. */
    private boolean isWall(BlockPos top, int depth) {
        for (int down = 0; down < depth; down++) if (!carries(top.below(down))) return false;
        return true;
    }

    /** Full blocks, and posts that stand on one. */
    private boolean carries(BlockPos pos) {
        BlockState state = state(pos);
        while (isPost(state)) state = state(pos = pos.below());
        return state.isCollisionShapeFullBlock(level, pos);
    }

    private static boolean isPost(BlockState state) {
        return state.is(Caves.SUPPORT_BEAM) && state.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y;
    }

    // --- beams

    /** Whether this block of a beam has a post or a wall on both sides, near enough to each other. */
    private boolean isHeld(BlockPos beam) {
        Direction.Axis axis = state(beam).getValue(RotatedPillarBlock.AXIS);
        return toRest(beam, Direction.get(Direction.AxisDirection.POSITIVE, axis)) + toRest(beam, Direction.get(Direction.AxisDirection.NEGATIVE, axis)) <= beamSpan;
    }

    /** Blocks along the beam until it rests on something, or too many. */
    private int toRest(BlockPos beam, Direction way) {
        BlockState own = state(beam);
        for (int steps = 0; steps <= beamSpan; steps++) {
            BlockPos pos = beam.relative(way, steps);
            if (state(pos) != own) return carries(pos) ? steps : beamSpan + 1;
            if (carries(pos.below())) return steps;
        }
        return beamSpan + 1;
    }

    private List<BlockPos> findBeams(BoundingBox box) {
        int around = reach + beamSpan;
        List<BlockPos> found = new ArrayList<>();
        int fromX = box.minX() - around, toX = box.maxX() + around, fromZ = box.minZ() - around, toZ = box.maxZ() + around;
        int fromY = Math.max(level.getMinY(), box.minY() - BEAMS_BELOW), toY = Math.min(level.getMaxY(), box.maxY() + BEAMS_ABOVE);
        for (int x = SectionPos.blockToSectionCoord(fromX); x <= SectionPos.blockToSectionCoord(toX); x++) {
            for (int z = SectionPos.blockToSectionCoord(fromZ); z <= SectionPos.blockToSectionCoord(toZ); z++) {
                ChunkAccess chunk = chunk(x, z);
                if (chunk == null) continue;
                for (int y = SectionPos.blockToSectionCoord(fromY); y <= SectionPos.blockToSectionCoord(toY); y++) {
                    LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(y));
                    // Hardly any section has beams, and this look at its palette is nearly free.
                    if (!section.maybeHas(state -> state.is(Caves.SUPPORT_BEAM))) continue;
                    BlockPos corner = SectionPos.of(x, y, z).origin();
                    BlockPos.betweenClosedStream(corner, corner.offset(15, 15, 15)).filter(pos -> isLying(state(pos))).map(BlockPos::immutable).forEach(found::add);
                }
            }
        }
        before.forEach((pos, state) -> {
            if (isLying(state)) found.add(pos);
        });
        return found;
    }

    private static boolean isLying(BlockState state) {
        return state.is(Caves.SUPPORT_BEAM) && !isPost(state);
    }
}
