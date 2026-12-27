package dev.aeolian.food;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.Climate;
import dev.aeolian.core.WorldState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** What hangs on a drying rack. It doesn't spoil there: it either dries or waits for better weather. */
public final class DryingRackBlockEntity extends BlockEntity {
    public static final int SLOTS = 4;
    private static final int TICKS = 20;
    /** After more than this many days away, only the temperature decides. Nobody knows whether it rained. */
    private static final double SHORT_VISIT = 1;
    /** A campfire only smokes while somebody is near, so a skipped night counts for no more than this. */
    private static final double MOST_SMOKE = 0.01;

    enum Weather { SMOKE, DRY, NOT_DRY }

    private final NonNullList<ItemStack> items = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
    /** How far each piece is, from 0 to 1. */
    private final double[] progress = new double[SLOTS];
    /** The calendar day up to which it has dried. */
    private double day = Double.NaN;

    DryingRackBlockEntity(BlockPos pos, BlockState state) {
        super(Food.DRYING_RACK_ENTITY.get(), pos, state);
    }

    public ItemStack item(int slot) {
        return items.get(slot);
    }

    boolean isEmpty() {
        return items.stream().allMatch(ItemStack::isEmpty);
    }

    static void tick(Level level, BlockPos pos, BlockState state, DryingRackBlockEntity rack) {
        if (level instanceof ServerLevel server && level.getGameTime() % TICKS == 0) rack.dry(server, WorldState.get(server.getServer()).calendarDay());
    }

    void dry(ServerLevel level, double today) {
        double days = Double.isNaN(day) ? 0 : Math.max(0, today - day);
        day = today;
        if (isEmpty() || days == 0) return;
        AeolianConfig.Preset preset = AeolianConfig.preset();
        Weather weather = weather(level);
        boolean smoke = weather == Weather.SMOKE;
        double gain = days > SHORT_VISIT ? warmDays(level, today - days, today) / preset.dryDays.get()
                : smoke ? Math.min(days, MOST_SMOKE) / preset.smokeDays.get() : weather == Weather.DRY ? days / preset.dryDays.get() : 0;
        if (gain == 0) return;
        boolean finished = false;
        for (int slot = 0; slot < SLOTS; slot++) {
            Item result = Food.dried(items.get(slot), smoke);
            if (result == null || (progress[slot] += gain) < 1) continue;
            items.set(slot, new ItemStack(result));
            progress[slot] = 0;
            finished = true;
        }
        if (finished) show();
        else setChanged();
    }

    private double warmDays(ServerLevel level, double from, double to) {
        double place = Climate.place(level, level.getBiome(worldPosition).value(), worldPosition.getY());
        int steps = (int) Math.ceil(to - from);
        double warm = 0;
        for (int i = 0; i < steps; i++) if (place + Climate.season(from + (to - from) * i / steps) >= AeolianConfig.preset().dryAbove.get()) warm += (to - from) / steps;
        return warm;
    }

    Weather weather(ServerLevel level) {
        if (CampfireBlock.isSmokeyPos(level, worldPosition)) return Weather.SMOKE;
        boolean dry = Climate.temperature(level, worldPosition).total() >= AeolianConfig.preset().dryAbove.get() && !level.isRainingAt(worldPosition.above());
        return dry ? Weather.DRY : Weather.NOT_DRY;
    }

    /** Hangs up one piece of this stack. Returns false if the rack is full. */
    boolean hang(ItemStack stack) {
        for (int slot = 0; slot < SLOTS; slot++) {
            if (!items.get(slot).isEmpty()) continue;
            items.set(slot, stack.copyWithCount(1));
            progress[slot] = 0;
            show();
            return true;
        }
        return false;
    }

    /** Something that is done, or else the last piece. */
    ItemStack takeDown() {
        int best = -1;
        for (int slot = 0; slot < SLOTS; slot++) {
            if (items.get(slot).isEmpty()) continue;
            best = slot;
            if (Food.dried(items.get(slot), false) == null) break;
        }
        ItemStack taken = items.set(best, ItemStack.EMPTY);
        show();
        return taken;
    }

    private void show() {
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null) Containers.dropContents(level, pos, items);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        items.clear();
        ContainerHelper.loadAllItems(input, items);
        for (int slot = 0; slot < SLOTS; slot++) progress[slot] = input.getDoubleOr("Progress" + slot, 0);
        day = input.getDoubleOr("Day", Double.NaN);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        ContainerHelper.saveAllItems(output, items, true);
        for (int slot = 0; slot < SLOTS; slot++) output.putDouble("Progress" + slot, progress[slot]);
        if (!Double.isNaN(day)) output.putDouble("Day", day);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }
}
