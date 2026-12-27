package dev.aeolian.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.aeolian.earlygame.FallingTree;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Draws the blocks of a falling tree, turned around the cut. */
final class FallingTreeRenderer extends EntityRenderer<FallingTree, FallingTreeRenderer.State> {
    static final class State extends EntityRenderState {
        final List<MovingBlockRenderState> blocks = new ArrayList<>();
        BlockPos cut = BlockPos.ZERO;
        float heading;
        float angle;
    }

    FallingTreeRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    protected boolean affectedByCulling(FallingTree tree) {
        return false;
    }

    @Override
    public void extractRenderState(FallingTree tree, State state, float partialTick) {
        super.extractRenderState(tree, state, partialTick);
        state.blocks.clear();
        state.cut = tree.blockPosition();
        state.heading = (float) tree.heading();
        state.angle = (float) tree.angle(partialTick);
        if (!(tree.level() instanceof ClientLevel level)) return;
        Set<BlockPos> all = new HashSet<>();
        for (FallingTree.Part part : tree.takenParts()) all.add(part.offset());
        for (FallingTree.Part part : tree.takenParts()) {
            if (isHidden(all, part.offset())) continue;
            // Light and colour come from where the block used to be.
            BlockPos pos = state.cut.offset(part.offset());
            MovingBlockRenderState block = new MovingBlockRenderState();
            block.randomSeedPos = pos;
            block.blockPos = pos;
            block.blockState = part.state();
            block.biome = level.getBiome(pos);
            block.cardinalLighting = level.cardinalLighting();
            block.lightEngine = level.getLightEngine();
            state.blocks.add(block);
        }
    }

    private static boolean isHidden(Set<BlockPos> all, BlockPos offset) {
        for (Direction side : Direction.values()) if (!all.contains(offset.relative(side))) return false;
        return true;
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        pose.pushPose();
        // Tip around the axis that lies across the way it falls.
        pose.mulPose(Axis.YP.rotation(-state.heading));
        pose.mulPose(Axis.ZP.rotation(-state.angle));
        pose.mulPose(Axis.YP.rotation(state.heading));
        for (MovingBlockRenderState block : state.blocks) {
            BlockPos offset = block.blockPos.subtract(state.cut);
            pose.pushPose();
            pose.translate(offset.getX() - 0.5, offset.getY(), offset.getZ() - 0.5);
            collector.submitMovingBlock(pose, block);
            pose.popPose();
        }
        pose.popPose();
        super.submit(state, pose, collector, camera);
    }
}
