package dev.aeolian.fire;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.Climate;
import dev.aeolian.core.Wind;
import dev.aeolian.core.WorldState;
import dev.aeolian.water.Puddles;
import dev.aeolian.water.Rain;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GrassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jspecify.annotations.Nullable;

/**
 * The game's own fire, but on dry grass it runs with the wind and leaves burnt ground behind. It only takes grass blocks, so everything else stops it:
 * water, sand, paths, fields and burnt ground. What stands in the grass burns by the game's own rules.
 */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class Wildfire {
    /** Flames this close to each other belong to one fire, */
    private static final int REACH = 160;
    /** unless there was nothing to see of it for a minute. */
    private static final int FORGOTTEN = 1200;
    private static final int TICKS_PER_MINUTE = 1200;
    private static final int TICKS_PER_DAY = 24000;
    private static final int LIGHTNING_TICKS = 20;
    private static final int NEAREST_STRIKE = 24;
    private static final int FARTHEST_STRIKE = 80;
    private static final int STRIKE_TRIES = 8;
    /** Eighths of a block of water in which grass doesn't burn. */
    private static final double WET = 1;

    // shortcut: forgotten when the server stops, so a fire may burn its full size once more after a restart; save it if that ever matters
    private static final Map<ServerLevel, List<Blaze>> BLAZES = new WeakHashMap<>();

    private static final class Blaze {
        final BlockPos start;
        final long since;
        long lastSeen;
        int burnt;

        Blaze(BlockPos start, long now) {
            this.start = start;
            since = now;
            lastSeen = now;
        }

        boolean isOver(long now) {
            AeolianConfig.Preset preset = AeolianConfig.preset();
            return burnt >= preset.wildfireBlocks.get() || now - since > preset.wildfireMinutes.get() * TICKS_PER_MINUTE;
        }
    }

    private Wildfire() {}

    /** One look at a flame. Returns false if it goes out. */
    public static boolean burn(ServerLevel level, BlockPos pos, RandomSource random) {
        if (!AeolianConfig.enabled(Part.FIRE) || !AeolianConfig.simulates(level) || !level.canSpreadFireAround(pos)) return true;
        BlockPos ground = pos.below();
        long now = level.getGameTime();
        Blaze blaze = blaze(level, pos, now);
        if (blaze != null && blaze.isOver(now)) return level.getBlockState(ground).isFireSource(level, ground, Direction.UP);
        if (!burns(level, ground)) return true;
        if (blaze == null) BLAZES.computeIfAbsent(level, l -> new ArrayList<>()).add(blaze = new Blaze(pos.immutable(), now));
        blaze.lastSeen = now;
        spread(level, ground, random);
        if (random.nextDouble() >= AeolianConfig.preset().wildfireBurnOut.get()) return true;
        BurntLand.scorch(level, ground);
        blaze.burnt++;
        return false;
    }

    private static @Nullable Blaze blaze(ServerLevel level, BlockPos pos, long now) {
        List<Blaze> all = BLAZES.get(level);
        if (all == null) return null;
        all.removeIf(blaze -> now - blaze.lastSeen > FORGOTTEN);
        for (Blaze blaze : all) if (blaze.start.closerThan(pos, REACH)) return blaze;
        return null;
    }

    /** For tests: the next flame is a new fire. */
    static void forget(ServerLevel level) {
        BLAZES.remove(level);
    }

    /** Whether this is grass that is dry enough to burn. While it rains, none is, not even below trees. */
    static boolean burns(ServerLevel level, BlockPos ground) {
        BlockState state = level.getBlockState(ground);
        return state.is(Blocks.GRASS_BLOCK) && !state.getValue(GrassBlock.SNOWY) && Climate.dryness(level, ground) >= AeolianConfig.preset().wildfireDryness.get()
                && !Rain.isWet(level, ground) && !(level.isRaining() && level.getBiome(ground).value().hasPrecipitation()) && Puddles.water(level, ground) < WET;
    }

    private static void spread(ServerLevel level, BlockPos ground, RandomSource random) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        Wind wind = WorldState.get(level.getServer()).wind(level);
        double chance = preset.wildfireSpread.get() * Climate.dryness(level, ground);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (x == 0 && z == 0) continue;
                double along = (x * wind.dx() + z * wind.dz()) / Math.hypot(x, z);
                // Slower against the wind and to the sides, by as much as it is faster with the wind.
                if (random.nextDouble() >= chance * Math.exp(preset.wildfireWind.get() * wind.strength() * (along - 1 / 3.0))) continue;
                for (int y = 1; y >= -1; y--) if (ignite(level, ground.offset(x, y, z))) break;
            }
        }
    }

    /** Sets fire to this grass, if it burns and there is room for a flame. */
    static boolean ignite(ServerLevel level, BlockPos ground) {
        BlockPos pos = ground.above();
        BlockState above = level.getBlockState(pos);
        boolean room = above.isAir() || !above.is(Blocks.FIRE) && above.getFluidState().isEmpty() && above.getCollisionShape(level, pos).isEmpty()
                && (above.canBeReplaced() || above.isFlammable(level, pos, Direction.UP));
        return room && burns(level, ground) && level.setBlock(pos, BaseFireBlock.getState(level, pos), Block.UPDATE_ALL);
    }

    /** In dry weather there is lightning without rain. The game's own always comes with rain, which puts out every fire. */
    @SubscribeEvent
    static void onTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % LIGHTNING_TICKS != 0 || level.isRaining()
                || !AeolianConfig.enabled(Part.FIRE) || !AeolianConfig.simulates(level)) return;
        for (ServerPlayer player : level.players()) {
            double chance = AeolianConfig.preset().lightningPerDay.get() * Climate.dryness(level, player.blockPosition()) * LIGHTNING_TICKS / TICKS_PER_DAY;
            if (level.getRandom().nextDouble() < chance) strike(level, player.blockPosition());
        }
    }

    /** Lets lightning strike dry grass around here, if there is any. */
    static boolean strike(ServerLevel level, BlockPos around) {
        RandomSource random = level.getRandom();
        for (int i = 0; i < STRIKE_TRIES; i++) {
            double angle = random.nextDouble() * 2 * Math.PI;
            double distance = NEAREST_STRIKE + random.nextDouble() * (FARTHEST_STRIKE - NEAREST_STRIKE);
            int x = around.getX() + (int) (Math.cos(angle) * distance);
            int z = around.getZ() + (int) (Math.sin(angle) * distance);
            LevelChunk chunk = level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
            if (chunk == null) continue;
            BlockPos ground = new BlockPos(x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15), z);
            if (!level.canSpreadFireAround(ground) || !ignite(level, ground)) continue;
            LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.EVENT);
            if (bolt != null) {
                bolt.snapTo(Vec3.atBottomCenterOf(ground.above()));
                level.addFreshEntity(bolt);
            }
            return true;
        }
        return false;
    }
}
