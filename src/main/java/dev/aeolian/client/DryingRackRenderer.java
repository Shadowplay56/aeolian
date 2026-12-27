package dev.aeolian.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.aeolian.food.DryingRackBlock;
import dev.aeolian.food.DryingRackBlockEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** The four pieces of food on a drying rack, two on each bar. */
final class DryingRackRenderer implements BlockEntityRenderer<DryingRackBlockEntity, DryingRackRenderer.State> {
    private static final float SIZE = 0.42F;

    static final class State extends BlockEntityRenderState {
        final ItemStackRenderState[] items = new ItemStackRenderState[DryingRackBlockEntity.SLOTS];
        float turn;

        State() {
            for (int slot = 0; slot < items.length; slot++) items[slot] = new ItemStackRenderState();
        }
    }

    private final ItemModelResolver models;

    DryingRackRenderer(BlockEntityRendererProvider.Context context) {
        models = context.itemModelResolver();
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(DryingRackBlockEntity rack, State state, float partialTicks, Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay breaking) {
        BlockEntityRenderer.super.extractRenderState(rack, state, partialTicks, camera, breaking);
        state.turn = -rack.getBlockState().getValue(DryingRackBlock.FACING).toYRot();
        for (int slot = 0; slot < state.items.length; slot++) models.updateForTopItem(state.items[slot], rack.item(slot), ItemDisplayContext.FIXED, rack.getLevel(), null, slot);
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        for (int slot = 0; slot < state.items.length; slot++) {
            if (state.items[slot].isEmpty()) continue;
            pose.pushPose();
            pose.translate(0.5F, 0, 0.5F);
            pose.mulPose(Axis.YP.rotationDegrees(state.turn));
            pose.translate(slot % 2 == 0 ? -0.2F : 0.2F, slot < 2 ? 0.7F : 0.22F, 0);
            pose.scale(SIZE, SIZE, SIZE);
            state.items[slot].submit(pose, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
            pose.popPose();
        }
    }
}
