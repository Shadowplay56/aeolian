package dev.aeolian.earlygame;

import com.mojang.serialization.MapCodec;
import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** The blocks, items and tags of the first ten steps, see section 6 of the design. */
public final class EarlyGame {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Aeolian.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Aeolian.MOD_ID);
    private static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities(Aeolian.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Aeolian.MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Aeolian.MOD_ID);
    private static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, Aeolian.MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, Aeolian.MOD_ID);
    private static final DeferredRegister<PlacementModifierType<?>> PLACEMENTS = DeferredRegister.create(Registries.PLACEMENT_MODIFIER_TYPE, Aeolian.MOD_ID);
    private static final DeferredRegister<RecipeSerializer<?>> RECIPES = DeferredRegister.create(Registries.RECIPE_SERIALIZER, Aeolian.MOD_ID);
    private static final DeferredRegister<MapCodec<? extends IGlobalLootModifier>> LOOT_MODIFIERS = DeferredRegister.create(NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, Aeolian.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Aeolian.MOD_ID);

    /** Rock you can knap flint on. */
    public static final TagKey<Block> KNAPPING_STONES = blockTag("knapping_stones");
    /** Plants that give fibre when cut with a knife. */
    public static final TagKey<Block> FIBRE_PLANTS = blockTag("fibre_plants");
    /** Rock that cracks when it is heated and then doused. */
    public static final TagKey<Block> CRACKS_WHEN_HOT = blockTag("cracks_when_hot");
    public static final TagKey<Item> KNIVES = itemTag("knives");
    /** Dry things that catch the ember of a fire drill. */
    public static final TagKey<Item> TINDER = itemTag("tinder");
    /** Fuel that burns hot enough to melt copper. */
    public static final TagKey<Item> HOT_FUELS = itemTag("hot_fuels");
    public static final TagKey<Item> WATER_BUCKETS = itemTag("water_buckets");

    private static final ToolMaterial FLINT = new ToolMaterial(BlockTags.INCORRECT_FOR_WOODEN_TOOL, 80, 3.0F, 0.5F, 5, itemTag("flint_tool_materials"));

    public static final DeferredBlock<LooseBlock> LOOSE_ROCK = BLOCKS.registerBlock("loose_rock", p -> new LooseBlock(p, () -> EarlyGame.LOOSE_ROCK_ITEM.get()), () -> loose(SoundType.STONE));
    public static final DeferredBlock<LooseBlock> LOOSE_STICK = BLOCKS.registerBlock("loose_stick", p -> new LooseBlock(p, () -> Items.STICK), () -> loose(SoundType.WOOD));
    public static final DeferredBlock<LooseBlock> LOOSE_FLINT = BLOCKS.registerBlock("loose_flint", p -> new LooseBlock(p, () -> Items.FLINT), () -> loose(SoundType.STONE));
    public static final DeferredBlock<PrimitiveCampfireBlock> PRIMITIVE_CAMPFIRE = BLOCKS.registerBlock("primitive_campfire", PrimitiveCampfireBlock::new,
            () -> BlockBehaviour.Properties.ofFullCopy(Blocks.CAMPFIRE).overrideLootTable(java.util.Optional.empty()));
    public static final DeferredBlock<PrimitiveFurnaceBlock> PRIMITIVE_FURNACE = BLOCKS.registerBlock("primitive_furnace", PrimitiveFurnaceBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_BROWN).strength(1.5F).sound(SoundType.PACKED_MUD)
                    .lightLevel(state -> state.getValue(BlockStateProperties.LIT) ? 13 : 0));
    public static final DeferredBlock<ClayPotBlock> CLAY_POT = BLOCKS.registerBlock("clay_pot", ClayPotBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_ORANGE).strength(0.5F).sound(SoundType.DECORATED_POT).noOcclusion().pushReaction(PushReaction.DESTROY));
    public static final DeferredBlock<SmoulderingLogBlock> SMOULDERING_LOG = BLOCKS.registerBlock("smouldering_log", SmoulderingLogBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(1.0F).sound(SoundType.WOOD).lightLevel(state -> 5).noLootTable());
    public static final DeferredBlock<Block> CHARCOAL_LOG = BLOCKS.registerBlock("charcoal_log", CharcoalLogBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(0.8F).sound(SoundType.GRAVEL).noLootTable());

    public static final DeferredItem<BlockItem> LOOSE_ROCK_ITEM = ITEMS.registerSimpleBlockItem(LOOSE_ROCK);
    public static final DeferredItem<Item> FLINT_BLADE = ITEMS.registerSimpleItem("flint_blade");
    public static final DeferredItem<Item> FLINT_KNIFE = ITEMS.registerSimpleItem("flint_knife", p -> p.sword(FLINT, 1.5F, -2.0F));
    public static final DeferredItem<Item> PLANT_FIBRE = ITEMS.registerSimpleItem("plant_fibre");
    public static final DeferredItem<Item> ROPE = ITEMS.registerSimpleItem("rope");
    public static final DeferredItem<AxeItem> FLINT_AXE = ITEMS.registerItem("flint_axe", p -> new AxeItem(FLINT, 5.5F, -3.2F, p));
    public static final DeferredItem<FireDrillItem> FIRE_DRILL = ITEMS.registerItem("fire_drill", FireDrillItem::new, p -> p.durability(24));
    public static final DeferredItem<BlockItem> PRIMITIVE_CAMPFIRE_ITEM = ITEMS.registerSimpleBlockItem(PRIMITIVE_CAMPFIRE);
    public static final DeferredItem<Item> UNFIRED_CLAY_POT = ITEMS.registerSimpleItem("unfired_clay_pot", p -> p.stacksTo(16));
    public static final DeferredItem<BlockItem> CLAY_POT_ITEM = ITEMS.registerSimpleBlockItem(CLAY_POT, p -> p.stacksTo(16));
    public static final DeferredItem<Item> UNFIRED_CLAY_BUCKET = ITEMS.registerSimpleItem("unfired_clay_bucket", p -> p.stacksTo(16));
    public static final DeferredItem<ClayBucketItem.Empty> CLAY_BUCKET = ITEMS.registerItem("clay_bucket", ClayBucketItem.Empty::new, p -> p.stacksTo(16));
    public static final DeferredItem<ClayBucketItem> CLAY_WATER_BUCKET = ITEMS.registerItem("clay_water_bucket", p -> new ClayBucketItem(p, false), () -> filledBucket());
    public static final DeferredItem<ClayBucketItem> CLAY_CLEAN_WATER_BUCKET = ITEMS.registerItem("clay_clean_water_bucket", p -> new ClayBucketItem(p, true), () -> filledBucket());
    public static final DeferredItem<Item> UNFIRED_PICKAXE_MOULD = ITEMS.registerSimpleItem("unfired_pickaxe_mould", p -> p.stacksTo(16));
    public static final DeferredItem<Item> PICKAXE_MOULD = ITEMS.registerSimpleItem("pickaxe_mould", p -> p.stacksTo(16));
    public static final DeferredItem<Item> RUBBLE = ITEMS.registerSimpleItem("rubble");
    public static final DeferredItem<BlockItem> PRIMITIVE_FURNACE_ITEM = ITEMS.registerSimpleBlockItem(PRIMITIVE_FURNACE);
    public static final DeferredItem<Item> COPPER_PICKAXE_HEAD = ITEMS.registerSimpleItem("copper_pickaxe_head");

    public static final Supplier<EntityType<FallingTree>> FALLING_TREE = ENTITIES.registerEntityType("falling_tree", FallingTree::new, MobCategory.MISC,
            builder -> builder.sized(1, 1).clientTrackingRange(10).updateInterval(20).noLootTable().noSummon().fireImmune());
    public static final Supplier<BlockEntityType<PrimitiveFurnaceBlockEntity>> PRIMITIVE_FURNACE_ENTITY = BLOCK_ENTITIES.register("primitive_furnace",
            () -> new BlockEntityType<>(PrimitiveFurnaceBlockEntity::new, PRIMITIVE_FURNACE.get()));
    /** Fuel and heat of a primitive campfire, which otherwise is a vanilla campfire. */
    public static final Supplier<AttachmentType<Hearth>> HEARTH = ATTACHMENTS.register("hearth", () -> AttachmentType.builder(Hearth::new).serialize(Hearth.CODEC).build());
    /** On a water bottle: it was filled with treated water. */
    public static final Supplier<DataComponentType<Unit>> CLEAN_WATER = COMPONENTS.register("clean_water",
            () -> DataComponentType.<Unit>builder().persistent(Unit.CODEC).networkSynchronized(StreamCodec.unit(Unit.INSTANCE)).build());

    static {
        FEATURES.register("dead_tree", DeadTreeFeature::new);
        PLACEMENTS.register("if_enabled", () -> IfEnabled.TYPE);
        RECIPES.register("vanilla_only", () -> VanillaOnlyRecipe.SERIALIZER);
        LOOT_MODIFIERS.register("step_skips", () -> LuckyFinds.CODEC);
        TABS.register("aeolian", () -> CreativeModeTab.builder().title(Component.translatable("itemGroup.aeolian")).icon(() -> FLINT_AXE.toStack())
                .displayItems((parameters, output) -> BuiltInRegistries.ITEM.stream().filter(item -> item.builtInRegistryHolder().key().identifier().getNamespace().equals(Aeolian.MOD_ID)).forEach(output::accept)).build());
    }

    /** Keeps loose items and dead trees out of new land while the early game is switched off. */
    private static final class IfEnabled extends PlacementFilter {
        static final IfEnabled INSTANCE = new IfEnabled();
        static final PlacementModifierType<IfEnabled> TYPE = () -> MapCodec.unit(INSTANCE);

        @Override
        protected boolean shouldPlace(PlacementContext context, RandomSource random, BlockPos origin) {
            return enabled();
        }

        @Override
        public PlacementModifierType<?> type() {
            return TYPE;
        }
    }

    private EarlyGame() {}

    public static void register(IEventBus modBus) {
        for (DeferredRegister<?> register : new DeferredRegister<?>[] {BLOCKS, ITEMS, ENTITIES, BLOCK_ENTITIES, ATTACHMENTS, COMPONENTS, FEATURES, PLACEMENTS, RECIPES, LOOT_MODIFIERS, TABS}) {
            register.register(modBus);
        }
        modBus.addListener((BlockEntityTypeAddBlocksEvent event) -> event.modify(BlockEntityType.CAMPFIRE, PRIMITIVE_CAMPFIRE.get()));
    }

    static boolean enabled() {
        return AeolianConfig.enabled(Part.EARLYGAME);
    }

    /** Ticks an advancement for something no item in the inventory can show. */
    public static void award(ServerPlayer player, String advancement) {
        var holder = player.level().getServer().getAdvancements().get(Aeolian.id("early_game/" + advancement));
        if (holder != null) player.getAdvancements().award(holder, "done");
    }

    private static BlockBehaviour.Properties loose(SoundType sound) {
        return BlockBehaviour.Properties.of().noCollision().instabreak().replaceable().sound(sound).pushReaction(PushReaction.DESTROY);
    }

    private static Item.Properties filledBucket() {
        return new Item.Properties().stacksTo(1).craftRemainder(CLAY_BUCKET.get());
    }

    private static TagKey<Block> blockTag(String name) {
        return TagKey.create(Registries.BLOCK, Aeolian.id(name));
    }

    private static TagKey<Item> itemTag(String name) {
        return TagKey.create(Registries.ITEM, Aeolian.id(name));
    }
}
