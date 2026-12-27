package dev.aeolian.drift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.aeolian.drift.DriftField.Ground;
import java.util.function.IntBinaryOperator;
import org.junit.jupiter.api.Test;

class AvalancheTest {
    private static final int SIZE = 96;
    private static final int FOOT = 40;
    private static final int MIDDLE = SIZE / 2;
    private static final Avalanche.Limits LIMITS = new Avalanche.Limits(10, 3, 16, 200, 3000);

    /** Ground heights are in blocks, snow in layers. */
    private static ArrayField field(int snow, IntBinaryOperator ground) {
        ArrayField field = new ArrayField(0, 0, SIZE);
        field.deepest = 32;
        for (int x = 0; x < SIZE; x++) for (int z = 0; z < SIZE; z++) field.set(x, z, Ground.OPEN, 8 * ground.applyAsInt(x, z) + snow, snow);
        return field;
    }

    /** A slope of 45 degrees down to the east, flat from {@link #FOOT} on. */
    private static int slope(int x, int z) {
        return Math.max(0, FOOT - x);
    }

    private static long total(ArrayField field) {
        long sum = 0;
        for (int x = 0; x < SIZE; x++) for (int z = 0; z < SIZE; z++) sum += field.depth(x, z);
        return sum;
    }

    /** Runs it to the end and returns how many waves it took. */
    private static int run(ArrayField field, Avalanche avalanche) {
        int waves = 0;
        while (!avalanche.isOver()) {
            while (!avalanche.step(field, 16)) {}
            assertTrue(++waves < 2000, "it never comes to rest");
        }
        return waves;
    }

    private static int changedFarthestEast(ArrayField field, int snow) {
        int farthest = -1;
        for (int x = 0; x < SIZE; x++) for (int z = 0; z < SIZE; z++) if (field.depth(x, z) != snow) farthest = Math.max(farthest, x);
        return farthest;
    }

    @Test
    void runsDownTheSlopeAndStopsOnFlatGround() {
        ArrayField field = field(10, AvalancheTest::slope);
        assertTrue(Avalanche.canStart(field, 15, MIDDLE, 10));
        long before = total(field);
        int waves = run(field, Avalanche.start(field, 15, MIDDLE, LIMITS));
        assertEquals(before, total(field), "layers");
        assertTrue(field.depth(15, MIDDLE) <= 5, "where it broke loose there are still " + field.depth(15, MIDDLE) + " layers");
        int end = changedFarthestEast(field, 10);
        assertTrue(end > FOOT + 5 && end < FOOT + 30, "it ran " + (end - FOOT) + " columns over flat ground");
        int deepest = 0;
        for (int x = FOOT; x < SIZE; x++) deepest = Math.max(deepest, field.depth(x, MIDDLE));
        assertTrue(deepest >= 16, "only " + deepest + " layers at the foot, which buries nobody");
        assertTrue(waves < 200, waves + " waves");
        for (int x = 1; x < SIZE - 1; x++) for (int z = 1; z < SIZE - 1; z++) assertTrue(field.depth(x, z) <= 32, "too deep at " + x + " " + z);
    }

    @Test
    void needsDeepSnowAndASteepSlope() {
        assertFalse(Avalanche.canStart(field(9, AvalancheTest::slope), 15, MIDDLE, 10), "9 layers");
        ArrayField flat = field(20, (x, z) -> 5);
        assertFalse(Avalanche.canStart(flat, 15, MIDDLE, 10), "flat ground");
        assertFalse(Avalanche.canStart(field(20, (x, z) -> (SIZE - x) / 2), 15, MIDDLE, 10), "a slope of 27 degrees");
        run(flat, Avalanche.start(flat, 15, MIDDLE, LIMITS));
        assertEquals(20, flat.depth(15 + 6, MIDDLE), "even if something sets it off, flat snow stays");
    }

    @Test
    void neverRunsUphillAndFlowsAroundTrees() {
        // A valley: down to the east, a flat floor of 6 columns, then up again.
        ArrayField field = field(12, (x, z) -> x < FOOT + 6 ? slope(x, z) : x - FOOT - 5);
        for (int z = MIDDLE - 1; z <= MIDDLE + 1; z++) field.set(25, z, Ground.CLOSED, 8 * 30, 0);
        long before = total(field);
        run(field, Avalanche.start(field, 12, MIDDLE, LIMITS));
        assertEquals(before, total(field), "layers");
        for (int z = 0; z < SIZE; z++) for (int x = FOOT + 6 + 4; x < SIZE; x++) assertTrue(field.depth(x, z) <= 12, "snow went up the other side at " + x + " " + z);
        for (int z = MIDDLE - 1; z <= MIDDLE + 1; z++) assertEquals(0, field.depth(25, z), "snow in a tree");
    }

    @Test
    void leavesNoTowersBehind() {
        ArrayField field = field(12, (x, z) -> (int) Math.max(0, 0.85 * (FOOT + 5 - x) + 2.5 * Math.sin(z * 0.25) + 1.5 * Math.sin(x * 0.4 + z * 0.1)));
        run(field, Avalanche.start(field, 15, MIDDLE, LIMITS));
        int moved = 0;
        for (int x = 1; x < SIZE - 1; x++) for (int z = 1; z < SIZE - 1; z++) {
            for (int[] side : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int toX = x + side[0];
                int toZ = z + side[1];
                if (field.depth(x, z) == 12 || field.depth(toX, toZ) == 12 || field.surface(toX, toZ) >= field.surface(x, z) - 2) continue;
                moved++;
                assertTrue(field.depth(x, z) - field.depth(toX, toZ) <= 2, field.depth(x, z) + " layers beside " + field.depth(toX, toZ) + " at " + x + " " + z);
            }
        }
        assertTrue(moved > 200, "only " + moved + " places looked at");
    }

    @Test
    void staysWithinItsLimits() {
        ArrayField field = field(10, (x, z) -> SIZE - x);
        Avalanche.Limits small = new Avalanche.Limits(10, 3, 16, 50, 300);
        Avalanche avalanche = Avalanche.start(field, 10, MIDDLE, small);
        assertEquals(50, avalanche.moving().size(), "columns that come loose");
        run(field, avalanche);
        int changed = 0;
        for (int x = 0; x < SIZE; x++) for (int z = 0; z < SIZE; z++) if (field.depth(x, z) != 10) changed++;
        assertTrue(changed > 100 && changed < 600, changed + " columns changed");
    }
}
