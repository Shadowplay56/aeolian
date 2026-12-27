package dev.aeolian.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.SpreadingSnowyBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** In the game, grass below more than one layer of snow turns to dirt. After one winter no meadow would be left. */
@Mixin(SpreadingSnowyBlock.class)
abstract class SpreadingSnowyBlockMixin {
    @ModifyReturnValue(method = "canStayAlive", at = @At("RETURN"))
    private static boolean aeolian$surviveWinter(boolean usual, BlockState state, LevelReader level, BlockPos pos) {
        return usual || AeolianConfig.enabled(Part.SNOW) && level.getBlockState(pos.above()).is(BlockTags.SNOW);
    }
}
