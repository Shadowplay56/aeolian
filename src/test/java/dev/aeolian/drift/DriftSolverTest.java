package dev.aeolian.drift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.aeolian.core.Wind;
import dev.aeolian.drift.DriftField.Ground;
import java.util.ArrayDeque;
import java.util.SplittableRandom;
import java.util.function.IntBinaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

@Execution(ExecutionMode.CONCURRENT)
class DriftSolverTest {
    /** A field plus the wind and the random numbers of one test. */
    private static final class Desert {
        final ArrayField field;
        final int size;
        DriftSolver solver;
        final SplittableRandom random;

        Desert(int size, double windDegrees, long seed) {
            this.size = size;
            field = new ArrayField(0, 0, size);
            random = new SplittableRandom(seed);
            solver = new DriftSolver(field, random, Math.cos(Math.toRadians(windDegrees)), Math.sin(Math.toRadians(windDegrees)));
        }

        Desert sand(int depth, IntBinaryOperator base) {
            for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) field.set(x, z, Ground.OPEN, base.applyAsInt(x, z) + depth, depth);
            return this;
        }

        Desert sweep(int sweeps) {
            poll((long) sweeps * size * size);
            return this;
        }

        void poll(long times) {
            for (long i = times; i > 0; i--) solver.poll(random.nextInt(size), random.nextInt(size));
        }

        long total(int fromX, int fromZ, int toX, int toZ) {
            long sum = 0;
            for (int x = fromX; x < toX; x++) for (int z = fromZ; z < toZ; z++) sum += field.depth(x, z);
            return sum;
        }

        long total() {
            return total(0, 0, size, size);
        }

        /** Connected areas at least one block above the average surface. */
        int bumps() {
            double level = 1;
            for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) level += field.surface(x, z) / (double) (size * size);
            boolean[] seen = new boolean[size * size];
            ArrayDeque<Integer> open = new ArrayDeque<>();
            int bumps = 0;
            for (int start = 0; start < seen.length; start++) {
                if (seen[start] || field.surface(start % size, start / size) < level) continue;
                bumps++;
                seen[start] = true;
                open.add(start);
                while (!open.isEmpty()) {
                    int i = open.poll();
                    for (int[] side : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        int x = i % size + side[0];
                        int z = i / size + side[1];
                        if (x < 0 || z < 0 || x >= size || z >= size || seen[x + z * size] || field.surface(x, z) < level) continue;
                        seen[x + z * size] = true;
                        open.add(x + z * size);
                    }
                }
            }
            return bumps;
        }

        int[] heights() {
            int[] heights = new int[size * size];
            for (int i = 0; i < heights.length; i++) heights[i] = field.surface(i % size, i / size);
            return heights;
        }

        /** Loose blocks standing more than one block above a neighbour that could take them. */
        int tooSteep() {
            int count = 0;
            for (int x = 0; x + 1 < size; x++) {
                for (int z = 0; z + 1 < size; z++) {
                    for (int[] n : new int[][] {{x + 1, z}, {x, z + 1}}) {
                        int step = field.surface(x, z) - field.surface(n[0], n[1]);
                        if (step > 1 && field.depth(x, z) > 0 || step < -1 && field.depth(n[0], n[1]) > 0) count++;
                    }
                }
            }
            return count;
        }
    }

    private static int hills(int x, int z) {
        return (int) Math.round(20 + 8 * Math.sin(x / 14.0) * Math.cos(z / 17.0));
    }

    @Test
    void dunesFormMergeAndKeepAllTheirSand() {
        for (int wind : new int[] {0, 20, 45}) {
            Desert desert = new Desert(256, wind, 1).sand(3, (x, z) -> 0).sweep(10);
            int young = desert.bumps();
            desert.sweep(90);
            int old = desert.bumps();
            assertTrue(old <= young * 0.2, "wind " + wind + ": bumps went from " + young + " to " + old);
            assertEquals(3 * 256 * 256, desert.total(), "sand at wind " + wind);
            assertEquals(0, desert.tooSteep(), "steep steps at wind " + wind);
            int tallest = 0;
            int bare = 0;
            for (int x = 0; x < 256; x++) {
                for (int z = 0; z < 256; z++) {
                    tallest = Math.max(tallest, desert.field.depth(x, z));
                    if (desert.field.depth(x, z) == 0) bare++;
                }
            }
            assertTrue(tallest >= 9 && tallest <= 20, "tallest " + tallest + " at wind " + wind);
            assertTrue(bare > 0.2 * 256 * 256 && bare < 0.6 * 256 * 256, "bare columns " + bare + " at wind " + wind);
        }
    }

    @Test
    void dunesCreepDownwind() {
        Desert desert = new Desert(256, 0, 9).sand(3, (x, z) -> 0).sweep(30);
        int[] before = desert.heights();
        desert.sweep(5);
        int[] after = desert.heights();
        long best = Long.MIN_VALUE;
        int shift = 0;
        for (int s = -20; s <= 20; s++) {
            long match = 0;
            for (int z = 0; z < 256; z++) for (int x = 40; x < 216; x++) match -= Math.abs(before[x + z * 256] - after[x + s + z * 256]);
            if (match > best) {
                best = match;
                shift = s;
            }
        }
        assertTrue(shift >= 2 && shift <= 12, "moved " + shift + " blocks in 5 sweeps");
    }

    @Test
    void housesAreBuriedAndLaterUncovered() {
        for (int depth : new int[] {2, 3}) {
            Desert desert = new Desert(256, 0, 7).sand(depth, (x, z) -> 0);
            int cycles = buriedAndUncovered(desert, () -> desert.sweep(1));
            assertTrue(cycles >= 14, "at depth " + depth + " only " + cycles + " of 16 houses were buried and uncovered");
        }
    }

    /** The wind of a real world: 300 sweeps at 0.5 per day are about 600 days, in which it drifts and wobbles many times. */
    @Test
    void housesAreBuriedAndLaterUncoveredInTurningWind() {
        for (int seed = 1; seed <= 3; seed++) {
            Desert desert = new Desert(256, 0, seed).sand(3, (x, z) -> 0);
            double[] day = new double[1];
            int worldSeed = seed;
            int cycles = buriedAndUncovered(desert, () -> {
                // Steps of a quarter day, because the wind changes within two days.
                for (double owed = 1; owed > 1e-9; day[0] += 0.25) {
                    Wind wind = Wind.prevailing(worldSeed, day[0], 96, 30, 20, 0.6, 0.3);
                    desert.solver = new DriftSolver(desert.field, desert.random, wind.dx(), wind.dz());
                    double part = Math.min(owed, 0.5 * wind.strength() / 0.6 * 0.25);
                    desert.poll(Math.round(part * 256 * 256));
                    owed -= part;
                }
            });
            assertTrue(day[0] > 580 && day[0] < 700, day[0] + " days passed");
            assertEquals(3 * 256 * 256 - 16 * 81 * 3, desert.total(), "sand");
            assertTrue(cycles >= 14, "with world seed " + seed + " only " + cycles + " of 16 houses were buried and uncovered");
        }
    }

    /** Puts 16 houses into the desert and counts how many were buried and then uncovered within 300 sweeps. */
    private static int buriedAndUncovered(Desert desert, Runnable oneSweep) {
        for (int i = 0; i < 16; i++) {
            for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) desert.field.set(24 + i % 4 * 64 + x, 24 + i / 4 * 64 + z, Ground.OPEN, 5, 0);
        }
        boolean[] buried = new boolean[16];
        boolean[] freed = new boolean[16];
        for (int sweep = 0; sweep < 300; sweep++) {
            oneSweep.run();
            for (int i = 0; i < 16; i++) {
                int covered = 0;
                for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) if (desert.field.depth(24 + i % 4 * 64 + x, 24 + i / 4 * 64 + z) > 0) covered++;
                if (covered >= 65) buried[i] = true;
                if (buried[i] && covered <= 16) freed[i] = true;
            }
        }
        int cycles = 0;
        for (boolean free : freed) if (free) cycles++;
        return cycles;
    }

    @Test
    void rowsLoopOnHillsSoNothingPilesUpAtTheEnds() {
        for (boolean hilly : new boolean[] {false, true}) {
            Desert desert = new Desert(240, 0, 3).sand(3, hilly ? DriftSolverTest::hills : (x, z) -> 20).sweep(200);
            assertEquals(3 * 240 * 240, desert.total());
            for (int strip = 0; strip < 3; strip++) {
                double mean = desert.total(strip * 80, 0, strip * 80 + 80, 240) / (80.0 * 240);
                assertTrue(mean > 0.7 && mean < 7, "strip " + strip + " has a mean depth of " + mean + (hilly ? " on hills" : " on flat ground"));
            }
        }
    }

    @Test
    void twoLoadedAreasKeepTheirOwnSand() {
        // Two players: areas side by side with an unloaded strip between them, sharing some rows.
        Desert desert = new Desert(420, 0, 4);
        for (int x = 0; x < 192; x++) for (int z = 0; z < 192; z++) desert.field.set(x, z, Ground.OPEN, hills(x, z) + 3, 3);
        for (int x = 224; x < 416; x++) for (int z = 100; z < 292; z++) desert.field.set(x, z, Ground.OPEN, hills(x, z) + 3, 3);
        for (long i = 100L * 420 * 420; i > 0; i--) desert.solver.poll(desert.random.nextInt(420), desert.random.nextInt(420));
        assertEquals(3 * 192 * 192, desert.total(0, 0, 192, 192), "sand in the first area");
        assertEquals(3 * 192 * 192, desert.total(224, 100, 416, 292), "sand in the second area");
        assertTrue(desert.total(0, 0, 64, 192) > 0.7 * 64 * 192, "the upwind side of the first area ran empty");
        assertTrue(desert.total(224, 100, 288, 292) > 0.7 * 64 * 192, "the upwind side of the second area ran empty");
    }

    @Test
    void waterIsAFlatEdgeNotADeepPit() {
        // A lake across the wind. The field only knows its water level; the sand may neither enter it nor drain into it.
        Desert desert = new Desert(200, 0, 5).sand(3, (x, z) -> 0);
        for (int x = 90; x < 110; x++) for (int z = 0; z < 200; z++) desert.field.set(x, z, Ground.CLOSED, 2, 0);
        long left = desert.total(0, 0, 90, 200);
        long right = desert.total(110, 0, 200, 200);
        desert.sweep(100);
        assertEquals(0, desert.total(90, 0, 110, 200), "sand in the water");
        for (int x = 90; x < 110; x++) for (int z = 0; z < 200; z++) assertEquals(2, desert.field.surface(x, z), "water level");
        assertEquals(left, desert.total(0, 0, 90, 200), "sand on the upwind shore");
        assertEquals(right, desert.total(110, 0, 200, 200), "sand on the downwind shore");
    }

    @Test
    void sandCrossesSmallGapsButNotWideOnes() {
        for (int gap : new int[] {1, 4, 20}) {
            Desert desert = new Desert(120, 0, 6).sand(3, (x, z) -> 0);
            for (int x = 60; x < 60 + gap; x++) for (int z = 0; z < 120; z++) desert.field.set(x, z, Ground.CLOSED, 0, 0);
            // Empty the downwind side: only sand that crosses the gap can fill it again.
            for (int x = 60 + gap; x < 120; x++) for (int z = 0; z < 120; z++) desert.field.set(x, z, Ground.OPEN, 0, 0);
            desert.sweep(20);
            long crossed = desert.total(60 + gap, 0, 120, 120);
            assertTrue(gap < 5 ? crossed > 1000 : crossed == 0, crossed + " blocks crossed a gap of " + gap);
        }
    }

    @Test
    void grassAroundADesertStaysAlmostFree() {
        Desert desert = new Desert(240, 0, 8);
        for (int x = 0; x < 240; x++) {
            for (int z = 0; z < 240; z++) {
                boolean inside = Math.hypot(x - 120, z - 120) < 80;
                desert.field.set(x, z, inside ? Ground.OPEN : Ground.EDGE, inside ? 4 : 0, inside ? 4 : 0);
            }
        }
        long sand = desert.total();
        desert.sweep(200);
        assertEquals(sand, desert.total());
        long outside = 0;
        for (int x = 0; x < 240; x++) {
            for (int z = 0; z < 240; z++) {
                double distance = Math.hypot(x - 120, z - 120);
                if (distance >= 80) outside += desert.field.depth(x, z);
                if (distance >= 80 + 25) assertEquals(0, desert.field.depth(x, z), "sand far out on the grass at " + x + " " + z);
            }
        }
        assertTrue(outside < sand * 0.25, outside + " of " + sand + " blocks lie on grass");
    }

    @Test
    void plantsCatchSandAndAreBuried() {
        ArrayField field = new ArrayField(0, 0, 20);
        for (int x = 0; x < 20; x++) field.set(x, 10, Ground.OPEN, 0, 0);
        field.set(2, 10, Ground.OPEN, 1, 1);
        field.set(7, 10, Ground.PLANT, 0, 0);
        assertTrue(new DriftSolver(field, new SplittableRandom(1), 1, 0).poll(2, 10));
        assertEquals(1, field.depth(7, 10));
        assertEquals(Ground.OPEN, field.ground(7, 10));
    }

    @Test
    void plantsHoldSandAgainstWindButDontStandOnPillars() {
        Desert desert = new Desert(200, 0, 10).sand(3, (x, z) -> 0);
        for (int x = 3; x < 200; x += 7) for (int z = 3; z < 200; z += 7) desert.field.set(x, z, Ground.PLANT, 3, 3);
        desert.field.set(0, 0, Ground.PLANT, 3, 3);
        assertFalse(desert.solver.poll(0, 0), "the wind took sand from below a plant");
        desert.sweep(60);
        assertEquals(3 * 200 * 200, desert.total());
        assertEquals(0, desert.tooSteep(), "steep steps");
    }

    @Test
    void columnsRememberWhenAndHowDeepTheyMoved() {
        ArrayField field = new ArrayField(0, 0, 20);
        for (int x = 0; x < 20; x++) field.set(x, 10, Ground.OPEN, 0, 0);
        field.set(2, 10, Ground.OPEN, 1, 1);
        field.set(7, 10, Ground.PLANT, 0, 0);
        field.now = 12.5;
        field.lift(2, 10);
        field.drop(2, 10);
        assertEquals(Double.NaN, field.lastMoved(2, 10), "a block put back where it was has not moved");
        assertTrue(new DriftSolver(field, new SplittableRandom(1), 1, 0).poll(2, 10));
        assertEquals(12.5, field.lastMoved(2, 10));
        assertEquals(12.5, field.lastMoved(7, 10));
        assertEquals(Double.NaN, field.lastMoved(4, 10));
        assertEquals(0, field.lowest(2, 10));
        assertEquals(0, field.lowest(7, 10), "the block that landed lies above the lowest surface");
    }

    /** A thin cover of leaves on a meadow with one long wall across the wind, three blocks high. */
    @Test
    void leavesPileUpBehindAWall() {
        int size = 96;
        ArrayField field = new ArrayField(0, 0, size);
        for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) {
            boolean wall = x == 48 && z >= 24 && z < 72;
            field.set(x, z, wall ? Ground.CLOSED : Ground.OPEN, wall ? 24 : 2, wall ? 0 : 2);
        }
        SplittableRandom random = new SplittableRandom(5);
        DriftSolver solver = new DriftSolver(field, random, 1, 0, DriftSolver.Material.LEAVES);
        for (long i = 20L * size * size; i > 0; i--) solver.poll(random.nextInt(size), random.nextInt(size));
        long total = 0;
        int deepest = 0;
        long behind = 0;
        for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) {
            total += field.depth(x, z);
            deepest = Math.max(deepest, field.depth(x, z));
            if (x > 48 && x <= 54 && z >= 24 && z < 72) behind += field.depth(x, z);
        }
        assertEquals(2L * (size * size - 48), total, "leaves");
        assertTrue(deepest >= 8, "the deepest pile should be a whole block, not " + deepest + " layers");
        double usual = 2.0 * 6 * 48;
        assertTrue(behind > 3 * usual, "behind the wall there are " + behind + " layers, before the wind " + usual);
    }

    /** A field of snow, in layers. */
    private static ArrayField snow(int size, IntBinaryOperator ground, IntBinaryOperator depth) {
        ArrayField field = new ArrayField(0, 0, size);
        for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) {
            field.set(x, z, Ground.OPEN, ground.applyAsInt(x, z) + depth.applyAsInt(x, z), depth.applyAsInt(x, z));
        }
        return field;
    }

    private static long total(ArrayField field) {
        long sum = 0;
        for (int x = 0; x < field.size; x++) for (int z = 0; z < field.size; z++) sum += field.depth(x, z);
        return sum;
    }

    /** The slope goes up one block per column: 45 degrees. */
    @Test
    void aSteepSlopeHoldsTenLayersOfSnow() {
        ArrayField slope = snow(48, (x, z) -> 8 * x, (x, z) -> 10);
        SplittableRandom random = new SplittableRandom(7);
        DriftSolver calm = new DriftSolver(slope, random, 1, 0, DriftSolver.Material.SNOW);
        for (int i = 0; i < 48 * 48; i++) assertTrue(calm.add(random.nextInt(48), random.nextInt(48)));
        long shallow = 0;
        for (int x = 0; x < 48; x++) for (int z = 0; z < 48; z++) if (slope.depth(x, z) < 8) shallow++;
        assertEquals(11L * 48 * 48, total(slope), "layers");
        assertEquals(0, shallow, "columns that lost their snow on a slope of 45 degrees");
    }

    /** Every single slide is checked, on hills, with snow of very uneven depth. */
    @Test
    void snowNeverSlidesUphill() {
        SplittableRandom random = new SplittableRandom(3);
        int size = 64;
        int[] slides = new int[1];
        int[] top = new int[1];
        ArrayField hills = new ArrayField(0, 0, size) {
            private int from;

            @Override
            public void lift(int x, int z) {
                // First comes the shovelful, which has to end up no higher than where it was put. Everything after it slides.
                if (top[0] == Integer.MIN_VALUE) {
                    slides[0]++;
                    from = surface(x, z);
                }
                super.lift(x, z);
            }

            @Override
            public boolean drop(int x, int z) {
                int most = top[0] == Integer.MIN_VALUE ? from : top[0];
                top[0] = Integer.MIN_VALUE;
                assertTrue(surface(x, z) + 1 <= most, "snow went up from " + most + " to " + (surface(x, z) + 1));
                return super.drop(x, z);
            }
        };
        for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) {
            int depth = random.nextInt(4) == 0 ? 20 : 2;
            hills.set(x, z, Ground.OPEN, 8 * hills(x, z) + depth, depth);
        }
        long before = total(hills);
        DriftSolver solver = new DriftSolver(hills, random, 1, 0, DriftSolver.Material.SNOW);
        // Shovelfuls from all over the place heaped up in one spot, so that snow slides at both ends.
        for (int i = 0; i < 20 * size * size; i++) {
            int toX = 20 + random.nextInt(8);
            int toZ = 20 + random.nextInt(8);
            top[0] = hills.surface(toX, toZ) + 1;
            solver.shovel(random.nextInt(size), random.nextInt(size), toX, toZ);
        }
        assertEquals(before, total(hills), "layers");
        assertTrue(slides[0] > 1000, "only " + slides[0] + " slides, so this proves nothing");
    }

    /** A house of 9 by 9 blocks and 4 blocks high on a snowfield. */
    @Test
    void windClearsTheFrontOfAHouseAndPilesSnowBehindIt() {
        int size = 96;
        ArrayField field = snow(size, (x, z) -> 0, (x, z) -> 6);
        for (int x = 40; x < 49; x++) for (int z = 40; z < 49; z++) field.set(x, z, Ground.OPEN, 32 + 6, 6);
        long before = total(field);
        SplittableRandom random = new SplittableRandom(5);
        DriftSolver solver = new DriftSolver(field, random, 1, 0, DriftSolver.Material.SNOW);
        for (long i = 20L * size * size; i > 0; i--) solver.poll(random.nextInt(size), random.nextInt(size));
        assertEquals(before, total(field), "layers");
        double front = 0;
        double behind = 0;
        double roof = 0;
        for (int z = 41; z < 48; z++) {
            for (int x = 1; x <= 6; x++) {
                front += field.depth(40 - x, z) / 42.0;
                behind += field.depth(48 + x, z) / 42.0;
            }
            for (int x = 40; x < 49; x++) roof += field.depth(x, z) / 63.0;
        }
        assertTrue(behind > 12, "behind the house there are only " + behind + " layers");
        assertTrue(front < 5, "in front of the house there are still " + front + " layers");
        assertTrue(roof < 6, "wind should not load the roof, but there are " + roof + " layers");
    }
}
