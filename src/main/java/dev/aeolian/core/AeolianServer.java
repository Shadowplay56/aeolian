package dev.aeolian.core;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.food.FoodStorage;
import dev.aeolian.seasons.Leaves;
import dev.aeolian.seasons.Seasons;
import dev.aeolian.snow.Blizzard;
import dev.aeolian.snow.Snow;
import dev.aeolian.water.Puddles;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.Nullable;

/** Runs the calendar and the work queue of the current server. */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class AeolianServer {
    /** Tells clients about a new block, but wakes neither its neighbours nor the block itself. */
    public static final int SILENT = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_SKIP_ON_PLACE;

    private record ChunkKey(ResourceKey<Level> dimension, long pos) {}

    /** Each chunk is brought up to date this often, and all of them when the calendar jumps by more than a night's sleep. */
    private static final int VISIT_TICKS = 1024;
    public static final double DAYS_PER_VISIT = VISIT_TICKS / 24000.0;
    private static final double JUMP = 0.75;

    private static @Nullable AeolianServer current;

    private final MinecraftServer server;
    private final WorkScheduler scheduler = new WorkScheduler(System::nanoTime);
    private final Map<ResourceKey<Level>, LongSet> loadedChunks = new HashMap<>();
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
        return current == null ? LongSets.EMPTY_SET : current.loadedChunks.getOrDefault(level.dimension(), LongSets.EMPTY_SET);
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
    static void onStopped(ServerStoppedEvent event) {
        current = null;
    }

    @SubscribeEvent
    static void onChunkLoad(ChunkEvent.Load event) {
        if (current == null || !(event.getLevel() instanceof ServerLevel level) || !AeolianConfig.simulates(level)) return;
        long pos = event.getChunk().getPos().pack();
        current.loadedChunks.computeIfAbsent(level.dimension(), d -> new LongOpenHashSet()).add(pos);
        current.queueChunk(level.dimension(), pos);
    }

    @SubscribeEvent
    static void onChunkUnload(ChunkEvent.Unload event) {
        if (current == null || !(event.getLevel() instanceof ServerLevel level)) return;
        LongSet loaded = current.loadedChunks.get(level.dimension());
        if (loaded != null) loaded.remove(event.getChunk().getPos().pack());
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (current != null) current.tick();
    }

    private void tick() {
        WorldState state = WorldState.get(server);
        state.followClock(server.overworld().getOverworldClockTime());
        double day = state.calendarDay();
        boolean jumped = Math.abs(day - lastDay) > JUMP;
        lastDay = day;
        int tick = server.getTickCount();
        // Queueing is a job too, so /aeolian perf includes what it costs.
        scheduler.submitUrgent(jumped ? "jump" : "visits", () -> {
            loadedChunks.forEach((dimension, chunks) -> chunks.forEach((long pos) -> {
                if (jumped || (HashCommon.mix(pos) + tick) % VISIT_TICKS == 0) queueChunk(dimension, pos);
            }));
            return true;
        });
        for (ServerLevel level : server.getAllLevels()) {
            if (!AeolianConfig.simulates(level)) continue;
            Seasons.showCalendar(level);
            Blizzard.showWind(level);
        }
        scheduler.tick((long) (AeolianConfig.TICK_BUDGET_MS.get() * 1_000_000));
    }

    private void queueChunk(ResourceKey<Level> dimension, long pos) {
        scheduler.submit(new ChunkKey(dimension, pos), new WorkScheduler.Work() {
            private @Nullable Deque<WorkScheduler.Work> parts;

            @Override
            public boolean step() {
                ServerLevel level = server.getLevel(dimension);
                LevelChunk chunk = level == null ? null : level.getChunkSource().getChunkNow(ChunkPos.getX(pos), ChunkPos.getZ(pos));
                if (chunk == null) return true;
                if (parts == null) parts = visit(level, chunk);
                if (!parts.isEmpty() && parts.peek().step()) parts.poll();
                return parts.isEmpty();
            }
        });
    }

    /** What has to be done in a chunk since it was last looked at. */
    private Deque<WorkScheduler.Work> visit(ServerLevel level, LevelChunk chunk) {
        // It may have waited for a while, so it asks for the day now.
        double day = WorldState.get(server).calendarDay();
        // New land looks as if the last year had passed over it.
        Double last = chunk.getExistingDataOrNull(ChunkData.LAST_DAY);
        double from = last == null ? day - 4 * AeolianConfig.DAYS_PER_SEASON.get() : Math.min(last, day);
        chunk.setData(ChunkData.LAST_DAY, day);
        Deque<WorkScheduler.Work> parts = new ArrayDeque<>();
        parts.add(new Leaves.Visit(level, chunk, from, day));
        if (AeolianConfig.enabled(Part.SNOW)) parts.add(new Snow.Visit(level, chunk, from, day));
        parts.add(new Puddles.Visit(level, chunk, from, day));
        if (AeolianConfig.enabled(Part.FOOD)) parts.add(new FoodStorage(level, chunk, from, day));
        return parts;
    }
}
