package dev.aeolian.seasons;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.aeolian.core.Season;
import java.util.function.ToDoubleFunction;
import org.junit.jupiter.api.Test;

class LeafYearTest {
    private static final int LENGTH = 24;
    private static final int YEAR = 4 * LENGTH;
    private static final double PLAINS = 16.25;
    private static final double FOREST = 13.75;
    private static final double SAVANNA = 46;

    private static LeafYear on(double day) {
        return on(day, -24);
    }

    private static LeafYear on(double day, double winter) {
        return new LeafYear(Season.blend(day, LENGTH, 0, 10, 0, winter), LeafYear.isWarming(day, LENGTH), 10, winter, new LeafYear.Thresholds(15, 9, 3, 1, 6));
    }

    /** The first day from the given one on which this is reached. */
    private static double first(double from, double place, ToDoubleFunction<LeafYear> what, double least) {
        for (double day = from; day < from + YEAR; day += 0.1) if (what.applyAsDouble(on(day)) >= least) return day;
        return Double.POSITIVE_INFINITY;
    }

    @Test
    void autumnMovesDownhill() {
        double before = 0;
        for (int height : new int[] {150, 100, 50, 0}) {
            double place = FOREST - 0.08 * height;
            double turning = first(36, place, year -> year.turned(place), 0.5);
            double falling = first(36, place, year -> year.bare(place), 0.5);
            assertTrue(turning > before + 0.5, height + " blocks up it turns on day " + turning + ", higher up on day " + before);
            assertTrue(falling > turning, "leaves fall after they turn");
            before = turning;
        }
        assertEquals(Season.AUTUMN, Season.of(before, LENGTH), "low forests turn in autumn, not on day " + before);
    }

    @Test
    void lowForestsAreGreenInSummerAndBareInWinter() {
        for (double place : new double[] {PLAINS, FOREST, 11.25, 5, 0, -10}) {
            assertEquals(0, on(36).bare(place), "bare in midsummer at " + place);
            assertEquals(0, on(35.9).bare(place), "bare just before midsummer at " + place);
            assertEquals(0, on(36).turned(place), "coloured in midsummer at " + place);
            assertEquals(1, on(84).bare(place), 1e-9, "bare in midwinter at " + place);
        }
        for (double day = 0; day < YEAR; day++) assertEquals(0, on(day).bare(SAVANNA) + on(day).turned(SAVANNA) + on(day).young(SAVANNA), "savanna on day " + day);
    }

    @Test
    void newWorldsStartWhileTheTreesComeOut() {
        double start = on(0).bare(FOREST);
        assertTrue(start > 0.3 && start < 1, "bare at the start: " + start);
        assertEquals(0, on(6).bare(FOREST), "bare after six days");
        assertTrue(on(6).young(FOREST) > 0, "young leaves after six days");
    }

    @Test
    void leavesNeverJump() {
        for (double winter : new double[] {-24, -10, -5, 5}) {
            for (double place = -20; place < 50; place += 1.3) {
                for (double day = 0; day < YEAR; day += 0.05) {
                    double change = Math.abs(on(day + 0.05, winter).bare(place) - on(day, winter).bare(place));
                    assertTrue(change < 0.03, "at " + place + " with winter " + winter + ", " + change + " of the leaves change at once on day " + day);
                }
            }
        }
    }
}
