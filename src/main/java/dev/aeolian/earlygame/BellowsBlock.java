package dev.aeolian.earlygame;

import com.mojang.serialization.MapCodec;
import dev.aeolian.Aeolian;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;

/**
 * Step 13: no furnace of any kind gets hot enough for iron unless bellows stand beside it. This is one rule for all of them, so a furnace
 * found in a village skips nothing: bellows need wrought iron, and that only comes from the primitive furnace and the hammer.
 */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class BellowsBlock extends HorizontalDirectionalBlock {
    static final BooleanProperty PRESSED = BooleanProperty.create("pressed");
    private static final MapCodec<BellowsBlock> CODEC = simpleCodec(BellowsBlock::new);
    private static final int TICKS_PER_STROKE = 15;

    BellowsBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PRESSED, false));
    }

    @Override
    protected MapCodec<BellowsBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PRESSED);
    }

    /** The nozzle points at a furnace if there is one. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction facing = context.getHorizontalDirection();
        for (Direction side : Direction.Plane.HORIZONTAL) if (context.getLevel().getBlockState(context.getClickedPos().relative(side)).getBlock() instanceof AbstractFurnaceBlock) facing = side;
        return defaultBlockState().setValue(FACING, facing);
    }

    /** Whether the furnace here can make this. If it takes bellows, they start to pump. */
    public static boolean allows(ServerLevel level, BlockPos furnace, ItemStack result) {
        if (!EarlyGame.enabled() || !result.is(Iron.NEEDS_BELLOWS)) return true;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos pos = furnace.relative(side);
            BlockState state = level.getBlockState(pos);
            if (!state.is(Iron.BELLOWS)) continue;
            if (level.getGameTime() % TICKS_PER_STROKE == 0 && level.getBlockState(furnace).getValue(AbstractFurnaceBlock.LIT)) {
                level.setBlock(pos, state.cycle(PRESSED), UPDATE_CLIENTS);
                level.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 0.5F, state.getValue(PRESSED) ? 0.7F : 0.5F);
            }
            return true;
        }
        return false;
    }

    /** Without this, iron would just lie in the furnace and nobody would know why. */
    @SubscribeEvent
    static void onClose(PlayerContainerEvent.Close event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getContainer() instanceof AbstractFurnaceMenu menu) || !(menu.getSlot(0).container instanceof AbstractFurnaceBlockEntity furnace)) return;
        SingleRecipeInput input = new SingleRecipeInput(menu.getSlot(0).getItem());
        player.level().recipeAccess().getRecipeFor(RecipeType.SMELTING, input, player.level()).ifPresent(recipe -> {
            if (!allows(player.level(), furnace.getBlockPos(), recipe.value().assemble(input))) player.sendOverlayMessage(Component.translatable("aeolian.iron.needs_bellows"));
        });
    }
}
