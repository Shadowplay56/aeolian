package dev.aeolian.client;

import dev.aeolian.Aeolian;
import dev.aeolian.caves.Caves;
import dev.aeolian.caves.Stability;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Whoever holds a support beam sees which rock overhead is held, in green, and which is loose, in red. */
@EventBusSubscriber(modid = Aeolian.MOD_ID, value = Dist.CLIENT)
final class SupportView {
    private static final int REACH = 8;
    private static final int HEIGHT = 12;
    private static final int TICKS = 10;
    private static final GizmoStyle HELD = GizmoStyle.strokeAndFill(0x8040D040, 1.5F, 0x3040D040);
    private static final GizmoStyle LOOSE = GizmoStyle.strokeAndFill(0xC0F03020, 1.5F, 0x60F03020);

    private record Spot(BlockPos pos, boolean held) {}

    private static List<Spot> spots = List.of();

    private SupportView() {}

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (player == null || !player.isHolding(Caves.SUPPORT_BEAM_ITEM.get()) || !Caves.isOn(player.level())) {
            spots = List.of();
            return;
        }
        if (spots.isEmpty() || player.tickCount % TICKS == 0) spots = look(player);
        for (Spot spot : spots) {
            Vec3 corner = Vec3.atLowerCornerWithOffset(spot.pos, 0.04, -0.01, 0.04);
            Gizmos.rect(corner, corner.add(0.92, 0, 0.92), Direction.DOWN, spot.held ? HELD : LOOSE);
        }
    }

    private static List<Spot> look(Player player) {
        BlockPos eye = BlockPos.containing(player.getEyePosition());
        BoundingBox box = new BoundingBox(eye).inflatedBy(REACH);
        Stability stability = new Stability(player.level(), box);
        List<Spot> found = new ArrayList<>();
        for (int x = -REACH; x <= REACH; x++) {
            for (int z = -REACH; z <= REACH; z++) {
                BlockPos ceiling = stability.overhead(eye.offset(x, 0, z), HEIGHT);
                if (ceiling != null && stability.isCeiling(ceiling)) found.add(new Spot(ceiling, stability.holds(ceiling)));
            }
        }
        return found;
    }
}
