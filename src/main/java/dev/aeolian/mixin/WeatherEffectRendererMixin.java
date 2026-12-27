package dev.aeolian.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.aeolian.core.Climate;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Draws snow where it snows and rain where it rains. */
@Mixin(WeatherEffectRenderer.class)
abstract class WeatherEffectRendererMixin {
    @ModifyReturnValue(method = "getPrecipitationAt", at = @At("RETURN"))
    private Biome.Precipitation aeolian$followSeason(Biome.Precipitation usual, Level level, BlockPos pos) {
        return Climate.precipitation(level, pos, usual);
    }
}
