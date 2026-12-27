package dev.aeolian.water;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class WaterFlowTest {
    private static final int SIZE = 18;

    private static double total(WaterFlow flow) {
        return Arrays.stream(flow.water).sum();
    }

    @Test
    void runsDownhillIntoTheHollowAndNoneIsLost() {
        WaterFlow flow = new WaterFlow(SIZE);
        // A funnel with its lowest point at 9, 9.
        for (int i = 0; i < SIZE * SIZE; i++) flow.ground[i] = 8 * Math.max(Math.abs(i % SIZE - 9), Math.abs(i / SIZE - 9));
        Arrays.fill(flow.water, 0.2);
        double before = total(flow);
        flow.run(1);
        assertTrue(flow.water[9 + 9 * SIZE] > 8, "one pass should bring most of it to the bottom, not " + flow.water[9 + 9 * SIZE]);
        flow.run(50);
        assertEquals(before, total(flow), 1e-9);
        double level = flow.water[9 + 9 * SIZE];
        for (int i = 0; i < SIZE * SIZE; i++) if (flow.ground[i] > level + 0.5) assertTrue(flow.water[i] < 0.02, "water above its level at " + i % SIZE + " " + i / SIZE);
    }

    @Test
    void standsLevelOnFlatGround() {
        WaterFlow flow = new WaterFlow(SIZE);
        flow.water[5 + 5 * SIZE] = 324;
        flow.run(2000);
        for (double water : flow.water) assertEquals(1, water, 0.2);
        assertEquals(324, total(flow), 1e-9);
    }

    @Test
    void aDitchToTheRiverDrainsTheField() {
        WaterFlow with = field(true);
        WaterFlow without = field(false);
        for (int hour = 0; hour < 24; hour++) {
            for (WaterFlow flow : new WaterFlow[] {with, without}) {
                for (int i = 0; i < SIZE * SIZE; i++) flow.water[i] += 0.5;
                flow.run(8);
            }
        }
        // The field is 14 wide, the ditch runs through its middle.
        double wet = without.water[4 + 6 * SIZE];
        double drained = with.water[4 + 6 * SIZE];
        assertTrue(wet > 6, "without a ditch: " + wet);
        assertTrue(drained < wet / 10, "with a ditch: " + drained + ", without: " + wet);
    }

    @Test
    void hollowsBesideARiverKeepWaterUpToTheirRim() {
        WaterFlow flow = new WaterFlow(SIZE);
        for (int i = 0; i < SIZE * SIZE; i++) {
            flow.ground[i] = 8;
            flow.drain[i] = i % SIZE == 0;
        }
        flow.ground[9 + 9 * SIZE] = 5;
        Arrays.fill(flow.water, 4);
        flow.run(8);
        assertEquals(3, flow.water[9 + 9 * SIZE], 1e-9);
        assertEquals(3, total(flow), 1e-9);
    }

    @Test
    void aHumpInTheDitchDoesNotHideTheRiver() {
        WaterFlow flow = field(true);
        // The ditch goes on into the next chunk, and rises a little towards the river.
        for (int z = 0; z <= 15; z++) flow.ground[8 + z * SIZE] = 0.3 * z;
        Arrays.fill(flow.water, 3);
        flow.run(8);
        assertTrue(flow.water[8 + 6 * SIZE] < 4.5, "water in the ditch: " + flow.water[8 + 6 * SIZE]);
        assertTrue(flow.water[7 + 6 * SIZE] < 0.1, "water beside it: " + flow.water[7 + 6 * SIZE]);
        assertTrue(flow.way[8] < WaterFlow.FAR, "the next chunk should learn the way to the river");
    }

    @Test
    void aDitchCanAlsoEndOnAHillside() {
        WaterFlow flow = field(true);
        Arrays.fill(flow.drain, false);
        for (int i = 16 * SIZE; i < SIZE * SIZE; i++) flow.ground[i] = -16;
        Arrays.fill(flow.water, 3);
        flow.run(8);
        assertTrue(flow.water[4 + 6 * SIZE] < 0.1, "water left on the field: " + flow.water[4 + 6 * SIZE]);
        assertEquals(3 * SIZE * SIZE, total(flow), 1e-9, "it went on downhill, but wasn't lost");
    }

    @Test
    void bumpsOnFlatGroundAreNoWayOut() {
        WaterFlow flow = new WaterFlow(SIZE);
        SplittableRandom random = new SplittableRandom(2);
        for (int i = 0; i < SIZE * SIZE; i++) flow.ground[i] = random.nextDouble() * 7;
        Arrays.fill(flow.water, 3);
        flow.run(1);
        for (double water : flow.water) assertTrue(water < 30, water + " in one place, so it all ran to the edge");
    }

    /** Two chunks side by side: flat ground, a hump of 5 near the eastern end and a river behind it. */
    private static final class TwoChunks {
        final double[] ground = new double[32 * 16];
        final double[] water = new double[32 * 16];
        final int[] way = new int[32 * 16];
        final double[] rim = new double[32 * 16];
        boolean river = true;

        TwoChunks() {
            Arrays.fill(water, 3);
            Arrays.fill(way, WaterFlow.FAR);
            for (int i = 0; i < ground.length; i++) if (i % 32 == 28) ground[i] = 5;
        }

        void visit() {
            for (int chunk = 0; chunk < 2; chunk++) {
                WaterFlow flow = new WaterFlow(SIZE);
                Arrays.fill(flow.ground, Double.NaN);
                for (int pass = 0; pass < 2; pass++) {
                    for (int i = 0; i < SIZE * SIZE; i++) {
                        int x = chunk * 16 + i % SIZE - 1;
                        int z = i / SIZE - 1;
                        if (x < 0 || z < 0 || x > 31 || z > 15) continue;
                        int at = x + z * 32;
                        boolean inside = i % SIZE > 0 && i % SIZE < SIZE - 1;
                        if (pass == 0) {
                            flow.ground[i] = ground[at];
                            flow.water[i] = water[at];
                            flow.drain[i] = river && x > 29;
                            if (!inside) {
                                flow.exit[i] = way[at];
                                flow.exitRim[i] = rim[at];
                            }
                        } else {
                            water[at] = flow.water[i];
                            if (inside) {
                                way[at] = flow.way[i];
                                rim[at] = flow.rim[i];
                            }
                        }
                    }
                    if (pass == 0) flow.run(8);
                }
            }
        }

        double west() {
            double sum = 0;
            for (int i = 0; i < water.length; i++) if (i % 32 < 28) sum += water[i];
            return sum;
        }
    }

    @Test
    void waterStaysBehindAHumpInTheNextChunk() {
        TwoChunks land = new TwoChunks();
        for (int visit = 0; visit < 40; visit++) land.visit();
        assertTrue(land.west() >= 3 * 28 * 16, "3 of water can't get over a hump of 5, but this is left of " + 3 * 28 * 16 + ": " + land.west());
        assertEquals(30, land.way[0], "columns to the river");
        Arrays.fill(land.water, 7);
        for (int visit = 0; visit < 40; visit++) land.visit();
        assertEquals(5 * 28 * 16, land.west(), 28 * 16 * 0.2, "but what stands higher does");
    }

    /** Two chunks may each believe that the river is behind the other one, after somebody built over it. */
    @Test
    void waterDoesNotPileUpBetweenTwoChunks() {
        double border = 0;
        for (int visit = 0; visit < 50; visit++) {
            WaterFlow flow = new WaterFlow(SIZE);
            Arrays.fill(flow.water, 1);
            for (int z = 0; z < SIZE; z++) {
                flow.exit[SIZE - 1 + z * SIZE] = 20 + visit;
                flow.water[SIZE - 1 + z * SIZE] = border / SIZE;
            }
            flow.run(1);
            border = 0;
            for (int z = 0; z < SIZE; z++) border += flow.water[SIZE - 1 + z * SIZE];
        }
        assertTrue(border / SIZE < 2, "water in each column between the chunks: " + border / SIZE);
    }

    @Test
    void aFloodedFieldStaysFloodedUpToTheEdge() {
        WaterFlow flow = new WaterFlow(SIZE);
        for (int i = 0; i < SIZE * SIZE; i++) flow.ground[i] = 7.0 * (i % SIZE) / (SIZE - 1);
        Arrays.fill(flow.water, 12);
        flow.run(8);
        double shallowest = Arrays.stream(flow.water).min().orElseThrow();
        assertTrue(shallowest > 0.9, "water stands a block high at the lowest edge, so not only " + shallowest + " is left on the highest bump");
    }

    @Test
    void aWayOutInTheNextChunkCountsToo() {
        WaterFlow flow = new WaterFlow(SIZE);
        Arrays.fill(flow.water, 1);
        flow.exit[17 + 9 * SIZE] = 20;
        flow.run(1);
        assertEquals(1, total(flow), 1e-9, "all of it runs off, except what already stood in the next chunk");
        assertEquals(20 + 17 + 9, flow.way[0], "columns to the river");
    }

    /** Flat ground with a bank around it, and a river on the other side of the southern bank. */
    private static WaterFlow field(boolean ditch) {
        WaterFlow flow = new WaterFlow(SIZE);
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                boolean bank = x < 2 || x > 15 || z < 2 || z == 15;
                flow.ground[x + z * SIZE] = ditch && x == 8 && z >= 2 ? 0 : z > 15 ? 0 : bank ? 16 : 8;
                flow.drain[x + z * SIZE] = z > 15;
            }
        }
        return flow;
    }

    @Test
    void unknownGroundTakesNothing() {
        WaterFlow flow = new WaterFlow(SIZE);
        SplittableRandom random = new SplittableRandom(1);
        for (int i = 0; i < SIZE * SIZE; i++) {
            flow.ground[i] = i % SIZE == 0 ? Double.NaN : random.nextInt(20);
            flow.water[i] = i % SIZE == 0 ? 0 : 3;
        }
        double before = total(flow);
        flow.run(20);
        assertEquals(before, total(flow), 1e-9);
        for (int z = 0; z < SIZE; z++) assertEquals(0, flow.water[z * SIZE]);
    }
}
