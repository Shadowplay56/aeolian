package dev.aeolian.wind;

import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.ChunkData;
import dev.aeolian.core.DriftedSand;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.drift.ArrayField;
import dev.aeolian.drift.DriftField;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** The real world as the drift solver sees it. Remembers what it read until {@link #forget}, so call that once per tick. */
final class SandField implements DriftField {
    /** Tells clients, but wakes neither neighbours nor the block itself, so nothing starts to fall. */
    private static final int SILENT = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_SKIP_ON_PLACE;

    private static final int EDGE_WIDTH = 8;
    private static final Heightmap.Types SURFACE = Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;

    private static final class Column {
        final int x;
        final int z;
        final @Nullable LevelChunk chunk;
        int surface;
        @Nullable Ground ground;
        int depth = -1;

        Column(int x, int z, @Nullable LevelChunk chunk) {
            this.x = x;
            this.z = z;
            this.chunk = chunk;
        }
    }

    private final ServerLevel level;
    private final Dunes dunes;
    private final Long2ObjectOpenHashMap<Column> columns = new Long2ObjectOpenHashMap<>();
    /** Ticking chunks only; others are null. Clients would not see changes there. */
    private final Long2ObjectOpenHashMap<@Nullable LevelChunk> chunks = new Long2ObjectOpenHashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    /** The block in the air between lift and drop. It is still in the world until it lands somewhere else. */
    private @Nullable BlockPos lifted;

    SandField(ServerLevel level, Dunes dunes) {
        this.level = level;
        this.dunes = dunes;
    }

    void forget() {
        columns.clear();
        chunks.clear();
    }

    @Nullable LevelChunk chunk(int chunkX, int chunkZ) {
        long key = ChunkPos.pack(chunkX, chunkZ);
        if (chunks.containsKey(key)) return chunks.get(key);
        LevelChunk chunk = level.shouldTickBlocksAt(key) ? level.getChunkSource().getChunkNow(chunkX, chunkZ) : null;
        chunks.put(key, chunk);
        return chunk;
    }

    private Column column(int x, int z) {
        long key = ChunkPos.pack(x, z);
        Column column = columns.get(key);
        if (column == null) {
            column = new Column(x, z, chunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z)));
            column.surface = column.chunk == null ? UNKNOWN : top(column.chunk, x, z);
            columns.put(key, column);
        }
        return column;
    }

    /** Height of the first free block. Water counts as ground here, leaves don't. */
    private static int top(LevelChunk chunk, int x, int z) {
        return chunk.getHeight(SURFACE, x & 15, z & 15) + 1;
    }

    private BlockState block(int x, int y, int z) {
        LevelChunk chunk = chunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
        if (chunk == null || lifted != null && lifted.getX() == x && lifted.getY() == y && lifted.getZ() == z) return Blocks.AIR.defaultBlockState();
        return chunk.getBlockState(cursor.set(x, y, z));
    }

    @Override
    public int surface(int x, int z) {
        return column(x, z).surface;
    }

    @Override
    public Ground ground(int x, int z) {
        Column column = column(x, z);
        if (column.ground == null) column.ground = readGround(column);
        return column.ground;
    }

    private Ground readGround(Column column) {
        if (column.chunk == null) return Ground.UNLOADED;
        int y = column.surface;
        if (y <= level.getMinY() || y > level.getMaxY()) return Ground.CLOSED;
        BlockState top = block(column.x, y - 1, column.z);
        if (!top.getFluidState().isEmpty()) return Ground.CLOSED;
        BlockState above = block(column.x, y, column.z);
        boolean plant = !above.isAir();
        if (plant && (!above.canBeReplaced() || !above.getFluidState().isEmpty())) return Ground.CLOSED;
        if (!dunes.isDuneBiome(column.chunk, column.x, column.z)) return Ground.EDGE;
        boolean soil = top.is(BlockTags.SUBSTRATE_OVERWORLD) || top.is(Blocks.FARMLAND) || top.is(Blocks.DIRT_PATH);
        if (soil && !PlacedBlocks.isPlaced(level, new BlockPos(column.x, y - 1, column.z))) return Ground.EDGE;
        return plant ? Ground.PLANT : Ground.OPEN;
    }

    @Override
    public boolean isLoose(int x, int z) {
        return depth(x, z) > 0;
    }

    /** How many blocks of sand the wind may take from this column. Sand right above a cave stays, or the cave would open and swallow the dune. */
    int depth(int x, int z) {
        Column column = column(x, z);
        if (column.depth < 0) column.depth = readDepth(column);
        return column.depth;
    }

    private int readDepth(Column column) {
        if (ground(column.x, column.z) == Ground.UNLOADED || ground(column.x, column.z) == Ground.CLOSED) return 0;
        int most = Integer.MAX_VALUE;
        int drifted = DriftedSand.get(column.chunk, column.x, column.z) - (isLifted(column) ? 1 : 0);
        if (keepsOwnSand(column, drifted)) most = Math.max(0, drifted);
        int depth = 0;
        for (int y = column.surface - 1; depth < most && y > level.getMinY(); y--, depth++) {
            if (!DriftedSand.isSand(block(column.x, y, column.z)) || PlacedBlocks.isPlaced(level, new BlockPos(column.x, y, column.z))
                    || touchesFluid(column.x, y, column.z) || !SURFACE.isOpaque().test(block(column.x, y - 1, column.z))) break;
        }
        return depth;
    }

    private boolean isLifted(Column column) {
        return lifted != null && lifted.getX() == column.x && lifted.getZ() == column.z;
    }

    /** Whether the sand that was here from the start must stay, so that only blown sand on top may move. */
    private boolean keepsOwnSand(Column column, int drifted) {
        return !dunes.isDuneBiome(column.chunk, column.x, column.z)
                || dunes.isStructure(column.chunk, column.x, column.surface - Math.max(0, drifted) - 1, column.z);
    }

    /** Sand beside water stays, or the wind would dig a hole into the shore. */
    private boolean touchesFluid(int x, int y, int z) {
        return !block(x + 1, y, z).getFluidState().isEmpty() || !block(x - 1, y, z).getFluidState().isEmpty()
                || !block(x, y, z + 1).getFluidState().isEmpty() || !block(x, y, z - 1).getFluidState().isEmpty();
    }

    @Override
    public void lift(int x, int z) {
        Column column = column(x, z);
        lifted = new BlockPos(x, column.surface - 1, z);
        column.surface--;
        column.ground = null;
        column.depth = -1;
    }

    @Override
    public boolean drop(int x, int z) {
        BlockPos from = lifted;
        BlockPos to = new BlockPos(x, column(x, z).surface, z);
        if (to.equals(from)) {
            lifted = null;
            columns.remove(ChunkPos.pack(x, z));
            return true;
        }
        if (to.getY() > level.getMaxY() || isOccupied(to)) return false;
        lifted = null;
        take(from);
        put(to);
        return true;
    }

    /** A copy of the given square for fast-forwarding. */
    ArrayField copy(int fromX, int fromZ, int size) {
        ArrayField copy = new ArrayField(fromX, fromZ, size);
        for (int x = fromX; x < fromX + size; x++) {
            for (int z = fromZ; z < fromZ + size; z++) {
                if (surface(x, z) == UNKNOWN) continue;
                copy.set(x, z, ground(x, z), surface(x, z), depth(x, z));
            }
        }
        return copy;
    }

    /** Writes a fast-forwarded copy back into the world. */
    void apply(ArrayField result, int fromX, int fromZ) {
        for (int x = fromX; x < fromX + result.size; x++) {
            for (int z = fromZ; z < fromZ + result.size; z++) {
                if (result.surface(x, z) == UNKNOWN || Double.isNaN(result.lastMoved(x, z))) continue;
                int before = surface(x, z);
                int after = result.surface(x, z);
                BlockPos top = new BlockPos(x, before, z);
                countIfKept(top, after - before);
                clearPlant(top);
                BlockState sand = sandAt(top);
                for (int y = result.lowest(x, z); y < Math.max(before, after); y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    level.setBlock(pos, y < after ? sand : Blocks.AIR.defaultBlockState(), SILENT);
                    PlacedBlocks.clear(level, pos);
                }
                changed(top, result.lastMoved(x, z));
            }
        }
    }

    private void take(BlockPos pos) {
        countIfKept(pos, -1);
        clearPlant(pos.above());
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), SILENT);
        changed(pos, dunes.windDay());
    }

    private void put(BlockPos pos) {
        clearPlant(pos);
        countIfKept(pos, 1);
        level.setBlock(pos, sandAt(pos), SILENT);
        PlacedBlocks.clear(level, pos);
        changed(pos, dunes.windDay());
    }

    /** Sand takes the colour of the land it comes down on. Just outside the dunes, that is the colour of the nearest dunes. */
    private BlockState sandAt(BlockPos pos) {
        Holder<Biome> biome = level.getBiome(pos);
        boolean red = biome.is(BiomeTags.IS_BADLANDS);
        if (!red && !biome.is(Dunes.BIOMES)) {
            for (Direction side : Direction.Plane.HORIZONTAL) red |= level.getBiome(pos.relative(side, EDGE_WIDTH)).is(BiomeTags.IS_BADLANDS);
        }
        return (red ? Blocks.RED_SAND : Blocks.SAND).defaultBlockState();
    }

    /** Puts a plant here unless someone stands there. */
    boolean place(BlockPos pos, BlockState plant) {
        if (isOccupied(pos)) return false;
        level.setBlock(pos, plant, SILENT);
        PlacedBlocks.clear(level, pos);
        columns.remove(ChunkPos.pack(pos.getX(), pos.getZ()));
        return true;
    }

    private boolean isOccupied(BlockPos pos) {
        return !level.getEntitiesOfClass(LivingEntity.class, new AABB(pos)).isEmpty();
    }

    private void clearPlant(BlockPos pos) {
        BlockState plant = level.getBlockState(pos);
        if (plant.isAir()) return;
        if (plant.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), SILENT);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), SILENT);
    }

    /** Must run while the world still matches the count: before a block is taken or put. */
    private void countIfKept(BlockPos pos, int change) {
        LevelChunk chunk = level.getChunkAt(pos);
        int drifted = DriftedSand.get(chunk, pos.getX(), pos.getZ());
        int ground = top(chunk, pos.getX(), pos.getZ()) - drifted - 1;
        if (drifted > 0 || change > 0 && (!dunes.isDuneBiome(chunk, pos.getX(), pos.getZ()) || dunes.isStructure(chunk, pos.getX(), ground, pos.getZ()))) {
            DriftedSand.add(chunk, pos.getX(), pos.getZ(), change);
        }
    }

    private void changed(BlockPos pos, double windDay) {
        level.getChunkAt(pos).getData(ChunkData.SAND_AGE).moved(pos.getX(), pos.getZ(), windDay);
        columns.remove(ChunkPos.pack(pos.getX(), pos.getZ()));
        AeolianServer.scheduler().countChanges(1);
    }
}
