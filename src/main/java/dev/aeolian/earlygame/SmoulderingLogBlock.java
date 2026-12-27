package dev.aeolian.earlygame;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.PlacedBlocks;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import org.jspecify.annotations.Nullable;

/** Step 9: a lit log in a stack. Covered on all sides it turns into charcoal, open to the air it burns away. */
public final class SmoulderingLogBlock extends RotatedPillarBlock {
    private static final IntegerProperty CHARRED = IntegerProperty.create("charred", 0, 7);
    private static final IntegerProperty BURNED = IntegerProperty.create("burned", 0, 3);
    private static final int TICKS = 40;

    SmoulderingLogBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(CHARRED, 0).setValue(BURNED, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(CHARRED, BURNED);
    }

    /** Lights a whole stack of logs that a player put up. Returns what is wrong with it, or null. */
    static @Nullable String light(ServerLevel level, BlockPos start) {
        if (!isStacked(level, start)) return "aeolian.fire.not_stacked";
        Set<BlockPos> stack = new LinkedHashSet<>(Set.of(start));
        ArrayDeque<BlockPos> open = new ArrayDeque<>(stack);
        int most = AeolianConfig.preset().maxCharcoalLogs.get();
        while (!open.isEmpty()) {
            BlockPos pos = open.poll();
            for (Direction side : Direction.values()) {
                BlockPos next = pos.relative(side);
                if (isStacked(level, next) && stack.add(next)) open.add(next);
            }
            if (stack.size() > most) return "aeolian.fire.stack_too_big";
        }
        for (BlockPos pos : stack) {
            Direction.Axis axis = level.getBlockState(pos).getOptionalValue(AXIS).orElse(Direction.Axis.Y);
            level.setBlock(pos, EarlyGame.SMOULDERING_LOG.get().defaultBlockState().setValue(AXIS, axis), UPDATE_ALL);
        }
        return null;
    }

    private static boolean isStacked(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).is(BlockTags.LOGS_THAT_BURN) && PlacedBlocks.isPlaced(level, pos);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        level.scheduleTick(pos, this, TICKS);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        if (isOpen(level, pos)) {
            level.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 12, 0.5, 0.5, 0.5, 0.01);
            if (random.nextFloat() * preset.coverSeconds.get() * 20 < 4 * TICKS) {
                if (state.getValue(BURNED) == 3) {
                    level.playSound(null, pos, SoundEvents.GENERIC_EXTINGUISH_FIRE, SoundSource.BLOCKS, 0.4F, 0.8F);
                    level.removeBlock(pos, false);
                    return;
                }
                state = state.cycle(BURNED);
            }
        } else {
            state = state.setValue(BURNED, 0);
            if (random.nextFloat() * preset.charSeconds.get() * 20 < 8 * TICKS) {
                if (state.getValue(CHARRED) == 7) {
                    level.setBlock(pos, EarlyGame.CHARCOAL_LOG.get().defaultBlockState().setValue(AXIS, state.getValue(AXIS)), UPDATE_ALL);
                    return;
                }
                state = state.cycle(CHARRED);
            }
        }
        level.setBlock(pos, state, UPDATE_CLIENTS);
        level.scheduleTick(pos, this, TICKS);
    }

    private boolean isOpen(ServerLevel level, BlockPos pos) {
        for (Direction side : Direction.values()) {
            BlockPos next = pos.relative(side);
            BlockState cover = level.getBlockState(next);
            if (!cover.is(this) && !cover.is(EarlyGame.CHARCOAL_LOG) && (cover.ignitedByLava() || !cover.isFaceSturdy(level, next, side.getOpposite()))) return true;
        }
        return false;
    }

    /** Smoke finds its way up through the cover. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(4) != 0) return;
        for (BlockPos.MutableBlockPos above = pos.mutable().move(Direction.UP); above.getY() <= pos.getY() + 5; above.move(Direction.UP)) {
            if (!level.getBlockState(above).isAir()) continue;
            level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, above.getX() + random.nextDouble(), above.getY() + 0.1, above.getZ() + random.nextDouble(), 0, 0.05, 0);
            return;
        }
    }
}
