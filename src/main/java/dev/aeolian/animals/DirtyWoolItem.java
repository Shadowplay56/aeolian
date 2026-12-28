package dev.aeolian.animals;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.aeolian.body.Thirst;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;

/** Wool straight from the sheep. Washing it in open water, one piece per click, gives the wool blocks of the sheep's colour. */
public final class DirtyWoolItem extends Item {
    DirtyWoolItem(Properties properties) {
        super(properties);
    }

    /** All wool that comes from a sheep is dirty. */
    static final class FromSheep extends LootModifier {
        static final MapCodec<FromSheep> CODEC = RecordCodecBuilder.mapCodec(i -> codecStart(i).apply(i, FromSheep::new));

        private FromSheep(LootItemCondition[] conditions, int priority) {
            super(conditions, priority);
        }

        @Override
        public MapCodec<? extends IGlobalLootModifier> codec() {
            return CODEC;
        }

        @Override
        protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
            String table = context.getQueriedLootTableId().getPath();
            if (Animals.enabled() && (table.startsWith("shearing/sheep") || table.startsWith("entities/sheep"))) loot.replaceAll(stack -> stack.is(ItemTags.WOOL) ? dirty(stack) : stack);
            return loot;
        }
    }

    private static ItemStack dirty(ItemStack wool) {
        String name = BuiltInRegistries.ITEM.getKey(wool.getItem()).getPath();
        ItemStack stack = Animals.DIRTY_WOOL.toStack(wool.getCount());
        stack.set(DataComponents.BASE_COLOR, DyeColor.byName(name.replace("_wool", ""), DyeColor.WHITE));
        return stack;
    }

    private static Item clean(ItemStack dirty) {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(dirty.getOrDefault(DataComponents.BASE_COLOR, DyeColor.WHITE).getName() + "_wool"));
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (Thirst.lookedAt(player) == null) {
            Animals.say(player, "aeolian.wool.wash");
            return InteractionResult.FAIL;
        }
        ItemStack dirty = player.getItemInHand(hand);
        if (!level.isClientSide()) {
            player.getInventory().placeItemBackInInventory(new ItemStack(clean(dirty)));
            dirty.consume(1, player);
            level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_SPLASH, player.getSoundSource(), 0.3F, 1.4F);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> lines, TooltipFlag flag) {
        lines.accept(Component.translatable("color.minecraft." + stack.getOrDefault(DataComponents.BASE_COLOR, DyeColor.WHITE).getName()).withStyle(ChatFormatting.GRAY));
    }
}
