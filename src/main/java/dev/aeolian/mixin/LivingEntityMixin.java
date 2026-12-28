package dev.aeolian.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.aeolian.caves.Air;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Whoever has passed out does nothing, but still falls and can be pushed and pulled. */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
    @ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isImmobile()Z"))
    private boolean aeolian$lieStill(boolean usual) {
        return usual || Air.isOut((Entity) (Object) this);
    }
}
