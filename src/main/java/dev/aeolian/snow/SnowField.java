package dev.aeolian.snow;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.drift.ArrayField;
import dev.aeolian.drift.DriftField;
import dev.aeolian.seasons.Seasons;
import dev.aeolian.water.Puddles;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/**
 * The real world as fallen snow sees it. Heights are in layers, eight to a block. It remembers what it read, so use a new one for
 * each slice of work.
 */
public final class SnowField implements DriftField {
    static final int FULL = 8;
    static final int DEEPEST = 4 * FULL;

    public static final class Column {
        public final int x;
        public final int z;
        public final @Nullable LevelChunk chunk;
        /** The first block above the ground. */
        public int y;
        int layers;
        @Nullable Ground ground;

        private Column(int x, int z, @Nullable LevelChunk chunk) {
            this.x = x;
            this.z = z;
            this.chunk = chunk;
        }

        public BlockPos groundPos() {
            return new BlockPos(x, y - 1, z);
        }
    }

    private final ServerLevel level;
    /** An avalanche doesn't stop at a torch, and buries whoever is in its way. */
    private final boolean avalanche;
    private final Long2ObjectOpenHashMap<Column> columns = new Long2ObjectOpenHashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    /** Where the layer in the air came from. It is still there in the world until it lands somewhere else. */
    private @Nullable Column lifted;

    public SnowField(ServerLevel level) {
        this(level, false);
    }

    SnowField(ServerLevel level, boolean avalanche) {
        this.level = level;
        this.avalanche = avalanche;
    }

    public Column column(int x, int z) {
        long key = ChunkPos.pack(x, z);
        Column column = columns.get(key);
        if (column == null) columns.put(key, column = read(x, z));
        return column;
    }

    private Column read(int x, int z) {
        Column column = new Column(x, z, level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z)));
        if (column.chunk == null) return column;
        int top = column.chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
        column.y = top;
        SnowCover cover = column.chunk.getExistingDataOrNull(Snow.COVER);
        int base = cover == null ? SnowCover.NONE : cover.base(x, z);
        if (base != SnowCover.NONE) {
            if (isSnow(column, base, top)) {
                column.y = base;
                column.layers = (top - base) * FULL;
            } else {
                // Somebody built or dug here. What is left of the snow is ground now.
                cover.end(x, z);
                column.chunk.markUnsaved();
            }
        }
        BlockState here = column.chunk.getBlockState(cursor.set(x, top, z));
        if (here.is(Blocks.SNOW) && !PlacedBlocks.isPlaced(level, cursor)) {
            column.layers += here.getValue(SnowLayerBlock.LAYERS);
            // Snow the game put here itself.
            if (column.y == top && base != top) remember(column, null);
        }
        return column;
    }

    private boolean isSnow(Column column, int base, int top) {
        if (base > top || top - base > DEEPEST / FULL) return false;
        for (int y = base; y < top; y++) {
            if (!column.chunk.getBlockState(cursor.set(column.x, y, column.z)).is(Blocks.SNOW_BLOCK) || PlacedBlocks.isPlaced(level, cursor)) return false;
        }
        return true;
    }

    @Override
    public Ground ground(int x, int z) {
        Column column = column(x, z);
        if (column.ground == null) column.ground = readGround(column);
        return column.ground;
    }

    private Ground readGround(Column column) {
        if (column.chunk == null) return Ground.UNLOADED;
        BlockState below = column.chunk.getBlockState(cursor.set(column.x, column.y - 1, column.z));
        boolean holds = !below.is(BlockTags.CANNOT_SUPPORT_SNOW_LAYER)
                && (below.is(BlockTags.SUPPORT_OVERRIDE_SNOW_LAYER) || below.isCollisionShapeFullBlock(level, cursor) || Block.isFaceFull(below.getCollisionShape(level, cursor), Direction.UP));
        if (!holds) return Ground.CLOSED;
        BlockState here = column.chunk.getBlockState(cursor.set(column.x, column.y, column.z));
        // Below a low branch snow stops growing, but it can still melt.
        boolean free = column.layers > 0 || here.isAir() || isCovered(here, cursor);
        return free && (avalanche || !isLit(column)) ? Ground.OPEN : Ground.CLOSED;
    }

    /** Whether snow falls on top of this instead of lying around it. Loose stones and sticks keep a hole in the snow, or nobody would find them. */
    private boolean isCovered(BlockState state, BlockPos pos) {
        return state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty()
                && (state.getBlock() instanceof VegetationBlock || state.is(Blocks.LEAF_LITTER) || state.is(Puddles.PUDDLE) || state.is(Seasons.LEAF_PILE) && !PlacedBlocks.isPlaced(level, pos));
    }

    /** Lamps and fires keep snow away from here. */
    boolean isLit(Column column) {
        return level.getBrightness(LightLayer.BLOCK, new BlockPos(column.x, column.y + column.layers / FULL, column.z)) >= AeolianConfig.preset().snowLight.get();
    }

    @Override
    public int surface(int x, int z) {
        Column column = column(x, z);
        return column.chunk == null ? UNKNOWN : column.y * FULL + column.layers;
    }

    @Override
    public int depth(int x, int z) {
        return ground(x, z) == Ground.OPEN ? column(x, z).layers : 0;
    }

    @Override
    public boolean isLoose(int x, int z) {
        return depth(x, z) > AeolianConfig.preset().packedLayers.get();
    }

    @Override
    public void lift(int x, int z) {
        lifted = column(x, z);
        lifted.layers--;
    }

    @Override
    public boolean drop(int x, int z) {
        Column to = column(x, z);
        Column from = lifted;
        if (to == from) {
            to.layers++;
        } else {
            int before = to.layers;
            if (to.layers >= DEEPEST || set(to, to.layers + 1) == before) return false;
            if (from != null) {
                // The world still has the layer that was lifted.
                from.layers++;
                set(from, from.layers - 1);
            }
        }
        lifted = null;
        return true;
    }

    @Override
    public int move(int fromX, int fromZ, int toX, int toZ, int layers) {
        Column from = column(fromX, fromZ);
        Column to = column(toX, toZ);
        int before = to.layers;
        int moved = set(to, before + layers) - before;
        if (moved > 0) set(from, from.layers - moved);
        return moved;
    }

    /** Makes the snow this deep. Returns how deep it is now, which is less if something is in the way. */
    int set(Column column, int layers) {
        int before = column.layers;
        layers = Math.min(layers, DEEPEST);
        for (int i = (before + FULL - 1) / FULL; i * FULL < layers; i++) {
            BlockState there = level.getBlockState(cursor.set(column.x, column.y + i, column.z));
            if (!there.isAir() && (i > 0 || !isCovered(there, cursor))) layers = Math.max(before, i * FULL);
        }
        if (layers == before) return before;
        if (before == 0) begin(column);
        for (int i = Math.min(before, layers) / FULL; i * FULL < Math.max(before, layers); i++) {
            BlockPos pos = new BlockPos(column.x, column.y + i, column.z);
            BlockState old = level.getBlockState(pos);
            int here = Math.clamp(layers - i * FULL, 0, FULL);
            BlockState snow = here == 0 ? Blocks.AIR.defaultBlockState() : here == FULL ? Blocks.SNOW_BLOCK.defaultBlockState() : Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, here);
            if (old == snow) continue;
            if (layers > before && !avalanche) Block.pushEntitiesUp(old, snow, level, pos);
            level.setBlock(pos, snow, AeolianServer.SILENT);
            PlacedBlocks.clear(level, pos);
            AeolianServer.scheduler().countChanges(1);
        }
        column.layers = layers;
        if (layers == 0) end(column);
        return layers;
    }

    private void begin(Column column) {
        BlockPos pos = new BlockPos(column.x, column.y, column.z);
        BlockState plant = level.getBlockState(pos);
        // Fallen leaves are pressed flat for good.
        for (BlockPos above = pos.above(); plant.is(Seasons.LEAF_PILE) && level.getBlockState(above).is(Seasons.LEAF_PILE); above = above.above()) clear(above);
        if (plant.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) clear(pos.above());
        remember(column, plant.isAir() || plant.is(Seasons.LEAF_PILE) || plant.is(Puddles.PUDDLE) ? null : plant);
        showSnow(pos.below(), true);
    }

    private static void remember(Column column, @Nullable BlockState plant) {
        column.chunk.getData(Snow.COVER).begin(column.x, column.z, column.y, plant);
        column.chunk.markUnsaved();
    }

    /** The snow is gone, so the plant below it comes out again. */
    private void end(Column column) {
        BlockState plant = column.chunk.getData(Snow.COVER).end(column.x, column.z);
        column.chunk.markUnsaved();
        BlockPos pos = new BlockPos(column.x, column.y, column.z);
        showSnow(pos.below(), false);
        if (plant == null || !level.getBlockState(pos).isAir() || !plant.canSurvive(level, pos)) return;
        if (plant.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            if (!level.getBlockState(pos.above()).isAir()) return;
            level.setBlock(pos.above(), plant.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), AeolianServer.SILENT);
        }
        level.setBlock(pos, plant, AeolianServer.SILENT);
    }

    /** Someone shovelled the last snow away. */
    void uncover(Column column) {
        if (column.chunk == null || column.layers > 0) return;
        SnowCover cover = column.chunk.getExistingDataOrNull(Snow.COVER);
        if (cover != null && cover.base(column.x, column.z) == column.y) end(column);
    }

    private void clear(BlockPos pos) {
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), AeolianServer.SILENT);
    }

    /** Grass has white sides below snow. */
    private void showSnow(BlockPos ground, boolean snow) {
        BlockState state = level.getBlockState(ground);
        if (state.hasProperty(BlockStateProperties.SNOWY) && state.getValue(BlockStateProperties.SNOWY) != snow) {
            level.setBlock(ground, state.setValue(BlockStateProperties.SNOWY, snow), AeolianServer.SILENT);
        }
    }

    /** A copy of the given square for fast-forwarding. */
    ArrayField copy(int fromX, int fromZ, int size) {
        ArrayField copy = new ArrayField(fromX, fromZ, size);
        copy.deepest = DEEPEST;
        copy.packed = AeolianConfig.preset().packedLayers.get();
        for (int x = fromX; x < fromX + size; x++) {
            for (int z = fromZ; z < fromZ + size; z++) {
                if (surface(x, z) != UNKNOWN) copy.set(x, z, ground(x, z), surface(x, z), depth(x, z));
            }
        }
        return copy;
    }

    /** Writes a fast-forwarded copy back into the world. */
    void apply(ArrayField result, int fromX, int fromZ) {
        for (int x = fromX; x < fromX + result.size; x++) {
            for (int z = fromZ; z < fromZ + result.size; z++) {
                if (ground(x, z) == Ground.OPEN) set(column(x, z), result.depth(x, z));
            }
        }
    }
}
