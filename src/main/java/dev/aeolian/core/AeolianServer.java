package dev.aeolian.core;

import dev.aeolian.Aeolian;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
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
    private record ChunkKey(ResourceKey<Level> dimension, long pos) {}

    private static @Nullable AeolianServer current;

    private final MinecraftServer server;
    private final WorkScheduler scheduler = new WorkScheduler(System::nanoTime);
    private final Map<ResourceKey<Level>, LongSet> loadedChunks = new HashMap<>();
    private long lastDay = -1;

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
        if (state.days() != lastDay) {
            lastDay = state.days();
            scheduler.submit("new day", () -> {
                loadedChunks.forEach((dimension, chunks) -> chunks.forEach((long pos) -> queueChunk(dimension, pos)));
                return true;
            });
        }
        scheduler.tick((long) (AeolianConfig.TICK_BUDGET_MS.get() * 1_000_000));
    }

    private void queueChunk(ResourceKey<Level> dimension, long pos) {
        scheduler.submit(new ChunkKey(dimension, pos), () -> simulateChunk(dimension, pos));
    }

    /** Brings one chunk up to today. The days it owes are stored in the chunk, so skipping an unloaded one loses nothing. */
    private boolean simulateChunk(ResourceKey<Level> dimension, long pos) {
        ServerLevel level = server.getLevel(dimension);
        LevelChunk chunk = level == null ? null : level.getChunkSource().getChunkNow(ChunkPos.getX(pos), ChunkPos.getZ(pos));
        if (chunk == null) return true;
        // Seasonal state will catch up on the days since LAST_DAY here. Dunes keep their own account, they freeze while unloaded.
        chunk.setData(ChunkData.LAST_DAY, WorldState.get(server).days());
        return true;
    }
}
