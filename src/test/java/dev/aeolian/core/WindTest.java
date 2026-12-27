package dev.aeolian.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WindTest {
    private static Wind at(long seed, double day) {
        return Wind.prevailing(seed, day, 96, 30, 20, 0.6, 0.3);
    }

    private static double turn(double from, double to) {
        return Math.abs((to - from + 540) % 360 - 180);
    }

    @Test
    void staysNearItsPrevailingDirectionAndNeverJumps() {
        for (long seed = 0; seed < 20; seed++) {
            Wind calmCentre = Wind.prevailing(seed, 0, 96, 0, 0, 0.6, 0);
            for (double day = 0; day < 200; day += 0.05) {
                Wind now = at(seed, day);
                assertTrue(turn(calmCentre.degrees(), now.degrees()) <= 50.001, "left its sector");
                assertTrue(turn(now.degrees(), at(seed, day + 0.05).degrees()) < 3, "jumped");
                assertTrue(now.strength() >= 0.3 - 1e-9 && now.strength() <= 0.9 + 1e-9);
            }
        }
    }

    @Test
    void sameSeedAndDayGiveTheSameWind() {
        assertEquals(at(7, 12.5), at(7, 12.5));
    }

    @Test
    void directionMatchesMinecraftYaw() {
        assertEquals(1, new Wind(0, 1).dz(), 1e-9);
        assertEquals(1, new Wind(270, 1).dx(), 1e-9);
        assertEquals("east", new Wind(-90, 1).compass());
        assertEquals("south", new Wind(350, 1).compass());
    }
}
