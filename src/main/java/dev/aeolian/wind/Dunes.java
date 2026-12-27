package dev.aeolian.wind;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.ChunkData;
import dev.aeolian.core.Wind;
import dev.aeolian.core.WorldState;
import dev.aeolian.drift.ArrayField;
import dev.aeolian.drift.DriftField;
import dev.aeolian.drift.DriftSolver;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Lets the wind move sand in one dimension, a few blocks at a time and evenly over the day. */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class Dunes {
    public static final TagKey<Biome> BIOMES = TagKey.create(Registries.BIOME, Aeolian.id("dunes"));

    /** What never changes about a chunk while it is loaded. */
    static final class ChunkInfo {
        final BitSet duneBiome = new BitSet(256);
        final List<BoundingBox> structures = new ArrayList<>();
        double lastVisit;
    }

    public record Result(int sweeps, double days, int chunks, long blocks, double seconds) {}

    private record SandWork(ResourceKey<Level> dimension, long chunk) {}

    /** Each chunk gets a visit this often. */
    private static final int VISIT_TICKS = 1024;
    private static final int POLLS_PER_SWEEP = 256;
    private static final int POLLS_PER_STEP = 4;
    private static final double SIMULATE_SECONDS = 30;
    /** The wind changes within two days, so longer steps would skip over its gusts and calms. */
    private static final double DAYS_PER_STEP = 0.25;
    /** Plants regrow after each round. */
    private static final int DAYS_PER_ROUND = 12;

    private static final Map<ResourceKey<Level>, Dunes> ALL = new HashMap<>();

    private final ServerLevel level;
    private final SandField field;
    /** Only tests clear this, after changing a biome. */
    final Long2ObjectOpenHashMap<ChunkInfo> infos = new Long2ObjectOpenHashMap<>();
    private final SplittableRandom random = new SplittableRandom();

    private Dunes(ServerLevel level) {
        this.level = level;
        this.field = new SandField(level, this);
    }

    public static Dunes of(ServerLevel level) {
        return ALL.computeIfAbsent(level.dimension(), d -> new Dunes(level));
    }

    @SubscribeEvent
    static void onStopped(ServerStoppedEvent event) {
        ALL.clear();
    }

    @SubscribeEvent
    static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && ALL.containsKey(level.dimension())) {
            of(level).infos.remove(event.getChunk().getPos().pack());
        }
    }

    /** Runs before the work queue, so this tick's work sees the world as it is now. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onTick(ServerTickEvent.Post event) {
        for (ServerLevel level : event.getServer().getAllLevels()) {
            Dunes dunes = of(level);
            dunes.field.forget();
            if (!AeolianConfig.enabled(Part.WIND) || !AeolianConfig.simulates(level)) continue;
            int tick = event.getServer().getTickCount();
            // Queueing is a job too, so /aeolian perf includes what it costs.
            AeolianServer.scheduler().submitUrgent(dunes, () -> {
                dunes.queueWork(tick);
                return true;
            });
        }
    }

    private void queueWork(int tick) {
        AeolianServer.loadedChunks(level).forEach((long chunk) -> {
            if ((HashCommon.mix(chunk) + tick) % VISIT_TICKS == 0) queueChunk(chunk);
        });
        if (tick % 20 != 0) return;
        int second = tick / 20;
        int digSeconds = AeolianConfig.preset().villagerDigSeconds.get();
        for (Villager villager : level.getEntities(EntityTypeTest.forClass(Villager.class), v -> (v.getId() + second) % digSeconds == 0 && isInDunes(v))) {
            AeolianServer.scheduler().submit(villager.getUUID(), () -> {
                DoorDigging.dig(level, field, solver(), villager, random);
                return true;
            });
        }
    }

    private boolean isInDunes(Villager villager) {
        LevelChunk chunk = field.chunk(villager.chunkPosition().x(), villager.chunkPosition().z());
        return chunk != null && isDuneBiome(chunk, villager.getBlockX(), villager.getBlockZ());
    }

    private void queueChunk(long pos) {
        AeolianServer.scheduler().submit(new SandWork(level.dimension(), pos), () -> moveSand(pos));
    }

    /** One slice of work. What the wind still owes is saved in the chunk, so nothing is lost when it unloads. */
    private boolean moveSand(long pos) {
        LevelChunk chunk = field.chunk(ChunkPos.getX(pos), ChunkPos.getZ(pos));
        if (chunk == null) return true;
        ChunkInfo info = info(chunk);
        // Sand that slid out of the desert is still blown on from there.
        if (info.duneBiome.isEmpty() && chunk.getExistingDataOrNull(ChunkData.DRIFTED) == null) return true;

        WorldState state = WorldState.get(level.getServer());
        double days = Math.max(0, state.elapsed() - info.lastVisit);
        info.lastVisit = state.elapsed();
        double owed = chunk.getData(ChunkData.SAND_DEBT) + days * speed(state.wind(level)) * POLLS_PER_SWEEP;
        DriftSolver solver = solver();
        for (int i = 0; i < POLLS_PER_STEP && owed >= 1; i++, owed--) {
            solver.poll(chunk.getPos().getMinBlockX() + random.nextInt(16), chunk.getPos().getMinBlockZ() + random.nextInt(16));
        }
        chunk.setData(ChunkData.SAND_DEBT, owed);
        if (owed >= 1) return false;
        if (!info.duneBiome.isEmpty()) regrowPlants(chunk);
        return true;
    }

    private void regrowPlants(LevelChunk chunk) {
        DesertPlants.regrow(level, field, chunk, duneChunksAround(chunk), windDay(), random);
    }

    /** The dune chunks that are ticking within one chunk of this one, itself included. */
    List<LevelChunk> duneChunksAround(LevelChunk chunk) {
        List<LevelChunk> around = new ArrayList<>(9);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                LevelChunk other = field.chunk(chunk.getPos().x() + x, chunk.getPos().z() + z);
                if (other != null && !info(other).duneBiome.isEmpty()) around.add(other);
            }
        }
        return around;
    }

    private DriftSolver solver() {
        Wind wind = WorldState.get(level.getServer()).wind(level);
        return new DriftSolver(field, random, wind.dx(), wind.dz());
    }

    private ChunkInfo info(LevelChunk chunk) {
        return infos.computeIfAbsent(chunk.getPos().pack(), key -> {
            ChunkInfo info = new ChunkInfo();
            info.lastVisit = WorldState.get(level.getServer()).elapsed();
            if (!AeolianConfig.simulates(level)) return info;
            ChunkPos pos = chunk.getPos();
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            for (int i = 0; i < 256; i++) {
                int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, i & 15, i >> 4);
                if (level.getBiome(cursor.set(pos.getMinBlockX() + (i & 15), y, pos.getMinBlockZ() + (i >> 4))).is(BIOMES)) info.duneBiome.set(i);
            }
            if (info.duneBiome.isEmpty()) return info;
            for (StructureStart start : level.structureManager().startsForStructure(pos, structure -> true)) {
                for (StructurePiece piece : start.getPieces()) {
                    if (piece.getBoundingBox().intersects(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ())) {
                        info.structures.add(piece.getBoundingBox());
                    }
                }
            }
            return info;
        });
    }

    boolean isDuneBiome(LevelChunk chunk, int x, int z) {
        return info(chunk).duneBiome.get((z & 15) << 4 | x & 15);
    }

    boolean isStructure(LevelChunk chunk, int x, int y, int z) {
        for (BoundingBox box : info(chunk).structures) if (box.isInside(x, y, z)) return true;
        return false;
    }

    /** The surface as the wind sees it, for the heightmap picture. */
    public DriftField view() {
        field.forget();
        return field;
    }

    double windDay() {
        return WorldState.get(level.getServer()).windDay();
    }

    /** Sweeps per day in this wind. */
    private static double speed(Wind wind) {
        double usualStrength = AeolianConfig.WIND_STRENGTH.get();
        return usualStrength == 0 ? 0 : AeolianConfig.DUNE_SWEEPS_PER_DAY.get() * wind.strength() / usualStrength;
    }

    /**
     * Runs whole sweeps at once on a copy of the ticking area around a chunk and writes the difference into the world. The wind's
     * clock moves on by the days these sweeps take, so the wind turns as it would in the game, and plants regrow in between.
     * This stops the server while it runs; it is a debug tool. The wind must not be calm.
     */
    public Result simulate(ChunkPos center, int chunkRadius, int sweeps) {
        long start = System.nanoTime();
        WorldState state = WorldState.get(level.getServer());
        double firstDay = state.windDay();
        int fromX = (center.x() - chunkRadius) * 16;
        int fromZ = (center.z() - chunkRadius) * 16;
        int size = (2 * chunkRadius + 1) * 16;
        AABB area = new AABB(fromX, level.getMinY(), fromZ, fromX + size, level.getMaxY(), fromZ + size);
        List<LevelChunk> chunks = new ArrayList<>();
        double perSweep = (double) size * size;
        double done = 0;
        long moved = 0;
        while (done < sweeps && (System.nanoTime() - start) / 1e9 < SIMULATE_SECONDS) {
            field.forget();
            chunks.clear();
            for (int x = fromX >> 4; x < (fromX + size) >> 4; x++) {
                for (int z = fromZ >> 4; z < (fromZ + size) >> 4; z++) {
                    LevelChunk chunk = field.chunk(x, z);
                    if (chunk != null && !info(chunk).duneBiome.isEmpty()) chunks.add(chunk);
                }
            }
            for (LevelChunk chunk : chunks) regrowPlants(chunk);
            ArrayField copy = field.copy(fromX, fromZ, size);
            for (double day = 0; day < DAYS_PER_ROUND && done < sweeps; day += DAYS_PER_STEP) {
                copy.now = state.windDay();
                Wind wind = state.wind(level);
                DriftSolver solver = new DriftSolver(copy, random, wind.dx(), wind.dz());
                double part = Math.min(sweeps - done, speed(wind) * DAYS_PER_STEP);
                for (long i = Math.round(part * perSweep); i > 0; i--) if (solver.poll(fromX + random.nextInt(size), fromZ + random.nextInt(size))) moved++;
                done += part;
                state.advanceWind(DAYS_PER_STEP);
            }
            liftEntities(copy, area);
            field.apply(copy, fromX, fromZ);
        }
        return new Result((int) Math.round(done), state.windDay() - firstDay, chunks.size(), moved, (System.nanoTime() - start) / 1e9);
    }

    /** Puts everyone who stood on sand on top of the new dune, so nobody is buried. */
    private void liftEntities(ArrayField result, AABB area) {
        for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, area)) {
            int target = Integer.MIN_VALUE;
            AABB box = entity.getBoundingBox();
            for (int x = (int) Math.floor(box.minX); x <= (int) Math.floor(box.maxX); x++) {
                for (int z = (int) Math.floor(box.minZ); z <= (int) Math.floor(box.maxZ); z++) {
                    int before = field.surface(x, z);
                    int after = result.surface(x, z);
                    if (before != DriftField.UNKNOWN && after > before && box.minY < after && box.maxY > before) target = Math.max(target, after);
                }
            }
            if (target > Integer.MIN_VALUE) entity.teleportTo(entity.getX(), target, entity.getZ());
        }
    }
}
