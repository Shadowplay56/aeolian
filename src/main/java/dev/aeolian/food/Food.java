package dev.aeolian.food;

import com.mojang.serialization.Codec;
import dev.aeolian.Aeolian;
import dev.aeolian.animals.Animals;
import dev.aeolian.body.Thirst;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.WorldState;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ItemStackedOnOtherEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;

/**
 * Food gets a date when somebody takes it, and is spoiled from that calendar day on. The date is on the item, so it doesn't matter
 * where it lies until somebody looks. Only containers in the cool put the date off, see {@link FoodStorage}.
 */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class Food {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Aeolian.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Aeolian.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Aeolian.MOD_ID);
    private static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, Aeolian.MOD_ID);

    private static final TagKey<Item> SPOILS_FAST = tag("spoils_fast");
    private static final TagKey<Item> SPOILS = tag("spoils");
    private static final TagKey<Item> SPOILS_SLOWLY = tag("spoils_slowly");
    private static final TagKey<Item> DRIES_TO_MEAT = tag("dries_to_meat");
    private static final TagKey<Item> DRIES_TO_FISH = tag("dries_to_fish");
    private static final TagKey<Item> DRIES_TO_FRUIT = tag("dries_to_fruit");
    /** Dates of food that keeps for long are this part of its shelf life apart, or no two harvests would stack. */
    private static final int DATES = 6;

    public static final DeferredBlock<DryingRackBlock> DRYING_RACK = BLOCKS.registerBlock("drying_rack", DryingRackBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(0.8F).sound(SoundType.WOOD).noOcclusion().ignitedByLava().pushReaction(PushReaction.DESTROY));
    public static final DeferredItem<BlockItem> DRYING_RACK_ITEM = ITEMS.registerSimpleBlockItem(DRYING_RACK);
    public static final DeferredItem<Item> DRIED_MEAT = food("dried_meat", 5, 0.6F);
    public static final DeferredItem<Item> DRIED_FISH = food("dried_fish", 4, 0.5F);
    public static final DeferredItem<Item> DRIED_FRUIT = food("dried_fruit", 3, 0.4F);
    public static final DeferredItem<Item> SMOKED_MEAT = food("smoked_meat", 7, 0.7F);
    public static final DeferredItem<Item> SMOKED_FISH = food("smoked_fish", 5, 0.6F);
    public static final DeferredItem<Item> SPOILED_FOOD = food("spoiled_food", 1, 0);

    public static final Supplier<BlockEntityType<DryingRackBlockEntity>> DRYING_RACK_ENTITY = BLOCK_ENTITIES.register("drying_rack",
            () -> new BlockEntityType<>(DryingRackBlockEntity::new, DRYING_RACK.get()));
    /** The calendar day on which it is spoiled. */
    private static final Supplier<DataComponentType<Integer>> SPOILS_ON = COMPONENTS.register("spoils_on",
            () -> DataComponentType.<Integer>builder().persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT).build());

    private Food() {}

    public static void register(IEventBus modBus) {
        for (DeferredRegister<?> register : new DeferredRegister<?>[] {BLOCKS, ITEMS, BLOCK_ENTITIES, COMPONENTS}) register.register(modBus);
    }

    private static TagKey<Item> tag(String name) {
        return TagKey.create(Registries.ITEM, Aeolian.id(name));
    }

    private static DeferredItem<Item> food(String name, int nutrition, float saturation) {
        return ITEMS.registerSimpleItem(name, p -> p.food(new FoodProperties.Builder().nutrition(nutrition).saturationModifier(saturation).build()));
    }

    /** Days this keeps when it is fresh, or 0 if it doesn't spoil. */
    private static int shelfLife(ItemStack stack) {
        if (!AeolianConfig.enabled(Part.FOOD)) return 0;
        AeolianConfig.Preset preset = AeolianConfig.preset();
        return stack.is(SPOILS_FAST) ? preset.rawDays.get() : stack.is(SPOILS) ? preset.cookedDays.get() : stack.is(SPOILS_SLOWLY) ? preset.cropDays.get() : 0;
    }

    /** Days until this spoils, or -1 if it keeps. */
    public static int daysLeft(ItemStack stack, double day) {
        int life = shelfLife(stack);
        if (life == 0) return -1;
        Integer date = stack.get(SPOILS_ON.get());
        return date == null ? life : Math.max(0, (int) Math.ceil(date - day));
    }

    private static int freshDate(int life, double day) {
        int step = Math.max(1, life / DATES);
        return Math.floorDiv((int) Math.round(day) + life + step / 2, step) * step;
    }

    /**
     * Puts a date on new food and turns food into spoiled food when its date has come.
     *
     * @param kept days it has spent in the cool and that don't count
     * @return what is there now, which may be the same stack
     */
    static ItemStack age(ItemStack stack, double day, int kept) {
        int life = shelfLife(stack);
        if (life == 0) return stack;
        Integer date = stack.get(SPOILS_ON.get());
        int fresh = freshDate(life, day);
        // Nothing is fresher than fresh, not even if somebody turned back the calendar.
        int now = date == null ? fresh : Math.min(date + kept, fresh);
        if (now <= day) return SPOILED_FOOD.toStack(stack.getCount());
        if (date == null || now != date) stack.set(SPOILS_ON.get(), now);
        return stack;
    }

    /** Fresh food that is already this many days old, like meat from a carcass. */
    public static ItemStack aged(ItemStack stack, double day, int days) {
        int life = shelfLife(stack);
        if (life > 0 && days > 0) stack.set(SPOILS_ON.get(), Math.max((int) Math.ceil(day), freshDate(life, day) - days));
        return stack;
    }

    /** Returns whether anything changed. */
    static boolean ageAll(Container container, double day, int kept) {
        boolean changed = false;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty()) continue;
            Integer before = stack.get(SPOILS_ON.get());
            ItemStack now = age(stack, day, kept);
            if (now != stack) container.setItem(slot, now);
            else if (java.util.Objects.equals(before, stack.get(SPOILS_ON.get()))) continue;
            changed = true;
        }
        return changed;
    }

    private static double today(ServerPlayer player) {
        return WorldState.get(player.level().getServer()).calendarDay();
    }

    @SubscribeEvent
    static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 0 || player.hasInfiniteMaterials() || !AeolianConfig.enabled(Part.FOOD)) return;
        ageAll(player.getInventory(), today(player), 0);
    }

    /** Dates what a player picks up and adds it to a stack of another day. */
    @SubscribeEvent
    static void onPickup(ItemEntityPickupEvent.Pre event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || player.hasInfiniteMaterials() || event.getItemEntity().hasPickUpDelay()) return;
        ItemStack stack = event.getItemEntity().getItem();
        int life = shelfLife(stack);
        if (life == 0) return;
        if (!stack.has(SPOILS_ON.get())) stack.set(SPOILS_ON.get(), freshDate(life, today(player)));
        ItemStack partner = partner(player.getInventory(), stack);
        if (partner != null) average(partner, stack);
    }

    /** A stack of the same food with another date and room for more. Null if a stack with the same date has room. */
    private static @Nullable ItemStack partner(Inventory inventory, ItemStack stack) {
        ItemStack partner = null;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack other = inventory.getItem(slot);
            if (other.getCount() >= other.getMaxStackSize()) continue;
            if (ItemStack.isSameItemSameComponents(other, stack)) return null;
            if (partner == null && differsOnlyInDate(other, stack)) partner = other;
        }
        return partner;
    }

    private static boolean differsOnlyInDate(ItemStack a, ItemStack b) {
        Integer date = a.get(SPOILS_ON.get());
        if (date == null || !b.has(SPOILS_ON.get()) || date.equals(b.get(SPOILS_ON.get())) || !a.is(b.getItem())) return false;
        ItemStack same = b.copy();
        same.set(SPOILS_ON.get(), date);
        return ItemStack.isSameItemSameComponents(a, same);
    }

    /** Gives both the date in between, by their numbers and rounded down, so nothing gets fresher. */
    private static void average(ItemStack a, ItemStack b) {
        long days = (long) a.get(SPOILS_ON.get()) * a.getCount() + (long) b.get(SPOILS_ON.get()) * b.getCount();
        int date = Math.toIntExact(Math.floorDiv(days, a.getCount() + b.getCount()));
        a.set(SPOILS_ON.get(), date);
        b.set(SPOILS_ON.get(), date);
    }

    /** Click one stack onto the other to put them together. */
    @SubscribeEvent
    static void onStack(ItemStackedOnOtherEvent event) {
        ItemStack inSlot = event.getSlot().getItem();
        ItemStack other = event.getCarriedSlotAccess().get();
        if (event.getClickAction() == ClickAction.PRIMARY && event.getSlot().mayPlace(other) && inSlot.getCount() < inSlot.getMaxStackSize() && differsOnlyInDate(inSlot, other)) average(inSlot, other);
    }

    @SubscribeEvent
    static void onEat(LivingEntityUseItemEvent.Finish event) {
        if (event.getEntity() instanceof Player player && !player.level().isClientSide() && event.getItem().is(SPOILED_FOOD)) {
            player.addEffect(new MobEffectInstance(Thirst.STOMACH_ILLNESS, AeolianConfig.preset().illnessSeconds.get() * 20));
        }
    }

    /** What this turns into on a drying rack, or nothing. */
    static @Nullable Item dried(ItemStack stack, boolean smoked) {
        if (stack.is(DRIES_TO_MEAT)) return smoked ? SMOKED_MEAT.get() : DRIED_MEAT.get();
        if (stack.is(DRIES_TO_FISH)) return smoked ? SMOKED_FISH.get() : DRIED_FISH.get();
        if (stack.is(Animals.RAW_HIDE)) return Items.LEATHER;
        return stack.is(DRIES_TO_FRUIT) ? DRIED_FRUIT.get() : null;
    }
}
