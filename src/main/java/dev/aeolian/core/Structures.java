package dev.aeolian.core;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * Which generated buildings stand where. The game keeps that in the first chunk of each building. If that one isn't loaded, the whole server stops
 * until it has been read from the disk, so it is fetched here before anybody asks.
 */
public final class Structures {
    /** What stands in first chunks that weren't loaded. */
    // shortcut: kept until the server stops, a few kilobytes for each building; forget the far ones if that ever adds up
    private static final Map<ServerLevel, Long2ObjectOpenHashMap<CompletableFuture<Map<Structure, StructureStart>>>> FAR = new WeakHashMap<>();

    private Structures() {}

    /** Runs {@code then} as soon as the buildings in this chunk are known, often at once. */
    static void fetch(ServerLevel level, LevelChunk chunk, Runnable then) {
        List<CompletableFuture<?>> missing = new ArrayList<>();
        for (LongSet firsts : chunk.getAllReferences().values()) {
            firsts.forEach((long first) -> {
                if (loaded(level, first) != null) return;
                CompletableFuture<?> found = FAR.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>()).computeIfAbsent(first, f -> read(level, f));
                if (!found.isDone()) missing.add(found);
            });
        }
        if (missing.isEmpty()) then.run();
        // Whatever could not be read is asked for again when somebody needs it.
        else CompletableFuture.allOf(missing.toArray(CompletableFuture[]::new)).whenCompleteAsync((nothing, failed) -> then.run(), level.getServer());
    }

    private static CompletableFuture<Map<Structure, StructureStart>> read(ServerLevel level, long first) {
        ChunkStatus status = ChunkStatus.STRUCTURE_STARTS;
        // The game's own ticket for this runs out after one tick, whether the chunk is there or not.
        level.getChunkSource().addTicket(new Ticket(TicketType.PLAYER_SPAWN, ChunkLevel.byStatus(status)), ChunkPos.unpack(first));
        // Asked from its own thread, the server would wait for the answer.
        return CompletableFuture.supplyAsync(() -> level.getChunkSource().getChunkFuture(ChunkPos.getX(first), ChunkPos.getZ(first), status, true), Util.backgroundExecutor())
                .thenCompose(Function.identity())
                .thenApply(found -> found.orElseThrow(() -> new IllegalStateException(found.getError())).getAllStarts());
    }

    private static LevelChunk loaded(ServerLevel level, long pos) {
        return level.getChunkSource().getChunkNow(ChunkPos.getX(pos), ChunkPos.getZ(pos));
    }

    private static Map<Structure, StructureStart> startsAt(ServerLevel level, long first) {
        LevelChunk chunk = loaded(level, first);
        if (chunk != null) return chunk.getAllStarts();
        var far = FAR.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>());
        var known = far.get(first);
        if (known == null || !known.isDone() || known.isCompletedExceptionally()) {
            known = CompletableFuture.completedFuture(level.getChunk(ChunkPos.getX(first), ChunkPos.getZ(first), ChunkStatus.STRUCTURE_STARTS).getAllStarts());
            far.put(first, known);
        }
        return known.join();
    }

    /** All buildings that reach into this chunk. */
    public static List<StructureStart> in(ServerLevel level, ChunkAccess chunk) {
        List<StructureStart> found = new ArrayList<>();
        chunk.getAllReferences().forEach((structure, firsts) -> firsts.forEach((long first) -> {
            StructureStart start = startsAt(level, first).get(structure);
            if (start != null && start.isValid()) found.add(start);
        }));
        return found;
    }

    /** Whether this block lies within a part of such a building. */
    public static boolean isInside(ServerLevel level, BlockPos pos, Predicate<Holder<Structure>> kind) {
        List<StructureStart> starts = in(level, level.getChunk(pos));
        if (starts.isEmpty()) return false;
        Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        for (StructureStart start : starts) {
            if (!start.getBoundingBox().isInside(pos) || !kind.test(structures.wrapAsHolder(start.getStructure()))) continue;
            for (StructurePiece piece : start.getPieces()) if (piece.getBoundingBox().isInside(pos)) return true;
        }
        return false;
    }
}
