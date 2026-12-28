package dev.aeolian.animals;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/** Skips the night like a bed, but nobody wakes up here after dying. {@link Animals#onSetSpawn} sees to that. */
public final class StrawMatBlock extends BedBlock {
    private static final double HEIGHT = 2;
    private static final VoxelShape SHAPE = Block.column(16, 0, HEIGHT);

    StrawMatBlock(Properties properties) {
        super(DyeColor.YELLOW, properties);
    }

    /** The game puts every sleeper at the height of a real bed. Only clients keep the change, and only they show it. */
    static void lieDown(Player player) {
        if (!player.isSleeping()) return;
        player.getSleepingPos().filter(pos -> player.level().getBlockState(pos).getBlock() instanceof StrawMatBlock).ifPresent(pos -> player.setPos(player.getX(), pos.getY() + HEIGHT / 16, player.getZ()));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return null;
    }

    /** Straw doesn't bounce. */
    @Override
    public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity, double distance) {
        entity.causeFallDamage(distance, 1, level.damageSources().fall());
    }

    @Override
    public void updateEntityMovementAfterFallOn(BlockGetter level, Entity entity) {
        entity.setDeltaMovement(entity.getDeltaMovement().multiply(1, 0, 1));
    }
}
