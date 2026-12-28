package dev.aeolian.seasons;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.Climate;
import dev.aeolian.core.WorldState;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jspecify.annotations.Nullable;

/** Blocks of the seasons, and the calendar as players see it. */
public final class Seasons {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Aeolian.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Aeolian.MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Aeolian.MOD_ID);

    /** Things that give off warmth. Those that can be lit only do so while they burn. */
    public static final TagKey<Block> HEAT_SOURCES = TagKey.create(Registries.BLOCK, Aeolian.id("heat_sources"));

    public static final DeferredBlock<BareBranchesBlock> BARE_BRANCHES = BLOCKS.registerBlock("bare_branches", BareBranchesBlock::new,
            () -> BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_LEAVES).mapColor(MapColor.WOOD));
    public static final DeferredBlock<LeafPileBlock> LEAF_PILE = BLOCKS.registerBlock("leaf_pile", LeafPileBlock::new,
            () -> BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).noCollision().instabreak().replaceable().ignitedByLava().sound(SoundType.LEAF_LITTER)
                    .pushReaction(PushReaction.DESTROY).noLootTable());
    public static final DeferredItem<BlockItem> LEAF_PILE_ITEM = ITEMS.registerSimpleBlockItem(LEAF_PILE);

    /** The calendar day on a level, for the clients. It moves in small steps, and only levels with seasons have it. */
    private static final Supplier<AttachmentType<Double>> CALENDAR = ATTACHMENTS.register("calendar",
            () -> AttachmentType.builder(() -> 0.0).sync(ByteBufCodecs.DOUBLE).build());
    private static final double CALENDAR_STEP = 1 / 16.0;
    /** The same for {@link WorldState#drought()}. */
    private static final Supplier<AttachmentType<Double>> DROUGHT = ATTACHMENTS.register("drought",
            () -> AttachmentType.builder(() -> 0.0).sync(ByteBufCodecs.DOUBLE).build());
    private static final double DROUGHT_STEP = 1 / 32.0;

    private Seasons() {}

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        ATTACHMENTS.register(modBus);
    }

    public static void showCalendar(ServerLevel level) {
        WorldState state = WorldState.get(level.getServer());
        double day = state.calendarDay();
        Double shown = calendarDay(level);
        if (shown == null || Math.abs(day - shown) >= CALENDAR_STEP) level.setData(CALENDAR, day);
        if (Math.abs(state.drought() - drought(level)) >= DROUGHT_STEP) level.setData(DROUGHT, state.drought());
    }

    /** How dry the players see it where it can rain, from 0 to 1. */
    public static double drought(Level level) {
        Double drought = level.getExistingDataOrNull(DROUGHT);
        return drought == null ? 0 : drought;
    }

    /** The day the players see, or null in a dimension without seasons. */
    public static @Nullable Double calendarDay(Level level) {
        return level.getExistingDataOrNull(CALENDAR);
    }

    /** Whether this is one of these fires or furnaces, and lit. */
    public static boolean isBurning(BlockState state, TagKey<Block> fires) {
        return state.is(fires) && state.getOptionalValue(BlockStateProperties.LIT).orElse(true);
    }

    /** What leaves do on this day. Without seasons it is always summer for them. */
    public static LeafYear leafYear(double calendarDay) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        double summer = preset.summer.get();
        boolean seasons = AeolianConfig.enabled(Part.SEASONS);
        return new LeafYear(seasons ? Climate.season(calendarDay) : summer, seasons && LeafYear.isWarming(calendarDay, AeolianConfig.DAYS_PER_SEASON.get()), summer, preset.winter.get(),
                new LeafYear.Thresholds(preset.leavesTurn.get(), preset.leavesFall.get(), preset.leavesGone.get(), preset.leavesBud.get(), preset.leavesOut.get()));
    }
}
