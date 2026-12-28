package dev.aeolian.core;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import dev.aeolian.Aeolian;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;

/**
 * Remembers which blocks players placed, so the simulation never touches a build. Follows them when they fall or get pushed.
 * Marks may outlive a block that burned or blew up; that is harmless because air is never "built" and
 * {@link #clear} must be called by any code that puts a natural block somewhere.
 */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class PlacedBlocks {
    private static final String FALLING_TAG = Aeolian.MOD_ID + ":placed";

    /** One bit per block, only for 16x16x16 sections that contain placed blocks. */
    public static final class Marks {
        private static final Codec<BitSet> BITS = Codec.LONG_STREAM.xmap(longs -> BitSet.valueOf(longs.toArray()), bits -> LongStream.of(bits.toLongArray()));
        static final MapCodec<Marks> CODEC = Codec.unboundedMap(Codec.STRING.xmap(Integer::valueOf, String::valueOf), BITS)
                .xmap(Marks::new, marks -> marks.sections).fieldOf("sections");

        private final Map<Integer, BitSet> sections;

        Marks() {
            this(Map.of());
        }

        private Marks(Map<Integer, BitSet> sections) {
            this.sections = new HashMap<>(sections);
        }

        public boolean isEmpty() {
            return sections.isEmpty();
        }

        public boolean get(BlockPos pos) {
            BitSet bits = sections.get(SectionPos.blockToSectionCoord(pos.getY()));
            return bits != null && bits.get(index(pos));
        }

        public void set(BlockPos pos, boolean placed) {
            int section = SectionPos.blockToSectionCoord(pos.getY());
            BitSet bits = sections.computeIfAbsent(section, s -> new BitSet(4096));
            bits.set(index(pos), placed);
            if (bits.isEmpty()) sections.remove(section);
        }

        /** The heights of the sections with marks, to go through them one by one. */
        public List<Integer> sections() {
            return List.copyOf(sections.keySet());
        }

        /** All marked blocks in one section of this chunk. */
        public List<BlockPos> in(ChunkPos chunk, int section) {
            BitSet bits = sections.get(section);
            if (bits == null) return List.of();
            return bits.stream().mapToObj(i -> chunk.getBlockAt(i & 15, SectionPos.sectionToBlockCoord(section, i >> 8), i >> 4 & 15)).toList();
        }

        private static int index(BlockPos pos) {
            return (pos.getY() & 15) << 8 | (pos.getZ() & 15) << 4 | pos.getX() & 15;
        }
    }

    private PlacedBlocks() {}

    /** True for blocks the simulation must leave alone: placed by a player or part of a generated structure such as a village. */
    public static boolean isBuilt(ServerLevel level, BlockPos pos) {
        return isPlaced(level, pos)
                || !level.getBlockState(pos).isAir() && !DriftedSand.isDrifted(level, pos)
                && level.structureManager().getStructureWithPieceAt(pos, structure -> true).isValid();
    }

    /** Whether whatever stands or stood here came with a generated structure. */
    public static boolean isGenerated(ServerLevel level, BlockPos pos) {
        return !isMarked(level, pos) && level.structureManager().getStructureWithPieceAt(pos, structure -> true).isValid();
    }

    public static boolean isPlaced(ServerLevel level, BlockPos pos) {
        return isMarked(level, pos) && !level.getBlockState(pos).isAir();
    }

    /** Marks every block in this box as placed by a player. Returns how many. */
    public static int markAll(ServerLevel level, BlockPos from, BlockPos to) {
        int marked = 0;
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            if (level.getBlockState(pos).isAir()) continue;
            mark(level, pos, true);
            marked++;
        }
        return marked;
    }

    public static void clear(ServerLevel level, BlockPos pos) {
        if (isMarked(level, pos)) mark(level, pos, false);
    }

    private static boolean isMarked(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = chunk(level, pos);
        Marks marks = chunk == null ? null : chunk.getExistingDataOrNull(ChunkData.PLACED);
        return marks != null && marks.get(pos);
    }

    private static void mark(ServerLevel level, BlockPos pos, boolean placed) {
        LevelChunk chunk = chunk(level, pos);
        if (chunk == null) return;
        chunk.getData(ChunkData.PLACED).set(pos, placed);
        chunk.markUnsaved();
    }

    private static LevelChunk chunk(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof Player)) return;
        List<BlockSnapshot> snapshots = event instanceof BlockEvent.EntityMultiPlaceEvent multi
                ? multi.getReplacedBlockSnapshots() : List.of(event.getBlockSnapshot());
        for (BlockSnapshot snapshot : snapshots) {
            // A tree grown from a planted sapling is a natural tree, and one more layer on natural snow is still natural snow.
            boolean natural = level.getBlockState(snapshot.getPos()).is(BlockTags.SAPLINGS)
                    || snapshot.getState().is(Blocks.SNOW) && level.getBlockState(snapshot.getPos()).is(Blocks.SNOW) && !isMarked(level, snapshot.getPos());
            if (!natural) mark(level, snapshot.getPos(), true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onBreak(BreakBlockEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        clear(level, event.getPos());
        DriftedSand.forget(level, event.getPos());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onPistonPush(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !event.getPistonMoveType().isExtend) return;
        PistonStructureResolver resolver = event.getStructureHelper();
        if (!resolver.resolve()) return;
        List<BlockPos> placed = resolver.getToPush().stream().filter(pos -> isMarked(level, pos)).toList();
        placed.forEach(pos -> mark(level, pos, false));
        placed.forEach(pos -> mark(level, pos.relative(resolver.getPushDirection()), true));
    }

    // shortcut: only the block directly in front is followed on a pull, blocks dragged along by slime or honey lose their mark;
    // needs a mixin in PistonBaseBlock.moveBlocks if that ever eats someone's machine
    @SubscribeEvent
    static void onPistonPull(PistonEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getPistonMoveType().isExtend) return;
        BlockPos to = event.getPos().relative(event.getDirection());
        BlockPos from = to.relative(event.getDirection());
        if (isMarked(level, from) && level.getBlockEntity(to) instanceof PistonMovingBlockEntity) {
            mark(level, from, false);
            mark(level, to, true);
        }
    }

    @SubscribeEvent
    static void onStartFalling(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof FallingBlockEntity falling)) return;
        if (isMarked(level, falling.getStartPos())) {
            mark(level, falling.getStartPos(), false);
            falling.getPersistentData().putBoolean(FALLING_TAG, true);
        }
    }

    @SubscribeEvent
    static void onLand(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof FallingBlockEntity falling)) return;
        BlockPos pos = falling.blockPosition();
        if (chunk(level, pos) == null || !level.getBlockState(pos).is(falling.getBlockState().getBlock())) return;
        if (falling.getPersistentData().getBooleanOr(FALLING_TAG, false)) mark(level, pos, true);
        else clear(level, pos);
    }
}
