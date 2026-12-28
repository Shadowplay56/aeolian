package dev.aeolian.caves;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The blocks and tags of the caves: ceilings that need support, and air that needs a way in. */
public final class Caves {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Aeolian.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Aeolian.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Aeolian.MOD_ID);

    /** Rock that comes down when nothing holds it. */
    static final TagKey<Block> CAVES_IN = TagKey.create(Registries.BLOCK, Aeolian.id("caves_in"));
    /** Birds that pass out in bad air long before a player does. */
    static final TagKey<EntityType<?>> CAGE_BIRDS = TagKey.create(Registries.ENTITY_TYPE, Aeolian.id("cage_birds"));

    public static final DeferredBlock<SupportBeamBlock> SUPPORT_BEAM = BLOCKS.registerBlock("support_beam", SupportBeamBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2).sound(SoundType.WOOD).noOcclusion());
    public static final DeferredBlock<CageBlock> CAGE = BLOCKS.registerBlock("cage", CageBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(0.4F).sound(SoundType.WOOD).noOcclusion());

    public static final DeferredItem<BlockItem> SUPPORT_BEAM_ITEM = ITEMS.registerSimpleBlockItem(SUPPORT_BEAM);
    public static final DeferredItem<BlockItem> CAGE_ITEM = ITEMS.registerSimpleBlockItem(CAGE, p -> p.stacksTo(16));

    public static final Supplier<BlockEntityType<CageBlockEntity>> CAGE_ENTITY = BLOCK_ENTITIES.register("cage", () -> new BlockEntityType<>(CageBlockEntity::new, CAGE.get()));

    private Caves() {}

    public static void register(IEventBus modBus) {
        for (DeferredRegister<?> register : new DeferredRegister<?>[] {BLOCKS, ITEMS, BLOCK_ENTITIES}) register.register(modBus);
        Air.register(modBus);
    }

    public static boolean isOn(Level level) {
        return AeolianConfig.enabled(Part.CAVES) && AeolianConfig.simulates(level);
    }
}
