package dev.aeolian.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class WorkSchedulerTest {
    private final AtomicLong clock = new AtomicLong();
    private final WorkScheduler scheduler = new WorkScheduler(clock::get);

    /** Work that needs {@code steps} slices of 1 ms each. */
    private WorkScheduler.Work work(int steps, AtomicInteger done) {
        int[] left = {steps};
        return () -> {
            clock.addAndGet(1_000_000);
            done.incrementAndGet();
            return --left[0] == 0;
        };
    }

    @Test
    void overBudgetWorkIsDelayedNotDropped() {
        AtomicInteger done = new AtomicInteger();
        for (int i = 0; i < 10; i++) scheduler.submit(i, work(4, done));
        int ticks = 0;
        while (scheduler.stats().pending() > 0) {
            scheduler.tick(3_000_000);
            ticks++;
        }
        assertEquals(40, done.get());
        assertEquals(14, ticks); // 40 ms of work at 3 ms per tick
        assertEquals(3, scheduler.stats().maxMs(), 1e-9);
    }

    @Test
    void longStepsArePaidBackSoTheAverageKeepsToTheBudget() {
        scheduler.submit("long", () -> {
            clock.addAndGet(2_000_000);
            return false;
        });
        for (int i = 0; i < 300; i++) scheduler.tick(3_000_000);
        assertEquals(3, scheduler.stats().averageMs(), 0.02);
        assertEquals(4, scheduler.stats().maxMs(), 1e-9);
    }

    @Test
    void urgentWorkNeverPaysBack() {
        scheduler.submit("long", () -> {
            clock.addAndGet(20_000_000);
            return true;
        });
        scheduler.tick(3_000_000);
        AtomicInteger steps = new AtomicInteger();
        scheduler.submitUrgent("tree", () -> {
            clock.addAndGet(1_000_000);
            return steps.incrementAndGet() == 3;
        });
        scheduler.tick(3_000_000);
        assertEquals(3, steps.get());
    }

    @Test
    void sameKeyIsMergedWhileWaitingButRunsAgainLater() {
        AtomicInteger done = new AtomicInteger();
        scheduler.submit("chunk", work(1, done));
        scheduler.submit("chunk", work(1, done));
        scheduler.tick(9_000_000);
        assertEquals(1, done.get());
        scheduler.submit("chunk", work(1, done));
        scheduler.tick(9_000_000);
        assertEquals(2, done.get());
    }

    @Test
    void workMayQueueMoreWorkUnderItsOwnKey() {
        AtomicInteger done = new AtomicInteger();
        scheduler.submit("a", () -> {
            scheduler.submit("a", work(1, done));
            return true;
        });
        scheduler.tick(9_000_000);
        assertEquals(1, done.get());
        assertEquals(0, scheduler.stats().pending());
    }

    @Test
    void playersDontWaitBehindTheWorld() {
        AtomicInteger world = new AtomicInteger();
        AtomicInteger player = new AtomicInteger();
        for (int i = 0; i < 100; i++) scheduler.submit(i, work(4, world));
        scheduler.tick(3_000_000);
        scheduler.submitUrgent("tree", work(2, player));
        scheduler.tick(3_000_000);
        assertEquals(2, player.get());
        assertEquals(4, world.get(), "the rest of the tick belongs to the world");
    }

    @Test
    void statsForgetTicksOlderThanAMinute() {
        scheduler.submit("slow", work(1, new AtomicInteger()));
        scheduler.tick(1);
        assertEquals(1, scheduler.stats().maxMs(), 1e-9);
        for (int i = 0; i < 1200; i++) scheduler.tick(1);
        assertEquals(0, scheduler.stats().maxMs(), 1e-9);
        assertTrue(scheduler.stats().ticks() == 1200);
    }
}
