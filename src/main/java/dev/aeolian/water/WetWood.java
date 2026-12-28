package dev.aeolian.water;

import com.mojang.serialization.Codec;
import dev.aeolian.Aeolian;
import dev.aeolian.body.Warmth;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.WorldState;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.furnace.FurnaceFuelBurnTimeEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jspecify.annotations.Nullable;

/** Logs and planks that were out in the rain are no fuel until they are dry. In a pack or a chest they dry by themselves, faster near a fire. */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class WetWood {
    private static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, Aeolian.MOD_ID);
    private static final TagKey<Item> SOAKS = TagKey.create(Registries.ITEM, Aeolian.id("soaks"));

    /** When it will be dry, in seconds of the calendar. */
    private static final Supplier<DataComponentType<Integer>> DRY_ON = COMPONENTS.register("dry_on",
            () -> DataComponentType.<Integer>builder().persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT).build());
    private static final int SECONDS_PER_DAY = 1200;
    private static final int TICKS = 20;
    /** Not every second, because the hand moves each time what it holds changes. */
    private static final int FIRE_SECONDS = 5;

    private WetWood() {}

    public static void register(IEventBus modBus) {
        COMPONENTS.register(modBus);
    }

    static int second(double day) {
        return (int) Math.floor(day * SECONDS_PER_DAY);
    }

    private static int now(MinecraftServer server) {
        return second(WorldState.get(server).calendarDay());
    }

    /** Minutes until this is dry, or 0 if it isn't wet. */
    public static int minutesLeft(ItemStack stack, double calendarDay) {
        Integer date = stack.get(DRY_ON.get());
        return date == null || !AeolianConfig.enabled(Part.WATER) ? 0 : Math.max(0, (int) Math.ceil((date - second(calendarDay)) / 60.0));
    }

    public static boolean isWet(ItemStack stack) {
        Integer date = stack.get(DRY_ON.get());
        if (date == null || !AeolianConfig.enabled(Part.WATER)) return false;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null || date > now(server);
    }

    /** Wet from now on. */
    static void soak(ServerLevel level, ItemStack stack) {
        if (stack.is(SOAKS)) stack.set(DRY_ON.get(), now(level.getServer()) + second(AeolianConfig.preset().woodDryDays.get()));
    }

    /** What is made of wet wood is wet too. */
    public static ItemStack craft(Iterable<ItemStack> from, ItemStack result) {
        if (!result.is(SOAKS)) return result;
        for (ItemStack stack : from) if (isWet(stack) && later(stack, result)) result.set(DRY_ON.get(), stack.get(DRY_ON.get()));
        return result;
    }

    private static boolean later(ItemStack stack, ItemStack than) {
        return stack.getOrDefault(DRY_ON.get(), 0) > than.getOrDefault(DRY_ON.get(), 0);
    }

    @SubscribeEvent
    static void onFuel(FurnaceFuelBurnTimeEvent event) {
        if (isWet(event.getItemStack())) event.setBurnTime(0);
    }

    @SubscribeEvent
    static void onDrops(BlockDropsEvent event) {
        if (!Rain.isWet(event.getLevel(), event.getPos())) return;
        for (ItemEntity drop : event.getDrops()) soak(event.getLevel(), drop.getItem());
    }

    @SubscribeEvent
    static void onTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof ItemEntity item) || item.tickCount % TICKS != 0 || !(item.level() instanceof ServerLevel level) || !level.isRaining()
                || item.tickCount < AeolianConfig.preset().woodSoakSeconds.get() * TICKS || !item.getItem().is(SOAKS)
                || !AeolianConfig.enabled(Part.WATER) || !AeolianConfig.simulates(level) || !level.isRainingAt(item.blockPosition())) return;
        // Once a minute is enough. A new stack, or clients wouldn't hear of it.
        if (minutesLeft(item.getItem(), WorldState.get(level.getServer()).calendarDay()) * 60 > second(AeolianConfig.preset().woodDryDays.get()) - 60) return;
        ItemStack wet = item.getItem().copy();
        soak(level, wet);
        item.setItem(wet);
    }

    /** Wood in a pack dries together, or every log would need a slot of its own. */
    @SubscribeEvent
    static void onTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount % TICKS == 0) dry(player, now(player.level().getServer()));
    }

    static void dry(ServerPlayer player, int now) {
        Inventory inventory = player.getInventory();
        int latest = latest(inventory);
        if (latest == 0) return;
        if (player.tickCount / TICKS % FIRE_SECONDS == 0 && Warmth.isNearFire(player)) latest -= (int) ((AeolianConfig.preset().woodAtFire.get() - 1) * FIRE_SECONDS);
        boolean dry = latest <= now;
        for (ItemStack stack : inventory) {
            Integer date = stack.get(DRY_ON.get());
            if (date == null) continue;
            if (!dry) {
                if (date != latest) stack.set(DRY_ON.get(), latest);
                continue;
            }
            stack.remove(DRY_ON.get());
            for (ItemStack other : inventory) {
                if (other == stack || stack.isEmpty() || !ItemStack.isSameItemSameComponents(stack, other)) continue;
                int moved = Math.min(stack.getCount(), other.getMaxStackSize() - other.getCount());
                other.grow(moved);
                stack.shrink(moved);
            }
        }
    }

    private static int latest(Inventory inventory) {
        int latest = 0;
        for (ItemStack stack : inventory) latest = Math.max(latest, stack.getOrDefault(DRY_ON.get(), 0));
        return latest;
    }

    @SubscribeEvent
    static void onPickup(ItemEntityPickupEvent.Pre event) {
        Integer date = event.getItemEntity().getItem().get(DRY_ON.get());
        if (date == null || !(event.getPlayer() instanceof ServerPlayer player) || event.getItemEntity().hasPickUpDelay()) return;
        int latest = Math.max(date, latest(player.getInventory()));
        event.getItemEntity().getItem().set(DRY_ON.get(), latest);
        for (ItemStack stack : player.getInventory()) if (stack.has(DRY_ON.get())) stack.set(DRY_ON.get(), latest);
    }
}
