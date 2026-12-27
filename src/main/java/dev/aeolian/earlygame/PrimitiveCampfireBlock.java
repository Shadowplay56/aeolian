package dev.aeolian.earlygame;

import dev.aeolian.core.AeolianConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.crafting.RecipePropertySet;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

/** A vanilla campfire that is placed unlit, needs fuel, and heats the rock around it. */
public final class PrimitiveCampfireBlock extends CampfireBlock {
    PrimitiveCampfireBlock(Properties properties) {
        super(true, 1, properties);
        registerDefaultState(defaultBlockState().setValue(LIT, false));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return super.getStateForPlacement(context).setValue(LIT, false);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack stack) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity != null) entity.getData(EarlyGame.HEARTH).fuel = AeolianConfig.preset().campfireStartSeconds.get() * 20;
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.is(EarlyGame.FIRE_DRILL) || stack.is(Items.FLINT_AND_STEEL)) return InteractionResult.PASS;
        if (stack.is(EarlyGame.WATER_BUCKETS) && state.getValue(LIT)) {
            if (level instanceof ServerLevel server) {
                FireSetting.pour(server, pos, player);
                player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, stack.getCraftingRemainder().create()));
            }
            return InteractionResult.SUCCESS;
        }
        if (!stack.isEmpty() && !level.recipeAccess().propertySet(RecipePropertySet.CAMPFIRE_INPUT).test(stack)) {
            if (!(level instanceof ServerLevel server)) return level.fuelValues().isFuel(stack) ? InteractionResult.SUCCESS : InteractionResult.PASS;
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity != null && entity.getData(EarlyGame.HEARTH).addFuel(server, pos, player, stack)) {
                entity.setChanged();
                return InteractionResult.SUCCESS_SERVER;
            }
            return InteractionResult.PASS;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity != null && !level.isClientSide()) {
            Hearth hearth = entity.getData(EarlyGame.HEARTH);
            player.sendOverlayMessage(state.getValue(LIT) ? hearth.burnsFor() : Component.translatable(hearth.fuel > 0 ? "aeolian.fire.unlit" : "aeolian.fire.no_fuel"));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public boolean placeLiquid(LevelAccessor level, BlockPos pos, BlockState state, FluidState fluid) {
        if (state.getValue(LIT) && level instanceof ServerLevel server) {
            FireSetting.pour(server, pos, null);
            state = level.getBlockState(pos);
        }
        return super.placeLiquid(level, pos, state, fluid);
    }

    @Override
    protected java.util.List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        // A burned campfire is not worth much, or breaking and placing it would be free fuel.
        return java.util.List.of(new ItemStack(Items.STICK, 2));
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        BlockEntityTicker<T> vanilla = super.getTicker(level, state, type);
        if (level.isClientSide() || !state.getValue(LIT)) return vanilla;
        return (tickLevel, pos, tickState, entity) -> {
            if (vanilla != null) vanilla.tick(tickLevel, pos, tickState, entity);
            burn((ServerLevel) tickLevel, pos, tickState, entity);
        };
    }

    private static void burn(ServerLevel level, BlockPos pos, BlockState state, BlockEntity entity) {
        Hearth hearth = entity.getData(EarlyGame.HEARTH);
        boolean burns = hearth.burn();
        entity.setChanged();
        if (!burns) {
            douse(level, pos, state);
        } else if (FireSetting.isHot(hearth) && level.getGameTime() % 10 == 0) {
            FireSetting.glow(level, pos);
        }
    }

    static void douse(ServerLevel level, BlockPos pos, BlockState state) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity != null) entity.getData(EarlyGame.HEARTH).heat = 0;
        level.setBlock(pos, state.setValue(LIT, false), Block.UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.GENERIC_EXTINGUISH_FIRE, SoundSource.BLOCKS, 0.8F, 1);
    }
}
