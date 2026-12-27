package dev.aeolian.seasons;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.Climate;
import dev.aeolian.core.WorldState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.BonemealEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.BlockGrowFeatureEvent;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;

/** Crops and saplings wait while it is cold, except in a greenhouse: below glass and near something warm. */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class Growth {
    private static final int HIGHEST_ROOF = 24;

    private Growth() {}

    public static boolean isWarmEnough(ServerLevel level, BlockPos pos) {
        return isWarmEnough(level, pos, WorldState.get(level.getServer()).calendarDay());
    }

    static boolean isWarmEnough(ServerLevel level, BlockPos pos, double calendarDay) {
        return !AeolianConfig.enabled(Part.SEASONS) || !AeolianConfig.simulates(level)
                || Climate.temperature(level, pos, calendarDay).total() >= AeolianConfig.preset().plantsGrow.get()
                || isBelowGlass(level, pos) && isHeated(level, pos);
    }

    private static boolean isBelowGlass(ServerLevel level, BlockPos pos) {
        BlockPos.MutableBlockPos above = pos.mutable();
        for (int i = 0; i < HIGHEST_ROOF; i++) {
            BlockState state = level.getBlockState(above.move(Direction.UP));
            if (state.is(Tags.Blocks.GLASS_BLOCKS)) return !state.is(Tags.Blocks.GLASS_BLOCKS_TINTED);
            // A tall plant is no roof.
            if (!state.getCollisionShape(level, above).isEmpty() && !state.is(level.getBlockState(pos).getBlock())) return false;
        }
        return false;
    }

    private static boolean isHeated(ServerLevel level, BlockPos pos) {
        int reach = AeolianConfig.preset().heatReach.get();
        for (BlockPos near : BlockPos.withinManhattan(pos, reach, reach, reach)) {
            BlockState state = level.getBlockState(near);
            if (state.is(Seasons.HEAT_SOURCES) && state.getOptionalValue(BlockStateProperties.LIT).orElse(true)) return true;
        }
        return false;
    }

    @SubscribeEvent
    static void onCropGrow(CropGrowEvent.Pre event) {
        if (event.getLevel() instanceof ServerLevel level && !isWarmEnough(level, event.getPos())) event.setResult(CropGrowEvent.Pre.Result.DO_NOT_GROW);
    }

    @SubscribeEvent
    static void onTreeGrow(BlockGrowFeatureEvent event) {
        if (event.getLevel() instanceof ServerLevel level && !isWarmEnough(level, event.getPos())) event.setCanceled(true);
    }

    @SubscribeEvent
    static void onBonemeal(BonemealEvent event) {
        if (!event.isValidBonemealTarget() || !(event.getLevel() instanceof ServerLevel level) || isWarmEnough(level, event.getPos())) return;
        event.setCanceled(true);
        if (event.getPlayer() instanceof ServerPlayer player) player.sendOverlayMessage(Component.translatable("aeolian.growth.too_cold"));
    }

    @SubscribeEvent
    static void onPlant(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        if ((event.getPlacedBlock().is(BlockTags.CROPS) || event.getPlacedBlock().is(BlockTags.SAPLINGS)) && !isWarmEnough(level, event.getPos())) {
            player.sendOverlayMessage(Component.translatable("aeolian.growth.too_cold"));
        }
    }
}
