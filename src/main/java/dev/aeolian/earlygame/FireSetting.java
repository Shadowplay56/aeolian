package dev.aeolian.earlygame;

import dev.aeolian.Aeolian;
import dev.aeolian.caves.Collapse;
import dev.aeolian.core.AeolianConfig;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jspecify.annotations.Nullable;

/** Step 7: a campfire heats the rock that touches it. Water on the hot rock or on the fire cracks all of it. */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
final class FireSetting {
    private FireSetting() {}

    static boolean isHot(Hearth hearth) {
        return hearth.heat >= AeolianConfig.preset().heatSeconds.get() * 20;
    }

    private static List<BlockPos> rocks(ServerLevel level, BlockPos fire) {
        List<BlockPos> rocks = new ArrayList<>();
        for (Direction side : Direction.values()) {
            if (level.getBlockState(fire.relative(side)).is(EarlyGame.CRACKS_WHEN_HOT)) rocks.add(fire.relative(side));
        }
        return rocks;
    }

    /** Small flames on the faces of hot rock, so the player sees when to pour. */
    static void glow(ServerLevel level, BlockPos fire) {
        for (BlockPos rock : rocks(level, fire)) {
            double x = (fire.getX() + rock.getX()) / 2.0 + 0.5;
            double y = (fire.getY() + rock.getY()) / 2.0 + 0.5;
            double z = (fire.getZ() + rock.getZ()) / 2.0 + 0.5;
            level.sendParticles(ParticleTypes.SMALL_FLAME, x, y, z, 2, rock.getX() == fire.getX() ? 0.25 : 0, rock.getY() == fire.getY() ? 0.25 : 0, rock.getZ() == fire.getZ() ? 0.25 : 0, 0);
        }
    }

    /** Puts the fire out. If it has burned long enough, the rock around it cracks. */
    static void pour(ServerLevel level, BlockPos fire, @Nullable Player player) {
        BlockEntity entity = level.getBlockEntity(fire);
        boolean hot = entity != null && isHot(entity.getData(EarlyGame.HEARTH));
        PrimitiveCampfireBlock.douse(level, fire, level.getBlockState(fire));
        level.sendParticles(ParticleTypes.CLOUD, fire.getX() + 0.5, fire.getY() + 0.5, fire.getZ() + 0.5, 20, 0.4, 0.3, 0.4, 0.02);
        if (!hot) return;
        AeolianConfig.Preset preset = AeolianConfig.preset();
        Map<BlockPos, BlockState> cracked = new HashMap<>();
        for (BlockPos rock : rocks(level, fire)) {
            cracked.put(rock, level.getBlockState(rock));
            boolean ore = level.getBlockState(rock).is(BlockTags.COPPER_ORES);
            level.destroyBlock(rock, false, player);
            Block.popResource(level, rock, ore ? new ItemStack(Items.RAW_COPPER, preset.copperPerOre.get()) : EarlyGame.RUBBLE.toStack(preset.rubblePerRock.get()));
        }
        Collapse.disturb(level, cracked, player instanceof ServerPlayer server ? server : null);
        level.playSound(null, fire, SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 1, 0.6F);
        if (player instanceof ServerPlayer server) EarlyGame.award(server, "fire_setting");
    }

    @SubscribeEvent
    static void onUseBlock(PlayerInteractEvent.RightClickBlock event) {
        ItemStack bucket = event.getItemStack();
        if (!EarlyGame.enabled() || !bucket.is(EarlyGame.WATER_BUCKETS) || !event.getLevel().getBlockState(event.getPos()).is(EarlyGame.CRACKS_WHEN_HOT)) return;
        for (Direction side : Direction.values()) {
            BlockPos fire = event.getPos().relative(side);
            BlockState state = event.getLevel().getBlockState(fire);
            if (!(state.getBlock() instanceof PrimitiveCampfireBlock) || !state.getValue(PrimitiveCampfireBlock.LIT)) continue;
            // The client can't know whether the rock is hot yet, so any rock beside a burning campfire takes the water.
            if (event.getLevel() instanceof ServerLevel level) {
                pour(level, fire, event.getEntity());
                event.getEntity().setItemInHand(event.getHand(), ItemUtils.createFilledResult(bucket, event.getEntity(), bucket.getCraftingRemainder().create()));
            }
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
            return;
        }
    }
}
