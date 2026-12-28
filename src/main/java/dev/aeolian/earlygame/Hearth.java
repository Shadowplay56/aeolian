package dev.aeolian.earlygame;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.water.WetWood;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jspecify.annotations.Nullable;

/** How long a primitive fire still burns, and how long it has been burning. Both in ticks. */
public final class Hearth {
    static final MapCodec<Hearth> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT.fieldOf("fuel").forGetter(hearth -> hearth.fuel),
            Codec.INT.fieldOf("heat").forGetter(hearth -> hearth.heat)
    ).apply(i, Hearth::new));

    int fuel;
    int heat;

    Hearth() {
        this(0, 0);
    }

    private Hearth(int fuel, int heat) {
        this.fuel = fuel;
        this.heat = heat;
    }

    /** The fuel of a primitive campfire or furnace, or null for anything else. */
    static @Nullable Hearth of(Level level, BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof PrimitiveFurnaceBlockEntity furnace) return furnace.hearth;
        return entity != null && entity.getBlockState().is(EarlyGame.PRIMITIVE_CAMPFIRE) ? entity.getData(EarlyGame.HEARTH) : null;
    }

    /** Burns for one tick. Returns false when the fuel is used up. */
    boolean burn() {
        heat++;
        return --fuel > 0;
    }

    /** What it burns in place of a bucket or bowl would be lost, so only plain fuel counts. */
    static int burnTicks(ServerLevel level, ItemStack stack) {
        return stack.getCraftingRemainder() != null ? 0 : (int) (stack.getBurnTime(null, level.fuelValues()) * AeolianConfig.preset().fuelFactor.get());
    }

    /** Puts one of these on the fire. Returns false if it is not fuel. */
    boolean addFuel(ServerLevel level, BlockPos pos, Player player, ItemStack stack) {
        if (WetWood.isWet(stack)) {
            player.sendOverlayMessage(Component.translatable("aeolian.fire.wet_wood"));
            return true;
        }
        int ticks = burnTicks(level, stack);
        if (ticks <= 0) return false;
        if (fuel >= AeolianConfig.preset().maxFuelSeconds.get() * 20) {
            player.sendOverlayMessage(Component.translatable("aeolian.fire.full"));
            return true;
        }
        fuel += ticks;
        stack.consume(1, player);
        level.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 0.7F, 0.8F);
        player.sendOverlayMessage(burnsFor());
        return true;
    }

    /** "Fuel for 3:20 minutes" */
    Component burnsFor() {
        int seconds = fuel / 20;
        return Component.translatable("aeolian.fire.fuel", String.format("%d:%02d", seconds / 60, seconds % 60));
    }
}
