package dev.aeolian.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.aeolian.animals.Carcass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Draws the animal that died: on its side, head down on a hook, or across somebody's back. */
final class CarcassRenderer extends EntityRenderer<Carcass, CarcassRenderer.State> {
    /** Every cut makes it this much thinner. */
    private static final float THINNER = 0.09F;
    private static final float CARRIED_SCALE = 0.6F;

    static final class State extends EntityRenderState {
        @Nullable EntityRenderState body;
        float width;
        float height;
        float yaw;
        /** From 0, standing, to 1, on its side. */
        float fallen;
        float thickness;
        boolean hanging;
        boolean carried;
        Vec3 offset = Vec3.ZERO;
    }

    private final EntityRenderDispatcher dispatcher;

    CarcassRenderer(EntityRendererProvider.Context context) {
        super(context);
        dispatcher = context.getEntityRenderDispatcher();
        shadowRadius = 0.6F;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(Carcass carcass, State state, float partialTick) {
        super.extractRenderState(carcass, state, partialTick);
        Entity carrier = carcass.carrier();
        LivingEntity body = carcass.body();
        state.body = null;
        state.carried = carrier != null;
        state.offset = Vec3.ZERO;
        // It would fill the view of the one who carries it.
        if (body == null || carrier != null && carrier == Minecraft.getInstance().getCameraEntity() && Minecraft.getInstance().options.getCameraType().isFirstPerson()) return;
        state.body = dispatcher.extractEntity(body, 0);
        state.body.lightCoords = state.lightCoords;
        state.body.shadowPieces.clear();
        state.body.ageInTicks = 0;
        state.body.nameTag = null;
        if (state.body instanceof LivingEntityRenderState living) {
            living.bodyRot = living.yRot = living.xRot = 0;
            living.hasRedOverlay = carcass.cuts() > 0 && ClientConfig.gore();
        }
        state.width = body.getBbWidth();
        state.height = body.getBbHeight();
        state.hanging = carcass.isHanging();
        state.thickness = 1 - THINNER * carcass.cuts();
        state.yaw = carcass.getYRot(partialTick);
        float falling = Mth.clamp((carcass.tickCount + partialTick) / Carcass.FALL_TICKS, 0, 1);
        state.fallen = falling * falling;
        if (carrier instanceof LivingEntity living) {
            state.yaw = Mth.rotLerp(partialTick, living.yBodyRotO, living.yBodyRot);
            state.offset = living.getPosition(partialTick).subtract(state.x, state.y, state.z);
        }
    }

    @Override
    public Vec3 getRenderOffset(State state) {
        return state.offset;
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.body != null) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(-state.yaw));
            if (state.carried) {
                // Across the shoulders, belly down.
                pose.translate(0, 1.35, -0.45);
                pose.mulPose(Axis.YP.rotationDegrees(90));
                pose.scale(CARRIED_SCALE, CARRIED_SCALE, CARRIED_SCALE);
                pose.translate(0, -0.35F * state.height, 0);
            } else if (state.hanging) {
                pose.translate(0, 0.8, 0);
                pose.mulPose(Axis.XP.rotationDegrees(90));
                pose.translate(0, -0.6F * state.height, 0);
            } else {
                pose.translate(state.fallen * state.height / 2, state.fallen * state.width * state.thickness / 2, 0);
                pose.mulPose(Axis.ZP.rotationDegrees(90 * state.fallen));
            }
            pose.scale(state.thickness, state.thickness, 1);
            dispatcher.submit(state.body, camera, 0, 0, 0, pose, collector);
            pose.popPose();
        }
        super.submit(state, pose, collector, camera);
    }
}
