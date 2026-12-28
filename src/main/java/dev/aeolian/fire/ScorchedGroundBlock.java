package dev.aeolian.fire;

import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import org.jspecify.annotations.Nullable;

/** Dirt with a layer of ash. A hoe and a shovel treat it like dirt. */
public final class ScorchedGroundBlock extends Block {
    ScorchedGroundBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @Nullable BlockState getToolModifiedState(BlockState state, UseOnContext context, ItemAbility ability, boolean simulate) {
        return ability == ItemAbilities.HOE_TILL || ability == ItemAbilities.SHOVEL_FLATTEN
                ? Blocks.DIRT.defaultBlockState().getToolModifiedState(context, ability, simulate) : super.getToolModifiedState(state, context, ability, simulate);
    }
}
