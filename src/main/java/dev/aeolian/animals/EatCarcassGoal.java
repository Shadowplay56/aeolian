package dev.aeolian.animals;

import dev.aeolian.core.AeolianConfig;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.wolf.Wolf;
import org.jspecify.annotations.Nullable;

/** A wild wolf smells a carcass on the ground from afar and eats it, bite by bite. */
final class EatCarcassGoal extends Goal {
    private static final double BITE_DISTANCE = 2;

    private final Wolf wolf;
    private @Nullable Carcass carcass;
    private int sniff;
    private int ticks;

    EatCarcassGoal(Wolf wolf) {
        this.wolf = wolf;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean isHungry() {
        return Animals.enabled() && !wolf.isTame() && wolf.getTarget() == null;
    }

    @Override
    public boolean canUse() {
        if (sniff-- > 0 || !isHungry()) return false;
        sniff = reducedTickDelay(40 + wolf.getRandom().nextInt(20));
        int reach = AeolianConfig.preset().wolfReach.get();
        carcass = wolf.level().getEntitiesOfClass(Carcass.class, wolf.getBoundingBox().inflate(reach), found -> found.isWithinReachOfWolves() && found.closerThan(wolf, reach))
                .stream().min(Comparator.comparingDouble(wolf::distanceToSqr)).orElse(null);
        return carcass != null;
    }

    @Override
    public boolean canContinueToUse() {
        return carcass != null && carcass.isWithinReachOfWolves() && isHungry() && carcass.closerThan(wolf, 1.5 * AeolianConfig.preset().wolfReach.get());
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (carcass == null) return;
        wolf.getLookControl().setLookAt(carcass);
        boolean near = wolf.distanceToSqr(carcass) < BITE_DISTANCE * BITE_DISTANCE;
        if (near) wolf.getNavigation().stop();
        if (ticks++ % 20 != 0) return;
        if (near) carcass.chew(getServerLevel(wolf));
        else wolf.getNavigation().moveTo(carcass, 1.1);
    }

    @Override
    public void stop() {
        wolf.getNavigation().stop();
        carcass = null;
    }
}
