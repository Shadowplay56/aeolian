package dev.aeolian.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.Climate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game's own snow and ice only know the biome, not the season, so Aeolian's take their place. Rain and snow still fill cauldrons. */
@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
    @WrapOperation(method = "tickPrecipitation", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome;shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"),
            @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome;shouldSnow(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z")
    })
    private boolean aeolian$leaveSnowToAeolian(Biome biome, LevelReader reader, BlockPos pos, Operation<Boolean> usual) {
        return !(AeolianConfig.enabled(Part.SNOW) && AeolianConfig.simulates((ServerLevel) (Object) this)) && usual.call(biome, reader, pos);
    }

    @WrapOperation(method = "tickPrecipitation", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation aeolian$followSeason(Biome biome, BlockPos pos, int seaLevel, Operation<Biome.Precipitation> usual) {
        return Climate.precipitation((ServerLevel) (Object) this, pos, usual.call(biome, pos, seaLevel));
    }
}
