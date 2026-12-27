package dev.aeolian.food;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.Climate;
import dev.aeolian.core.WorkScheduler;
import java.util.Iterator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/** Looks through the containers of one chunk. Food in the cool ages slowly. */
public final class FoodStorage implements WorkScheduler.Work {
    private static final int PER_STEP = 8;

    private final ServerLevel level;
    private final Iterator<BlockEntity> rest;
    private final double from;
    private final double to;

    /** @param from the day up to which the chunk is already up to date */
    public FoodStorage(ServerLevel level, LevelChunk chunk, double from, double to) {
        this.level = level;
        this.from = from;
        this.to = to;
        rest = List.copyOf(chunk.getBlockEntities().values()).iterator();
    }

    @Override
    public boolean step() {
        for (int i = 0; i < PER_STEP && rest.hasNext(); i++) {
            BlockEntity entity = rest.next();
            if (!(entity instanceof Container container) || entity.isRemoved()) continue;
            // Looking into a chest nobody has opened yet would fill it with loot. In a furnace, the next piece wouldn't stack on one with a date.
            if (entity instanceof RandomizableContainer chest && chest.getLootTable() != null || entity instanceof AbstractFurnaceBlockEntity) continue;
            if (Food.ageAll(container, to, keptDays(entity.getBlockPos()))) entity.setChanged();
        }
        return !rest.hasNext();
    }

    /** Whole days that don't count for food in this place. They add up to the right number over many short visits. */
    int keptDays(BlockPos pos) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        double keep = 1 - preset.coolFactor.get();
        boolean cellar = isCellar(level, pos);
        double place = Climate.place(level, level.getBiome(pos).value(), pos.getY());
        int steps = Math.max(1, (int) Math.ceil(to - from));
        int kept = 0;
        for (int i = 0; i < steps; i++) {
            double start = from + (to - from) * i / steps;
            double end = from + (to - from) * (i + 1) / steps;
            if (cellar || place + Climate.season(start) < preset.coolBelow.get()) kept += (int) (Math.floor(end * keep) - Math.floor(start * keep));
        }
        return kept;
    }

    /** Packed in snow or ice, below a roof. */
    static boolean isCellar(ServerLevel level, BlockPos pos) {
        int cold = 0;
        for (Direction side : Direction.values()) {
            BlockState state = level.getBlockState(pos.relative(side));
            if (state.is(BlockTags.SNOW) || state.is(BlockTags.ICE)) cold++;
        }
        return cold >= AeolianConfig.preset().cellarSides.get() && !level.canSeeSky(pos.above());
    }
}
