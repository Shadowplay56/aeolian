package dev.aeolian.snow;

import com.mojang.serialization.MapCodec;
import dev.aeolian.core.AeolianConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/** Fresh ice. Thickness 1 carries whoever walks, 2 also whoever runs and jumps, but no riders or boats. */
public final class ThinIceBlock extends IceBlock {
    static final int THICKEST = 2;
    static final IntegerProperty THICKNESS = IntegerProperty.create("thickness", 1, THICKEST);
    static final BooleanProperty CRACKED = BooleanProperty.create("cracked");
    private static final MapCodec<ThinIceBlock> CODEC = simpleCodec(ThinIceBlock::new);
    /** Cracks run ahead, or a runner would always be faster than the ice gives way. */
    private static final int CRACK_REACH = 3;
    private static final double JUMP = 0.5;

    ThinIceBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(THICKNESS, 1).setValue(CRACKED, false));
    }

    @Override
    public MapCodec<ThinIceBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(THICKNESS, CRACKED);
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (level instanceof ServerLevel server && (entity.isVehicle() || state.getValue(THICKNESS) == 1 && entity instanceof Player && entity.isSprinting())) crack(server, pos, state);
        super.stepOn(level, pos, state, entity);
    }

    @Override
    public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity, double fallDistance) {
        super.fallOn(level, state, pos, entity, fallDistance);
        if (level instanceof ServerLevel server && fallDistance > JUMP && (entity.isVehicle() || state.getValue(THICKNESS) == 1 && entity instanceof Player)) crack(server, pos, state);
    }

    private void crack(ServerLevel level, BlockPos middle, BlockState state) {
        if (state.getValue(CRACKED)) return;
        for (BlockPos pos : BlockPos.betweenClosed(middle.offset(-CRACK_REACH, 0, -CRACK_REACH), middle.offset(CRACK_REACH, 0, CRACK_REACH))) {
            BlockState ice = level.getBlockState(pos);
            if (!ice.is(this) || ice.getValue(CRACKED) || ice.getValue(THICKNESS) > state.getValue(THICKNESS) || pos.distSqr(middle) > (CRACK_REACH + 0.5) * (CRACK_REACH + 0.5)) continue;
            level.setBlock(pos, ice.setValue(CRACKED, true), Block.UPDATE_CLIENTS);
            level.scheduleTick(pos.immutable(), this, (int) (AeolianConfig.preset().iceBreakSeconds.get() * 20));
        }
        level.playSound(null, middle, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.2F, 0.5F);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.getValue(CRACKED)) return;
        level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, pos, getId(state));
        melt(state, level, pos);
    }
}
