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

    public record Stats(double averageMs, double maxMs, int ticks, int pending, long blocksChanged) {}

    private static final int WINDOW = 1200;

    /** What players started, such as a falling tree. It must not wait behind hundreds of chunks. */
    private final LinkedHashMap<Object, Work> urgent = new LinkedHashMap<>();
    private final LinkedHashMap<Object, Work> queue = new LinkedHashMap<>();
    private final long[] history = new long[WINDOW];
    private final int[] changeHistory = new int[WINDOW];
    private final LongSupplier nanoClock;
    /** What the last tick took too long. The next one gets that much less, so the average keeps to the budget. */
    private long debt;
    private int ticks;
    private int changes;

    public WorkScheduler(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    /** Queues work. If work with this key is already waiting, the new one is merged into it, so work must read what it owes from the world. */
    public void submit(Object key, Work work) {
        queue.putIfAbsent(key, work);
    }

    /** The same, but it runs before everything that is not urgent. Only for short work. */
    public void submitUrgent(Object key, Work work) {
        urgent.putIfAbsent(key, work);
    }

    /** Work reports the blocks it changed, so perf can tell a busy minute from an idle one. */
    public void countChanges(int blocks) {
        changes += blocks;
    }

    public void tick(long budgetNanos) {
        long start = nanoClock.getAsLong();
        long used = 0;
        long budget = budgetNanos - debt;
        // What a player waits for never has to pay back.
        while (used < (urgent.isEmpty() ? budget : budgetNanos)) {
            LinkedHashMap<Object, Work> from = urgent.isEmpty() ? queue : urgent;
            var next = from.pollFirstEntry();
            if (next == null) break;
            if (!next.getValue().step()) {
                from.put(next.getKey(), next.getValue()); // back of the line, so all chunks progress evenly
            }
            used = nanoClock.getAsLong() - start;
        }
        // Never all of it, so the rest goes on too.
        debt = Math.clamp(used - budget, 0, budgetNanos / 2);
        history[ticks % WINDOW] = used;
        changeHistory[ticks % WINDOW] = changes;
        changes = 0;
        ticks++;
    }

    /** Average and maximum over the last minute (1200 ticks). */
    public Stats stats() {
        int n = Math.min(ticks, WINDOW);
        long sum = 0;
        long max = 0;
        long changed = 0;
        for (int i = 0; i < n; i++) {
            sum += history[i];
            max = Math.max(max, history[i]);
            changed += changeHistory[i];
        }
        return new Stats(n == 0 ? 0 : sum / 1e6 / n, max / 1e6, n, urgent.size() + queue.size(), changed);
    }
}
