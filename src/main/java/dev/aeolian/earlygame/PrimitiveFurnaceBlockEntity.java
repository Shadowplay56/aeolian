package dev.aeolian.earlygame;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.earlygame.PrimitiveFurnaceBlock.Content;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

final class PrimitiveFurnaceBlockEntity extends BlockEntity {
    private static final int MOST_COPPER = 9;

    Hearth hearth = new Hearth();
    private int solid;
    private int molten;
    private int progress;

    PrimitiveFurnaceBlockEntity(BlockPos pos, BlockState state) {
        super(EarlyGame.PRIMITIVE_FURNACE_ENTITY.get(), pos, state);
    }

    static void burn(Level level, BlockPos pos, BlockState state, PrimitiveFurnaceBlockEntity furnace) {
        if (furnace.solid > 0 && ++furnace.progress >= AeolianConfig.preset().meltSeconds.get() * 20) {
            furnace.progress = 0;
            furnace.solid--;
            furnace.molten++;
        }
        if (!furnace.hearth.burn()) {
            furnace.progress = 0;
            level.setBlock(pos, state.setValue(PrimitiveFurnaceBlock.LIT, false), Block.UPDATE_ALL);
            level.playSound(null, pos, SoundEvents.GENERIC_EXTINGUISH_FIRE, SoundSource.BLOCKS, 0.6F, 1);
        }
        furnace.update();
    }

    boolean addCopper() {
        if (solid + molten >= MOST_COPPER) return false;
        solid++;
        update();
        return true;
    }

    /** Takes this much molten copper out, or nothing if there isn't enough or the fire is out. */
    boolean pour(int amount) {
        if (molten < amount || !getBlockState().getValue(PrimitiveFurnaceBlock.LIT)) return false;
        molten -= amount;
        update();
        return true;
    }

    /** Empties the furnace. What had melted comes out as ingots. */
    List<ItemStack> takeOut() {
        List<ItemStack> items = new ArrayList<>();
        if (solid > 0) items.add(new ItemStack(Items.RAW_COPPER, solid));
        if (molten > 0) items.add(new ItemStack(Items.COPPER_INGOT, molten));
        solid = 0;
        molten = 0;
        progress = 0;
        update();
        return items;
    }

    Component describe() {
        return Component.translatable("aeolian.furnace.status", solid, molten, hearth.burnsFor());
    }

    private void update() {
        setChanged();
        Content content = molten > 0 ? Content.MOLTEN : solid > 0 ? Content.SOLID : Content.EMPTY;
        BlockState state = level.getBlockState(worldPosition);
        if (state.hasProperty(PrimitiveFurnaceBlock.CONTENT) && state.getValue(PrimitiveFurnaceBlock.CONTENT) != content) {
            level.setBlock(worldPosition, state.setValue(PrimitiveFurnaceBlock.CONTENT, content), Block.UPDATE_ALL);
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null) takeOut().forEach(stack -> Block.popResource(level, pos, stack));
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        hearth = input.read("Hearth", Hearth.CODEC.codec()).orElseGet(Hearth::new);
        solid = input.getIntOr("Solid", 0);
        molten = input.getIntOr("Molten", 0);
        progress = input.getIntOr("Progress", 0);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.store("Hearth", Hearth.CODEC.codec(), hearth);
        output.putInt("Solid", solid);
        output.putInt("Molten", molten);
        output.putInt("Progress", progress);
    }
}
