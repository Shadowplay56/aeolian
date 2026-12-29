package dev.aeolian.core;

import dev.aeolian.Aeolian;
import dev.aeolian.seasons.Seasons;
import dev.aeolian.snow.Blizzard;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.Nullable;

/** Runs the calendar and the work queue of the current server. */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class AeolianServer {
    /** Tells clients about a new block, but wakes neither its neighbours nor the block itself. */
    public static final int SILENT = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_SKIP_ON_PLACE;

    /** Each chunk is brought up to date this often, and all of them when the calendar jumps by more than a night's sleep. */
    private static final int VISIT_TICKS = 1024;
    public static final double DAYS_PER_VISIT = VISIT_TICKS / 24000.0;
    private static final double JUMP = 0.75;

    private static @Nullable AeolianServer current;

    private final MinecraftServer server;
    private final WorkScheduler scheduler = new WorkScheduler(System::nanoTime);
    private final Map<ResourceKey<Level>, ChunkVisits> visits = new HashMap<>();
    private double lastDay = Double.NEGATIVE_INFINITY;

    private AeolianServer(MinecraftServer server) {
        this.server = server;
    }

    public static WorkScheduler scheduler() {
        if (current == null) throw new IllegalStateException("No server is running");
        return current.scheduler;
    }

    /** The chunks of a simulated dimension that are loaded right now, not all of them ticking. */
    public static LongSet loadedChunks(ServerLevel level) {
        ChunkVisits visits = current == null ? null : current.visits.get(level.dimension());
        return visits == null ? LongSets.EMPTY_SET : visits.loaded();
    }

    /** Whether players still have to wait for this chunk. */
    public static boolean isHeldBack(LevelChunk chunk) {
        ChunkVisits visits = current == null ? null : current.visits.get(chunk.getLevel().dimension());
        return visits != null && visits.isWanted(chunk.getPos().pack());
    }

    /**
     * Changes a block {@link #SILENT}ly, but doesn't ask every animal and monster on the server whether its path is still free, as the game does.
     * With hundreds of them that took longer than all the rest. For snow, ice and sand, where the ground rises or sinks a little.
     */
    public static void setLayer(ServerLevel level, BlockPos pos, BlockState state) {
        if (!level.setBlock(pos, state, SILENT & ~Block.UPDATE_CLIENTS)) return;
        level.getChunkSource().blockChanged(pos);
        level.getPathTypeCache().invalidate(pos);
    }

    static int waitingChunks() {
        return current == null ? 0 : current.visits.values().stream().mapToInt(ChunkVisits::size).sum();
    }

    @SubscribeEvent
    static void onStart(ServerAboutToStartEvent event) {
        current = new AeolianServer(event.getServer());
        List<String> changed = AeolianConfig.changedSettings();
        if (changed.isEmpty()) Aeolian.LOGGER.info("All settings are at their defaults");
        else Aeolian.LOGGER.info("{} settings differ from the current defaults:", changed.size());
        changed.forEach(setting -> Aeolian.LOGGER.info("  {}", setting));
    }

    @SubscribeEvent
    static void onStopping(ServerStoppingEvent event) {
        if (current != null) current.visits.values().forEach(ChunkVisits::finish);
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        current = null;
    }

    @SubscribeEvent
    static void onChunkLoad(ChunkEvent.Load event) {
        if (current == null || !(event.getLevel() instanceof ServerLevel level) || !AeolianConfig.simulates(level)) return;
        if (event.getChunk() instanceof LevelChunk chunk) current.visits.computeIfAbsent(level.dimension(), d -> new ChunkVisits(level)).load(chunk);
    }

    @SubscribeEvent
    static void onChunkWatch(ChunkWatchEvent.Watch event) {
        ChunkVisits visits = current == null ? null : current.visits.get(event.getLevel().dimension());
        if (visits != null) visits.want(event.getChunk());
    }

    @SubscribeEvent
    static void onChunkUnload(ChunkEvent.Unload event) {
        if (current == null || !(event.getLevel() instanceof ServerLevel level)) return;
        ChunkVisits visits = current.visits.get(level.dimension());
        if (visits != null) visits.unload(event.getChunk().getPos().pack());
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (current != null) current.tick();
    }

    private void tick() {
        WorldState state = WorldState.get(server);
        state.followClock(server.overworld().getOverworldClockTime());
        state.followWeather(server.overworld().isRaining());
        double day = state.calendarDay();
        boolean jumped = Math.abs(day - lastDay) > JUMP;
        lastDay = day;
        int tick = server.getTickCount();
        // Queueing is a job too, so /aeolian perf includes what it costs.
        scheduler.submitUrgent(jumped ? "jump" : "visits", () -> {
            for (ChunkVisits due : visits.values()) {
                due.loaded().forEach((long pos) -> {
                    if (jumped || (HashCommon.mix(pos) + tick) % VISIT_TICKS == 0) due.add(pos);
                });
                scheduler.submit(due, due);
            }
            return true;
        });
        for (ServerLevel level : server.getAllLevels()) {
            if (!AeolianConfig.simulates(level)) continue;
            Seasons.showCalendar(level);
            Blizzard.showWind(level);
        }
        scheduler.tick((long) (AeolianConfig.TICK_BUDGET_MS.get() * 1_000_000));
    }
}
