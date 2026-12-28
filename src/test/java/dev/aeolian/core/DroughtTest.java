package dev.aeolian.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DroughtTest {
    private static final int SEASON = 24;
    private static final Drought.Warmth WARMTH = day -> Season.blend(day, SEASON, 0, 10, 0, -24) / 10;

    @Test
    void driesInSummerAndIsWetAgainInWinter() {
        double midsummer = Drought.afterLong(0, 0, 1.5 * SEASON, WARMTH, 3, 10);
        double lateSummer = Drought.afterLong(midsummer, 1.5 * SEASON, 2 * SEASON, WARMTH, 3, 10);
        assertTrue(midsummer > 2 && lateSummer > 6, midsummer + ", then " + lateSummer);
        assertEquals(0, Drought.afterLong(lateSummer, 2 * SEASON, 3.5 * SEASON, WARMTH, 3, 10));
    }

    @Test
    void rainHelpsAndNothingLeavesTheScale() {
        assertEquals(6, Drought.after(5, 1, 1, 0, 3, 10));
        assertEquals(3, Drought.after(5, 1, 1, 1, 3, 10));
        assertEquals(10, Drought.after(5, 100, 1, 0, 3, 10));
        assertEquals(0, Drought.after(5, 1, 1, 1, 100, 10));
    }

    @Test
    void withoutRainOnlyTheCalendarCounts() {
        double[] yearly = {0, 0.5, 1, 1.25, 1.5, 2, 2.5, 3, 3.5, 5.5, -2.5};
        double[] dry = {0, 0, 0, 0.5, 1, 1, 0.5, 0, 0, 1, 1};
        for (int i = 0; i < dry.length; i++) assertEquals(dry[i], Drought.withoutRain(yearly[i] * SEASON, SEASON), 1e-9, "year " + yearly[i]);
    }
}
