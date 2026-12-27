package dev.aeolian.earlygame;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Mobs never drop iron. Chests and villagers may hand out things that skip steps, unless that is switched off. */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
final class LuckyFinds extends LootModifier {
    static final MapCodec<LuckyFinds> CODEC = RecordCodecBuilder.mapCodec(i -> codecStart(i).apply(i, LuckyFinds::new));
    static final TagKey<Item> SKIPS_STEPS = TagKey.create(Registries.ITEM, Aeolian.id("skips_steps"));

    private LuckyFinds(LootItemCondition[] conditions, int priority) {
        super(conditions, priority);
    }

    @Override
    public MapCodec<? extends IGlobalLootModifier> codec() {
        return CODEC;
    }

    @Override
    protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
        if (!EarlyGame.enabled()) return loot;
        String table = context.getQueriedLootTableId().getPath();
        boolean lucky = !table.startsWith("blocks/") && !table.startsWith("entities/") && AeolianConfig.preset().luckyFinds.get();
        if (!lucky && !table.startsWith("blocks/")) loot.removeIf(stack -> stack.is(SKIPS_STEPS));
        return loot;
    }

    @SubscribeEvent
    static void onTrade(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide() || !EarlyGame.enabled() || AeolianConfig.preset().luckyFinds.get() || !(event.getTarget() instanceof AbstractVillager villager)) return;
        villager.getOffers().removeIf(offer -> offer.getResult().is(SKIPS_STEPS));
    }
}
