package dev.aeolian.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aeolian.fire.Wildfire;
import dev.aeolian.water.Rain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fire runs over dry grass and doesn't take hold of anything that is wet. */
@Mixin(FireBlock.class)
abstract class FireBlockMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void aeolian$burnGrass(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo info) {
        if (Wildfire.burn(level, pos, random)) return;
        level.removeBlock(pos, false);
        info.cancel();
    }

    @ModifyExpressionValue(method = "checkBurnOut", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getFlammability(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)I"))
    private int aeolian$keepWet(int usual, @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos pos) {
        return usual > 0 && aeolian$isWet(level, pos) ? 0 : usual;
    }

    @ModifyExpressionValue(method = "getIgniteOdds(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getFireSpreadSpeed(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)I"))
    private int aeolian$dontIgniteWet(int usual, @Local(argsOnly = true) LevelReader level, @Local(argsOnly = true) BlockPos pos, @Local Direction side) {
        return usual > 0 && aeolian$isWet(level, pos.relative(side)) ? 0 : usual;
    }

    @ModifyReturnValue(method = "canCatchFire", at = @At("RETURN"))
    private boolean aeolian$wetDoesntCatch(boolean usual, BlockGetter level, BlockPos pos, Direction side) {
        return usual && !aeolian$isWet(level, pos);
    }

    private static boolean aeolian$isWet(BlockGetter level, BlockPos pos) {
        return level instanceof ServerLevel server && Rain.isWet(server, pos);
    }
}
