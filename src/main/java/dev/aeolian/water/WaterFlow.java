package dev.aeolian.water;

import java.util.Arrays;
import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.stream.IntStream;

/**
 * Water on a square piece of ground. It runs downhill, stands level in hollows and is gone once it reaches a drain, such as a river.
 * Where it can get to a drain without climbing, or off this square to clearly lower ground, only what is below the rim of a hollow stays.
 */
final class WaterFlow {
    /** Drains count as this much lower than they are, so that they also take water that stands level with them. */
    private static final double DRAIN_DEPTH = 8;
    private static final double TOO_LITTLE = 0.01;
    /** Nobody knows what comes after an edge, so it counts as this much higher: one block. Less could be a bump on flat ground, see {@link Puddles}. */
    private static final double UNKNOWN_BANK = 8;
    /** Columns to the next drain that count as no way out. */
    static final int FAR = 128;

    final int size;
    /** Heights in the same unit as the water. NaN is unknown ground, where nothing goes. */
    final double[] ground;
    final double[] water;
    final boolean[] drain;
    /** Columns from here to a drain somewhere outside, where one is known. */
    final int[] exit;
    /** How high water must stand here to get to that drain. */
    final double[] exitRim;
    /** Columns from here to a drain, once it has run. */
    final int[] way;
    /** How high water must stand here to get there. */
    final double[] rim;

    WaterFlow(int size) {
        this.size = size;
        ground = new double[size * size];
        water = new double[size * size];
        drain = new boolean[size * size];
        exit = new int[size * size];
        Arrays.fill(exit, FAR);
        exitRim = new double[size * size];
        way = new int[size * size];
        rim = new double[size * size];
    }

    /** With each pass, water runs down a slope of any length, but spreads by only one column on flat ground. */
    void run(int passes) {
        // From the top down, so that water runs all the way in one pass.
        int[] order = IntStream.range(0, ground.length).filter(i -> !Double.isNaN(ground[i])).boxed().sorted(Comparator.comparingDouble(i -> -ground[i])).mapToInt(i -> i).toArray();
        for (int pass = 0; pass < passes; pass++) {
            for (int i : order) if (!drain[i] && water[i] > TOO_LITTLE) run(i % size, i / size);
        }
        runOut();
        for (int i = 0; i < water.length; i++) if (drain[i]) water[i] = 0;
    }

    /** @param rim how high water must stand to get out from here */
    private record Step(int column, double rim, int way) {}

    /** Finds the lowest way out from everywhere, and sends all water along it that stands higher than the way does. */
    private void runOut() {
        int[] next = new int[ground.length];
        boolean[] done = new boolean[ground.length];
        PriorityQueue<Step> open = new PriorityQueue<>(Comparator.comparingDouble(Step::rim).thenComparingInt(Step::way));
        for (int i = 0; i < ground.length; i++) {
            next[i] = -1;
            way[i] = drain[i] ? 0 : exit[i];
            rim[i] = Double.POSITIVE_INFINITY;
            boolean edge = i % size == 0 || i % size == size - 1 || i / size == 0 || i / size == size - 1;
            if (Double.isNaN(ground[i]) || way[i] >= FAR && !edge) continue;
            // The height matters as much as the distance. Without it, two chunks each take the other one for a low way out.
            rim[i] = drain[i] ? ground[i] - DRAIN_DEPTH : way[i] < FAR ? Math.max(ground[i], exitRim[i]) : ground[i] + UNKNOWN_BANK;
            open.add(new Step(i, rim[i], way[i]));
        }
        int[] order = new int[ground.length];
        int count = 0;
        while (!open.isEmpty()) {
            int i = open.poll().column;
            if (done[i]) continue;
            done[i] = true;
            order[count++] = i;
            for (int side = 0; side < 4; side++) {
                int x = i % size + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int z = i / size + (side == 2 ? 1 : side == 3 ? -1 : 0);
                int to = x + z * size;
                if (x < 0 || z < 0 || x >= size || z >= size || done[to] || Double.isNaN(ground[to])) continue;
                double over = Math.max(ground[to], rim[i]);
                if (over >= rim[to]) continue;
                rim[to] = over;
                next[to] = i;
                way[to] = Math.min(way[i] + 1, FAR);
                open.add(new Step(to, over, way[to]));
            }
        }
        while (count-- > 0) {
            int i = order[count];
            double over = Math.min(water[i], ground[i] + water[i] - rim[i]);
            if (next[i] < 0 || over <= 0) continue;
            water[i] -= over;
            // On its way to a river elsewhere it counts as gone. Handed on, it could go back and forth between two chunks after the river is built over.
            boolean gone = next[next[i]] < 0 && way[next[i]] < FAR;
            if (!gone) water[next[i]] += over;
        }
    }

    private void run(int x, int z) {
        int from = x + z * size;
        int to = -1;
        double lowest = level(from);
        if (x > 0 && level(from - 1) < lowest) lowest = level(to = from - 1);
        if (x < size - 1 && level(from + 1) < lowest) lowest = level(to = from + 1);
        if (z > 0 && level(from - size) < lowest) lowest = level(to = from - size);
        if (z < size - 1 && level(from + size) < lowest) lowest = level(to = from + size);
        if (to < 0) return;
        double moved = Math.min(water[from], (level(from) - lowest) / 2);
        water[from] -= moved;
        water[to] += moved;
    }

    private double level(int i) {
        return drain[i] ? ground[i] - DRAIN_DEPTH : ground[i] + water[i];
    }
}
