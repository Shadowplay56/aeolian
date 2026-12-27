package dev.aeolian.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.aeolian.core.Climate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Whether it rains or snows somewhere follows the season. */
@Mixin(Level.class)
abstract class LevelMixin {
    @ModifyReturnValue(method = "precipitationAt", at = @At("RETURN"))
    private Biome.Precipitation aeolian$followSeason(Biome.Precipitation usual, BlockPos pos) {
        return Climate.precipitation((Level) (Object) this, pos, usual);
    }
}
