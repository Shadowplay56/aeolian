package dev.aeolian.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.aeolian.caves.CageBlock;
import dev.aeolian.caves.CageBlockEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** The bird in the cage, on its side when it has passed out. */
final class CageRenderer implements BlockEntityRenderer<CageBlockEntity, CageRenderer.State> {
    private static final float SCALE = 0.75F;

    static final class State extends BlockEntityRenderState {
        @Nullable EntityRenderState bird;
        float width;
        boolean fainted;
    }

    private final EntityRenderDispatcher dispatcher;

    CageRenderer(BlockEntityRendererProvider.Context context) {
        dispatcher = context.entityRenderer();
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(CageBlockEntity cage, State state, float partialTick, Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay cracks) {
        BlockEntityRenderer.super.extractRenderState(cage, state, partialTick, camera, cracks);
        Entity bird = cage.shown();
        state.bird = null;
        if (bird == null) return;
        state.bird = dispatcher.extractEntity(bird, 0);
        state.bird.lightCoords = state.lightCoords;
        state.bird.shadowPieces.clear();
        state.bird.nameTag = null;
        state.width = bird.getBbWidth();
        state.fainted = cage.getBlockState().getValue(CageBlock.FAINTED);
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.bird == null) return;
        pose.pushPose();
        pose.translate(0.5, 1 / 16.0, 0.5);
        pose.scale(SCALE, SCALE, SCALE);
        if (state.fainted) {
            pose.translate(0.3, state.width / 2, 0);
            pose.mulPose(Axis.ZP.rotationDegrees(90));
        }
        dispatcher.submit(state.bird, camera, 0, 0, 0, pose, collector);
        pose.popPose();
    }
}
