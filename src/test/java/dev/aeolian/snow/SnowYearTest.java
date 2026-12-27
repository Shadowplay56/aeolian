package dev.aeolian.snow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.aeolian.core.Season;
import org.junit.jupiter.api.Test;

/** With the default numbers of the normal preset. */
class SnowYearTest {
    private static final int LENGTH = 24;
    private static final int YEAR = 4 * LENGTH;
    private static final int WINTER = 3 * LENGTH;
    private static final double PLAINS = 16.25;
    private static final double FOREST = 13.75;
    private static final double SNOWY_PLAINS = -3.75;
    private static final double PEAK = -30;

    private static double season(double day) {
        return Season.blend(day, LENGTH, 0, 10, 0, -24);
    }

    /** Snow on this day, starting with nothing a year earlier. */
    private static double snow(double place, double day) {
        return new SnowYear(SnowYearTest::season, day - YEAR, day).snow(0, place, 1.2, 12, 2);
    }

    private static double frost(double place, double day) {
        return new SnowYear(SnowYearTest::season, day - YEAR, day).frost(place, 2, 76);
    }

    @Test
    void lowlandsAreWhiteInWinterOnly() {
        for (double place : new double[] {PLAINS, FOREST}) {
            assertEquals(0, snow(place, WINTER - 2), 0.01, "snow at the end of autumn");
            double deepest = 0;
            for (int day = WINTER; day < YEAR; day++) deepest = Math.max(deepest, snow(place, day));
            assertTrue(deepest > 8 && deepest < 16, "the deepest snow of a winter should reach the limit of a flat roof, but was " + deepest);
            assertTrue(snow(place, YEAR + 1) < 3, "a new world should start almost free of snow, not with " + snow(place, YEAR + 1));
            assertEquals(0, snow(place, YEAR + 3), 0.01, "snow on the fourth day of spring");
        }
    }

    @Test
    void coldPlacesHoldTheirSnowButItNeverGrowsWithoutEnd() {
        for (int day = 0; day < YEAR; day++) assertTrue(snow(PEAK, day) > 12 && snow(PEAK, day) < 15, "snow on a peak on day " + day + " is " + snow(PEAK, day));
        assertEquals(0, snow(SNOWY_PLAINS, 1.5 * LENGTH), 0.01, "snowy plains in the middle of summer");
        assertTrue(snow(SNOWY_PLAINS, 0) > 8, "snowy plains in early spring");
    }

    @Test
    void manyShortVisitsGiveTheSameAsOneLong() {
        double from = WINTER;
        double visits = 0;
        for (double day = from; day < from + 20; day += 0.25) visits = new SnowYear(SnowYearTest::season, day, day + 0.25).snow(visits, PLAINS, 1.2, 12, 2);
        double once = new SnowYear(SnowYearTest::season, from, from + 20).snow(0, PLAINS, 1.2, 12, 2);
        assertEquals(once, visits, 0.6);
    }

    @Test
    void lakesFreezeInWinterAndOpenInSpring() {
        assertEquals(0, frost(PLAINS, WINTER), 0.01);
        double previous = 0;
        for (int day = WINTER + 5; day <= WINTER + 20; day++) {
            assertTrue(frost(PLAINS, day) > previous, "frost on winter day " + (day - WINTER + 1));
            previous = frost(PLAINS, day);
        }
        assertTrue(previous > 40, "the coldest lakes should carry a horse, frost is only " + previous);
        assertEquals(0, frost(PLAINS, YEAR + 6), 0.01, "frost after a week of spring");
        assertEquals(0, frost(SNOWY_PLAINS, 1.9 * LENGTH), 0.01, "even frozen rivers open in late summer");
    }
}
