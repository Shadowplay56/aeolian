package dev.aeolian.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SeasonTest {
    @Test
    void yearRunsThroughAllSeasonsAndStartsInSpring() {
        assertEquals(Season.SPRING, Season.of(0, 24));
        assertEquals(Season.SPRING, Season.of(23.99, 24));
        assertEquals(Season.SUMMER, Season.of(24, 24));
        assertEquals(Season.AUTUMN, Season.of(48, 24));
        assertEquals(Season.WINTER, Season.of(95.5, 24));
        assertEquals(Season.SPRING, Season.of(96, 24));
        assertEquals(1, Season.dayOfSeason(24, 24));
        assertEquals(24, Season.dayOfSeason(95.5, 24));
    }

    @Test
    void blendHitsEachValueMidSeasonAndNeverJumps() {
        assertEquals(10, Season.blend(36, 24, 0, 10, 0, -24), 1e-9);
        assertEquals(-24, Season.blend(84, 24, 0, 10, 0, -24), 1e-9);
        assertEquals(Season.blend(0, 24, 0, 10, 0, -24), Season.blend(96, 24, 0, 10, 0, -24), 1e-9);
        for (double day = 0; day < 200; day += 0.1) {
            double change = Season.blend(day + 0.1, 24, 0, 10, 0, -24) - Season.blend(day, 24, 0, 10, 0, -24);
            assertTrue(Math.abs(change) <= 0.1001, "jump at day " + day);
        }
    }
}
