package dev.aeolian.seasons;

import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.drift.DriftField;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/**
 * The real world as fallen leaves see it. Heights are in layers, eight to a block. It remembers what it read, so use a new one
 * for each slice of work.
 */
final class LeafField implements DriftField {
    /** Tells clients, but doesn't wake neighbours. */
    static final int SILENT = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_SKIP_ON_PLACE;
    private static final int DEEPEST = 3 * LeafPileBlock.FULL;

    private static final class Column {
        final int x;
        final int z;
        final Ground ground;
        /** The first block above the ground. */
        final int y;
        int layers;

        Column(int x, int z, Ground ground, int y, int layers) {
            this.x = x;
            this.z = z;
            this.ground = ground;
            this.y = y;
            this.layers = layers;
        }
    }

    private final ServerLevel level;
    private final Long2ObjectOpenHashMap<Column> columns = new Long2ObjectOpenHashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    /** Where the leaves in the air came from. They are still there in the world until they land somewhere else. */
    private @Nullable Column lifted;

    LeafField(ServerLevel level) {
        this.level = level;
    }

    private Column column(int x, int z) {
        long key = ChunkPos.pack(x, z);
        Column column = columns.get(key);
        if (column == null) columns.put(key, column = read(x, z));
        return column;
    }

    private Column read(int x, int z) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
        if (chunk == null) return new Column(x, z, Ground.UNLOADED, 0, 0);
        int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
        BlockState here = chunk.getBlockState(cursor.set(x, y, z));
        if (here.is(Seasons.LEAF_PILE)) {
            int layers = 0;
            boolean placed = false;
            for (BlockState pile = here; pile.is(Seasons.LEAF_PILE); pile = chunk.getBlockState(cursor.move(Direction.UP))) {
                layers += pile.getValue(LeafPileBlock.LAYERS);
                placed |= PlacedBlocks.isPlaced(level, cursor);
            }
            return new Column(x, z, placed ? Ground.CLOSED : Ground.OPEN, y, layers);
        }
        boolean free = here.isAir() || here.is(Blocks.LEAF_LITTER);
        BlockState below = chunk.getBlockState(cursor.set(x, y - 1, z));
        return new Column(x, z, free && below.isFaceSturdy(level, cursor, Direction.UP) ? Ground.OPEN : Ground.CLOSED, y, 0);
    }

    @Override
    public Ground ground(int x, int z) {
        return column(x, z).ground;
    }

    @Override
    public int surface(int x, int z) {
        Column column = column(x, z);
        return column.ground == Ground.UNLOADED ? UNKNOWN : column.y * LeafPileBlock.FULL + column.layers;
    }

    /** Layers of leaves that nobody placed by hand. */
    int layers(int x, int z) {
        Column column = column(x, z);
        return column.ground == Ground.OPEN ? column.layers : 0;
    }

    @Override
    public boolean isLoose(int x, int z) {
        return layers(x, z) > 0;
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
        if (to != from) {
            if (to.layers >= DEEPEST || !write(to, to.layers + 1)) return false;
            if (from != null) write(from, from.layers);
        }
        to.layers++;
        lifted = null;
        return true;
    }

    void remove(int x, int z, int layers) {
        Column column = column(x, z);
        for (int i = 0; i < layers; i++) write(column, --column.layers);
    }

    /** Makes the pile one layer higher or lower, so only the block at its top changes. Returns false if something is in the way. */
    private boolean write(Column column, int layers) {
        boolean grows = layers > column.layers;
        int top = (grows ? layers - 1 : layers) / LeafPileBlock.FULL;
        BlockPos pos = new BlockPos(column.x, column.y + top, column.z);
        int left = layers - top * LeafPileBlock.FULL;
        if (grows && left == 1) {
            BlockState there = level.getBlockState(pos);
            if (!there.isAir() && !there.is(Blocks.LEAF_LITTER)) return false;
        }
        level.setBlock(pos, left == 0 ? Blocks.AIR.defaultBlockState() : Seasons.LEAF_PILE.get().defaultBlockState().setValue(LeafPileBlock.LAYERS, left), SILENT);
        PlacedBlocks.clear(level, pos);
        AeolianServer.scheduler().countChanges(1);
        return true;
    }
}
