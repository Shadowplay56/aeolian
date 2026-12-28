package dev.aeolian.animals;

import dev.aeolian.core.AeolianConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.level.Level;

/** Hold it to spin combed wool from the inventory into yarn. */
public final class SpindleItem extends Item {
    SpindleItem(Properties properties) {
        super(properties);
    }

    private static ItemStack findWool(Player player) {
        for (ItemStack stack : player.getInventory()) if (stack.is(Animals.COMBED_WOOL)) return stack;
        return ItemStack.EMPTY;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (findWool(player).isEmpty()) {
            Animals.say(player, "aeolian.wool.comb");
            return InteractionResult.FAIL;
        }
        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity user) {
        return AeolianConfig.preset().spinSeconds.get() * 20;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.BRUSH;
    }

    @Override
    public void onUseTick(Level level, LivingEntity user, ItemStack stack, int ticksLeft) {
        if (!level.isClientSide() && ticksLeft % 8 == 0) level.playSound(null, user.blockPosition(), SoundEvents.WOOL_STEP, SoundSource.PLAYERS, 0.5F, 1.6F);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity user) {
        if (!(user instanceof ServerPlayer player)) return stack;
        ItemStack wool = findWool(player);
        if (wool.isEmpty()) return stack;
        wool.consume(1, player);
        player.getInventory().placeItemBackInInventory(Animals.YARN.toStack());
        stack.hurtAndBreak(1, player, player.getUsedItemHand());
        return stack;
    }
}
