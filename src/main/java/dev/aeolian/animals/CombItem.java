package dev.aeolian.animals;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import org.jspecify.annotations.Nullable;

/** Stays in the crafting grid and wears a little every time. */
public final class CombItem extends Item {
    CombItem(Properties properties) {
        super(properties);
    }

    @Override
    public @Nullable ItemStackTemplate getCraftingRemainder(ItemInstance instance) {
        if (!(instance instanceof ItemStack stack) || stack.getDamageValue() + 1 >= stack.getMaxDamage()) return null;
        ItemStack worn = stack.copyWithCount(1);
        worn.setDamageValue(stack.getDamageValue() + 1);
        return ItemStackTemplate.fromNonEmptyStack(worn);
    }
}
