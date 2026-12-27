package dev.aeolian.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.aeolian.body.Warmth;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A full stomach heals as fast as cold and thirst hurt, so nothing would happen for as long as the food lasts. */
@Mixin(FoodData.class)
abstract class FoodDataMixin {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Ljava/lang/Boolean;booleanValue()Z"))
    private boolean aeolian$healOnlyWhenWell(boolean usual, ServerPlayer player) {
        return usual && Warmth.canHeal(player);
    }
}
