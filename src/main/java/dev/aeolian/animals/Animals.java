package dev.aeolian.animals;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BedItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerSetSpawnEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Large animals leave a carcass, wool has to be washed and spun, and a bed takes both patience and yarn. */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class Animals {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Aeolian.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Aeolian.MOD_ID);
    private static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities(Aeolian.MOD_ID);
    private static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, Aeolian.MOD_ID);
    private static final DeferredRegister<MapCodec<? extends IGlobalLootModifier>> LOOT_MODIFIERS = DeferredRegister.create(NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, Aeolian.MOD_ID);

    static final TagKey<EntityType<?>> BEEF = entityTag("carcass_beef");
    static final TagKey<EntityType<?>> PORK = entityTag("carcass_pork");
    static final TagKey<EntityType<?>> MUTTON = entityTag("carcass_mutton");
    /** What an animal no longer drops, because it is still in the carcass. */
    public static final TagKey<Item> IN_CARCASS = TagKey.create(Registries.ITEM, Aeolian.id("in_carcass"));
    static final TagKey<Block> HOOKS = TagKey.create(Registries.BLOCK, Aeolian.id("hooks"));
    /** Below a hook, they keep the floor clean. */
    static final TagKey<Block> GRATES = TagKey.create(Registries.BLOCK, Aeolian.id("grates"));

    public static final DeferredBlock<HookBlock> ROPE_HOOK = BLOCKS.registerBlock("rope_hook", HookBlock::new, () -> hook(MapColor.WOOD, SoundType.WOOD));
    public static final DeferredBlock<HookBlock> IRON_HOOK = BLOCKS.registerBlock("iron_hook", HookBlock::new, () -> hook(MapColor.METAL, SoundType.CHAIN));
    public static final DeferredBlock<StainBlock> STAIN = BLOCKS.registerBlock("stain", StainBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(MapColor.NONE).strength(0).replaceable().noCollision().noOcclusion().noLootTable().randomTicks().pushReaction(PushReaction.DESTROY));
    public static final DeferredBlock<CarpetBlock> HIDE_RUG = BLOCKS.registerBlock("hide_rug", CarpetBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(0.1F).sound(SoundType.WOOL).ignitedByLava());
    public static final DeferredBlock<StrawMatBlock> STRAW_MAT = BLOCKS.registerBlock("straw_mat", StrawMatBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_YELLOW).strength(0.2F).sound(SoundType.GRASS).noOcclusion().ignitedByLava().pushReaction(PushReaction.DESTROY));

    public static final DeferredItem<BlockItem> ROPE_HOOK_ITEM = ITEMS.registerSimpleBlockItem(ROPE_HOOK);
    public static final DeferredItem<BlockItem> IRON_HOOK_ITEM = ITEMS.registerSimpleBlockItem(IRON_HOOK);
    public static final DeferredItem<Item> RAW_HIDE = ITEMS.registerSimpleItem("raw_hide");
    public static final DeferredItem<BlockItem> HIDE_RUG_ITEM = ITEMS.registerSimpleBlockItem(HIDE_RUG);
    public static final DeferredItem<WaterskinItem> WATERSKIN = ITEMS.registerItem("waterskin", WaterskinItem::new, p -> p.stacksTo(1));
    public static final DeferredItem<DirtyWoolItem> DIRTY_WOOL = ITEMS.registerItem("dirty_wool", DirtyWoolItem::new);
    public static final DeferredItem<CombItem> COMB = ITEMS.registerItem("flint_comb", CombItem::new, p -> p.durability(64));
    public static final DeferredItem<Item> COMBED_WOOL = ITEMS.registerSimpleItem("combed_wool");
    public static final DeferredItem<SpindleItem> SPINDLE = ITEMS.registerItem("hand_spindle", SpindleItem::new, p -> p.durability(64));
    public static final DeferredItem<Item> YARN = ITEMS.registerSimpleItem("yarn");
    public static final DeferredItem<Item> BEDDING = ITEMS.registerSimpleItem("bedding", p -> p.stacksTo(16));
    public static final DeferredItem<BedItem> STRAW_MAT_ITEM = ITEMS.registerItem("straw_mat", p -> new BedItem(STRAW_MAT.get(), p), p -> p.stacksTo(16).useBlockDescriptionPrefix());

    public static final Supplier<EntityType<Carcass>> CARCASS = ENTITIES.registerEntityType("carcass", Carcass::new, MobCategory.MISC,
            builder -> builder.sized(1.2F, 0.7F).clientTrackingRange(8).updateInterval(2).noLootTable().noSummon().fireImmune());
    /** Drinks left in a waterskin. */
    public static final Supplier<DataComponentType<Integer>> DRINKS = COMPONENTS.register("drinks",
            () -> DataComponentType.<Integer>builder().persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT).build());

    private static final int BURDEN_TICKS = 5;

    static {
        LOOT_MODIFIERS.register("dirty_wool", () -> DirtyWoolItem.FromSheep.CODEC);
    }

    private Animals() {}

    public static void register(IEventBus modBus) {
        for (DeferredRegister<?> register : new DeferredRegister<?>[] {BLOCKS, ITEMS, ENTITIES, COMPONENTS, LOOT_MODIFIERS}) register.register(modBus);
    }

    private static TagKey<EntityType<?>> entityTag(String name) {
        return TagKey.create(Registries.ENTITY_TYPE, Aeolian.id(name));
    }

    private static BlockBehaviour.Properties hook(MapColor color, SoundType sound) {
        return BlockBehaviour.Properties.of().mapColor(color).strength(0.5F).sound(sound).noOcclusion().noCollision().pushReaction(PushReaction.DESTROY);
    }

    public static boolean enabled() {
        return AeolianConfig.enabled(Part.ANIMALS);
    }

    static void say(Player player, String message) {
        if (player instanceof ServerPlayer) player.sendOverlayMessage(Component.translatable(message));
    }

    private static boolean leavesCarcass(LivingEntity entity) {
        return !entity.isBaby() && (entity.is(BEEF) || entity.is(PORK) || entity.is(MUTTON));
    }

    /** Pigs have a carcass, but no hide worth taking. */
    public static boolean leavesHide(EntityType<?> type) {
        return type.builtInRegistryHolder().is(BEEF) || type.builtInRegistryHolder().is(MUTTON);
    }

    @SubscribeEvent
    static void onDrops(LivingDropsEvent event) {
        LivingEntity animal = event.getEntity();
        if (!enabled() || !(animal.level() instanceof ServerLevel level) || !leavesCarcass(animal) || !level.getGameRules().get(GameRules.MOB_DROPS)) return;
        event.getDrops().removeIf(drop -> drop.getItem().is(IN_CARCASS));
        level.addFreshEntity(Carcass.of(level, animal));
        // The carcass falls over in its place. The game still needs the animal until the end of this blow.
        level.getServer().execute(animal::discard);
    }

    @SubscribeEvent
    static void onJoin(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof Wolf wolf && !event.getLevel().isClientSide()) wolf.goalSelector.addGoal(7, new EatCarcassGoal(wolf));
    }

    @SubscribeEvent
    static void onTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        StrawMatBlock.lieDown(player);
        if (player instanceof ServerPlayer server && player.tickCount % BURDEN_TICKS == 0) Carcass.updateBurden(server);
    }

    /** Puts down what is on the back: sneak and click on the ground with an empty hand. */
    @SubscribeEvent
    static void onClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (event.getHand() != InteractionHand.MAIN_HAND || !player.isSecondaryUseActive() || !player.getMainHandItem().isEmpty() || !Carcass.isCarrying(player)) return;
        if (player instanceof ServerPlayer server) {
            Carcass carcass = Carcass.carriedBy(server);
            if (carcass != null) carcass.putDown(event.getHitVec());
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    @SubscribeEvent
    static void onSetSpawn(PlayerSetSpawnEvent event) {
        if (event.getNewSpawn() == null || !event.getEntity().level().getBlockState(event.getNewSpawn()).is(STRAW_MAT)) return;
        event.setCanceled(true);
        say(event.getEntity(), "aeolian.mat.no_spawn");
    }
}
