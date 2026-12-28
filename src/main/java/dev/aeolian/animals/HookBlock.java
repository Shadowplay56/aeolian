package dev.aeolian.animals;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Hangs below a beam. Click it with a carcass on your back or on a rope to hang that up. */
public final class HookBlock extends Block {
    private static final MapCodec<HookBlock> CODEC = simpleCodec(HookBlock::new);
    private static final VoxelShape SHAPE = Block.column(6, 3, 16);

    HookBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<HookBlock> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return canSupportCenter(level, pos.above(), Direction.DOWN);
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos neighbourPos, BlockState neighbour, RandomSource random) {
        return side == Direction.UP && !canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState() : state;
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return hand == InteractionHand.MAIN_HAND ? InteractionResult.TRY_WITH_EMPTY_HAND : InteractionResult.PASS;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer server) hang(server.level(), pos, server);
        return InteractionResult.SUCCESS;
    }

    private static void hang(ServerLevel level, BlockPos pos, ServerPlayer player) {
        Carcass carcass = Carcass.carriedBy(player);
        if (carcass == null) carcass = Carcass.draggedBy(player);
        BlockPos below = pos.below();
        if (carcass == null) Animals.say(player, "aeolian.hook.bring_one");
        else if (!level.getEntitiesOfClass(Carcass.class, new AABB(below).inflate(1), other -> other.hangsOn(pos)).isEmpty()) Animals.say(player, "aeolian.hook.taken");
        else if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty()) Animals.say(player, "aeolian.hook.no_room");
        else carcass.hangOn(pos, player);
    }
}
