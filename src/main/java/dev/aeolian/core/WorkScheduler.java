package dev.aeolian.core;

import java.util.LinkedHashMap;
import java.util.function.LongSupplier;

/**
 * The one queue for all world changes. Each tick it runs small steps until the time budget is used up.
 * Work that doesn't fit waits for the next tick; nothing is ever dropped.
 */
public final class WorkScheduler {
    @FunctionalInterface
    public interface Work {
        /** Does one small slice (well under a millisecond). Returns true when everything is done. */
        boolean step();
    }

    public record Stats(double averageMs, double maxMs, int ticks, int pending) {}

    private static final int WINDOW = 1200;

    private final LinkedHashMap<Object, Work> queue = new LinkedHashMap<>();
    private final long[] history = new long[WINDOW];
    private final LongSupplier nanoClock;
    private int ticks;

    public WorkScheduler(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    /** Queues work. If work with this key is already waiting, the new one is merged into it, so work must read what it owes from the world. */
    public void submit(Object key, Work work) {
        queue.putIfAbsent(key, work);
    }

    public void tick(long budgetNanos) {
        long start = nanoClock.getAsLong();
        long used = 0;
        while (!queue.isEmpty() && used < budgetNanos) {
            var next = queue.pollFirstEntry();
            if (!next.getValue().step()) {
                queue.put(next.getKey(), next.getValue()); // back of the line, so all chunks progress evenly
            }
            used = nanoClock.getAsLong() - start;
        }
        history[ticks++ % WINDOW] = used;
    }

    /** Average and maximum over the last minute (1200 ticks). */
    public Stats stats() {
        int n = Math.min(ticks, WINDOW);
        long sum = 0;
        long max = 0;
        for (int i = 0; i < n; i++) {
            sum += history[i];
            max = Math.max(max, history[i]);
        }
        return new Stats(n == 0 ? 0 : sum / 1e6 / n, max / 1e6, n, queue.size());
    }
}
