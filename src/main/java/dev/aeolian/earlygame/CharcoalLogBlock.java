package dev.aeolian.earlygame;

import dev.aeolian.core.AeolianConfig;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;

/** What is left of a covered log. */
final class CharcoalLogBlock extends RotatedPillarBlock {
    CharcoalLogBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return List.of(new ItemStack(Items.CHARCOAL, AeolianConfig.preset().charcoalPerLog.get()));
    }
}
