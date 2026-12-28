package dev.aeolian.water;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.ChunkData;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.core.WorkScheduler;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

/** Dirt that players placed goes soft in the rain. After a day of rain, all showers together, it slumps to the ground beside it. */
public final class Mud implements WorkScheduler.Work {
    private static final double SHORT_VISIT = 1;
    private static final int HINT_REACH = 24;

    private final ServerLevel level;
    private final LevelChunk chunk;
    private final double days;
    private final boolean rain;
    /** Sections with placed blocks that are still to do. */
    private final List<Integer> sections;
    private final List<BlockPos> slumping = new ArrayList<>();
    private boolean softens;

    /** @param from the day up to which the chunk is already up to date */
    public Mud(ServerLevel level, LevelChunk chunk, double from, double to) {
        this.level = level;
        this.chunk = chunk;
        days = to - from;
        // Nobody knows about the rain while everybody was away.
        rain = level.isRaining() && days <= SHORT_VISIT && AeolianConfig.enabled(Part.WATER);
        PlacedBlocks.Marks placed = chunk.getExistingDataOrNull(ChunkData.PLACED);
        Map<Long, Double> wetness = chunk.getExistingDataOrNull(ChunkData.SOFTENED);
        sections = new ArrayList<>(placed == null || !rain && (wetness == null || wetness.isEmpty()) ? List.of() : placed.sections());
        // Blocks that are gone or have been replaced start anew.
        if (wetness != null) wetness.keySet().removeIf(pos -> !PlacedBlocks.isPlaced(level, BlockPos.of(pos)));
    }

    @Override
    public boolean step() {
        if (!sections.isEmpty()) {
            for (BlockPos pos : chunk.getData(ChunkData.PLACED).in(chunk.getPos(), sections.removeLast())) soften(pos);
            return false;
        }
        slumping.sort(Comparator.comparingInt(pos -> -pos.getY()));
        for (BlockPos pos : slumping) slump(level, pos);
        if (softens) {
            for (ServerPlayer player : level.players()) {
                if (player.chunkPosition().getChessboardDistance(chunk.getPos()) <= HINT_REACH / 16) player.sendOverlayMessage(Component.translatable("aeolian.water.softening"));
            }
        }
        return true;
    }

    private void soften(BlockPos pos) {
        BlockState state = chunk.getBlockState(pos);
        boolean dirt = state.is(BlockTags.DIRT) || state.is(BlockTags.GRASS_BLOCKS);
        Map<Long, Double> wetness = chunk.getData(ChunkData.SOFTENED);
        double before = wetness.getOrDefault(pos.asLong(), 0.0);
        if (!dirt && !(state.is(Blocks.MUD) && before > 0)) return;
        AeolianConfig.Preset preset = AeolianConfig.preset();
        double now = rain && canSlump(pos) && Rain.hits(level, pos) ? before + days : Math.max(0, before - days * preset.mudDries.get());
        if (now == before) return;
        chunk.markUnsaved();
        if (now >= preset.mudDays.get()) {
            wetness.remove(pos.asLong());
            slumping.add(pos);
            return;
        }
        if (now > 0) wetness.put(pos.asLong(), now);
        else wetness.remove(pos.asLong());
        boolean muddy = now > 0 && now >= preset.mudWarns.get() * preset.mudDays.get();
        if (muddy == state.is(Blocks.MUD)) return;
        level.setBlockAndUpdate(pos, (muddy ? Blocks.MUD : Blocks.DIRT).defaultBlockState());
        softens |= muddy;
    }

    /** Dirt that fills a hole in the ground has nowhere to go. */
    private boolean canSlump(BlockPos pos) {
        if (isOpen(level, pos.below())) return true;
        for (Direction side : Direction.Plane.HORIZONTAL) if (isOpen(level, pos.relative(side))) return true;
        return false;
    }

    private static boolean isOpen(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    /** Turns it to mud, which slides down on the side where it goes down farthest. What lies there then is ground like any other. */
    static void slump(ServerLevel level, BlockPos pos) {
        BlockPos lowest = isOpen(level, pos.below()) ? bottom(level, pos.below()) : pos;
        if (lowest == pos) {
            for (Direction side : Direction.Plane.HORIZONTAL.shuffledCopy(level.getRandom())) {
                BlockPos next = pos.relative(side);
                if (!isOpen(level, next)) continue;
                BlockPos bottom = bottom(level, next);
                if (bottom.getY() < lowest.getY() && level.getEntitiesOfClass(LivingEntity.class, new AABB(bottom)).isEmpty()) lowest = bottom;
            }
        }
        if (lowest != pos) level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        PlacedBlocks.clear(level, pos);
        if (!level.getBlockState(lowest).isAir() && lowest != pos) level.destroyBlock(lowest, true);
        level.setBlockAndUpdate(lowest, Blocks.MUD.defaultBlockState());
        PlacedBlocks.clear(level, lowest);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MUD.defaultBlockState()), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 20, 0.4, 0.4, 0.4, 0);
        level.playSound(null, pos, SoundEvents.MUD_BREAK, SoundSource.BLOCKS, 1, 0.7F);
    }

    private static BlockPos bottom(ServerLevel level, BlockPos from) {
        BlockPos.MutableBlockPos pos = from.mutable();
        while (pos.getY() > level.getMinY() && isOpen(level, pos.below())) pos.move(Direction.DOWN);
        return pos.immutable();
    }
}
