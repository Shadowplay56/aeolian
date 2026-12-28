package dev.aeolian.earlygame;

import dev.aeolian.core.AeolianConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jspecify.annotations.Nullable;

/** Step 11: soft iron fresh from the primitive furnace. Put it on rock and hammer it before it is cold. Cold, it is an iron lump again. */
public final class GlowingClumpItem extends Item {
    GlowingClumpItem(Properties properties) {
        super(properties);
    }

    static ItemStack fresh(Level level) {
        return until(level.getGameTime() + AeolianConfig.preset().glowSeconds.get() * 20L);
    }

    static ItemStack until(long coolsAt) {
        ItemStack stack = Iron.GLOWING_CLUMP.toStack();
        stack.set(Iron.COOLS_AT.get(), coolsAt);
        return stack;
    }

    private static boolean isCold(ItemStack stack, Level level) {
        return level.getGameTime() >= stack.getOrDefault(Iron.COOLS_AT.get(), Long.MAX_VALUE);
    }

    static void hiss(ServerLevel level, BlockPos pos) {
        level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.4F, 1.4F);
    }

    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity owner, @Nullable EquipmentSlot slot) {
        if (!(owner instanceof Player player)) return;
        // One from the creative inventory has no time yet.
        if (!stack.has(Iron.COOLS_AT.get())) stack.set(Iron.COOLS_AT.get(), level.getGameTime() + AeolianConfig.preset().glowSeconds.get() * 20L);
        if (!isCold(stack, level)) return;
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) if (inventory.getItem(i) == stack) inventory.setItem(i, Iron.LUMP.toStack());
        hiss(level, player.blockPosition());
        player.sendOverlayMessage(Component.translatable("aeolian.iron.cold"));
    }

    @Override
    public boolean onEntityItemUpdate(ItemStack stack, ItemEntity entity) {
        if (entity.level() instanceof ServerLevel level && isCold(stack, level)) {
            entity.setItem(Iron.LUMP.toStack());
            hiss(level, entity.blockPosition());
        }
        return false;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos().above();
        Player player = context.getPlayer();
        if (context.getClickedFace() != Direction.UP || !level.getBlockState(context.getClickedPos()).is(EarlyGame.KNAPPING_STONES) || !level.getBlockState(pos).canBeReplaced()
                || !Iron.CLUMP.get().defaultBlockState().canSurvive(level, pos)) {
            if (player != null && !level.isClientSide()) player.sendOverlayMessage(Component.translatable("aeolian.iron.on_rock"));
            return InteractionResult.FAIL;
        }
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        level.setBlock(pos, Iron.CLUMP.get().defaultBlockState(), Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof IronClumpBlockEntity clump) {
            clump.coolsAt = context.getItemInHand().getOrDefault(Iron.COOLS_AT.get(), level.getGameTime());
            clump.setChanged();
        }
        level.playSound(null, pos, SoundEvents.NETHERITE_BLOCK_PLACE, SoundSource.BLOCKS, 1, 1.2F);
        context.getItemInHand().consume(1, player);
        return InteractionResult.SUCCESS_SERVER;
    }
}
