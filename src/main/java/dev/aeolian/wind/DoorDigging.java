package dev.aeolian.wind;

import dev.aeolian.core.DriftedSand;
import dev.aeolian.drift.DriftField;
import dev.aeolian.drift.DriftSolver;
import java.util.random.RandomGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** Villagers shovel blown sand away from doors near them, one block at a time. Neighbouring sand slides in, so a deep dune takes long. */
final class DoorDigging {
    private static final int REACH = 6;
    private static final int THROW = 6;
    private static final int THROW_TRIES = 16;

    private DoorDigging() {}

    static void dig(ServerLevel level, SandField field, DriftSolver solver, Villager villager, RandomGenerator random) {
        if (villager.isRemoved() || villager.isSleeping() || villager.isBaby()) return;
        BlockPos home = villager.blockPosition();
        // Asking for a block where the land isn't there yet would stop the server until it is.
        for (int x = -REACH - 1; x <= REACH + 1; x += 2 * REACH + 2) {
            for (int z = -REACH - 1; z <= REACH + 1; z += 2 * REACH + 2) {
                if (field.chunk(SectionPos.blockToSectionCoord(home.getX() + x), SectionPos.blockToSectionCoord(home.getZ() + z)) == null) return;
            }
        }
        for (BlockPos pos : BlockPos.betweenClosed(home.offset(-REACH, -2, -REACH), home.offset(REACH, 2, REACH))) {
            BlockState door = level.getBlockState(pos);
            if (!door.is(BlockTags.WOODEN_DOORS) || door.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER) continue;
            for (Direction side : new Direction[] {door.getValue(DoorBlock.FACING), door.getValue(DoorBlock.FACING).getOpposite()}) {
                BlockPos step = pos.relative(side);
                BlockState sand = level.getBlockState(step);
                if (!DriftedSand.isSand(sand)) sand = level.getBlockState(step.above());
                if (!DriftedSand.isSand(sand) || !field.isLoose(step.getX(), step.getZ())) continue;
                if (throwAway(field, solver, step, random)) {
                    level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, step, Block.getId(sand));
                    villager.swing(InteractionHand.MAIN_HAND);
                }
                return;
            }
        }
    }

    /** Throws the top block of sand on the lowest of a few spots nearby. */
    private static boolean throwAway(SandField field, DriftSolver solver, BlockPos from, RandomGenerator random) {
        int bestX = 0;
        int bestZ = 0;
        int lowest = field.surface(from.getX(), from.getZ());
        for (int i = 0; i < THROW_TRIES; i++) {
            double angle = random.nextDouble() * 2 * Math.PI;
            int x = from.getX() + (int) Math.round(THROW * Math.cos(angle));
            int z = from.getZ() + (int) Math.round(THROW * Math.sin(angle));
            DriftField.Ground ground = field.ground(x, z);
            if (ground == DriftField.Ground.UNLOADED || ground == DriftField.Ground.CLOSED || field.surface(x, z) >= lowest) continue;
            lowest = field.surface(x, z);
            bestX = x;
            bestZ = z;
        }
        return lowest < field.surface(from.getX(), from.getZ()) && solver.shovel(from.getX(), from.getZ(), bestX, bestZ);
    }
}
