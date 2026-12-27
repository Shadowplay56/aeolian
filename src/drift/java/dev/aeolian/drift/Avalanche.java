package dev.aeolian.drift;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Snow that has come loose on a slope. With each wave it runs on by one column, always downhill, and takes along the loose snow it
 * meets. On flat ground it runs out of speed, and whatever is heaped up too steeply slides to the sides.
 *
 * <p>All snow stays in the field while it moves, so an avalanche that is cut short loses nothing.
 */
public final class Avalanche {
    /**
     * @param start only snow at least this deep, in layers, comes loose
     * @param packed the lowest layers, which stay
     * @param runOut how many columns it runs on over flat ground at most
     * @param slab most columns that come loose at the start
     * @param largest once it has touched this many columns, it comes to rest wherever it is
     */
    public record Limits(int start, int packed, int runOut, int slab, int largest) {}

    /** @param run columns it would still get on flat ground. At 0 it only slides apart */
    public record Moving(int x, int z, double run, double dx, double dz) {}

    private static final int LAYERS_PER_BLOCK = 8;
    /** A slope this steep keeps snow running at the same speed. Steeper ones make it faster. */
    private static final double FRICTION = 0.5;
    /** Snow comes loose where the ground falls by at least this much per column, */
    private static final double STEEP = 0.7;
    /** measured over this many columns. */
    private static final int SLOPE_LENGTH = 4;
    private static final double FIRST_PUSH = 3;
    /** How much it prefers to run straight on, in blocks of height. */
    private static final double INERTIA = 0.5;
    /** Heaps with a higher step than this slide apart. */
    private static final int MAX_STEP = 2;
    private static final int[][] SIDES = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {-1, -1}, {1, -1}};
    private static final int STRAIGHT_SIDES = 4;

    private final Limits limits;
    private Map<Long, Moving> moving = new LinkedHashMap<>();
    private Map<Long, Moving> next = new LinkedHashMap<>();
    private Deque<Moving> wave = new ArrayDeque<>();
    private final Set<Long> touched = new HashSet<>();

    private Avalanche(Limits limits) {
        this.limits = limits;
    }

    /** Whether the snow here is deep and steep enough to come loose. */
    public static boolean canStart(DriftField field, int x, int z, int layers) {
        if (field.ground(x, z) != DriftField.Ground.OPEN || field.depth(x, z) < layers) return false;
        for (int[] side : SIDES) {
            int farX = x + SLOPE_LENGTH * side[0];
            int farZ = z + SLOPE_LENGTH * side[1];
            if (field.surface(farX, farZ) == DriftField.UNKNOWN) continue;
            if (ground(field, x, z) - ground(field, farX, farZ) >= STEEP * SLOPE_LENGTH * length(side) * LAYERS_PER_BLOCK) return true;
        }
        return false;
    }

    /** Snow comes loose here, and with it the deep snow around it on the same slope. */
    public static Avalanche start(DriftField field, int x, int z, Limits limits) {
        Avalanche avalanche = new Avalanche(limits);
        Deque<Moving> open = new ArrayDeque<>(List.of(new Moving(x, z, FIRST_PUSH, 0, 0)));
        avalanche.moving.put(key(x, z), open.peek());
        while (!open.isEmpty()) {
            Moving from = open.poll();
            for (int[] side : SIDES) {
                Moving to = new Moving(from.x + side[0], from.z + side[1], FIRST_PUSH, 0, 0);
                if (avalanche.moving.size() >= limits.slab || avalanche.moving.containsKey(key(to.x, to.z)) || !canStart(field, to.x, to.z, limits.start)) continue;
                avalanche.moving.put(key(to.x, to.z), to);
                open.add(to);
            }
        }
        avalanche.touched.addAll(avalanche.moving.keySet());
        return avalanche;
    }

    public boolean isOver() {
        return moving.isEmpty() && wave.isEmpty();
    }

    /** The columns where snow is moving right now, between two waves. */
    public List<Moving> moving() {
        return new ArrayList<>(moving.values());
    }

    /** Moves the snow of up to this many columns. Returns true when the wave is through and everything has moved on once. */
    public boolean step(DriftField field, int columns) {
        if (wave.isEmpty()) {
            // The lowest first, so that the snow behind it finds room.
            List<Moving> order = new ArrayList<>(moving.values());
            Map<Moving, Integer> height = new LinkedHashMap<>();
            for (Moving snow : order) height.put(snow, field.surface(snow.x, snow.z));
            order.sort(Comparator.comparing(height::get));
            wave.addAll(order);
        }
        for (int i = 0; i < columns && !wave.isEmpty(); i++) {
            Moving snow = wave.poll();
            if (field.ground(snow.x, snow.z) != DriftField.Ground.OPEN) continue;
            if (snow.run > 0 && touched.size() < limits.largest) run(field, snow);
            else spread(field, snow);
        }
        if (!wave.isEmpty()) return false;
        moving = next;
        next = new LinkedHashMap<>();
        return true;
    }

    private void run(DriftField field, Moving snow) {
        int layers = field.depth(snow.x, snow.z) - limits.packed;
        boolean moved = false;
        for (int tried = 0; layers > 0; ) {
            int best = -1;
            double most = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < SIDES.length; i++) {
                if ((tried & 1 << i) != 0) continue;
                double ahead = (SIDES[i][0] * snow.dx + SIDES[i][1] * snow.dz) / length(SIDES[i]);
                int down = drop(field, snow.x, snow.z, snow.x + SIDES[i][0], snow.z + SIDES[i][1]);
                // It never turns back.
                if (down <= 0 || ahead < 0) continue;
                double pull = down / (LAYERS_PER_BLOCK * length(SIDES[i])) + INERTIA * ahead;
                if (pull > most) {
                    most = pull;
                    best = i;
                }
            }
            if (best < 0) break;
            tried |= 1 << best;
            int toX = snow.x + SIDES[best][0];
            int toZ = snow.z + SIDES[best][1];
            double distance = length(SIDES[best]);
            double fall = (ground(field, snow.x, snow.z) - ground(field, toX, toZ)) / (double) LAYERS_PER_BLOCK;
            int went = field.move(snow.x, snow.z, toX, toZ, layers);
            if (went == 0) continue;
            moved = true;
            layers -= went;
            double run = Math.clamp(snow.run + fall / FRICTION - distance, 0, limits.runOut);
            go(new Moving(toX, toZ, run, SIDES[best][0] / distance, SIDES[best][1] / distance));
        }
        if (moved) wakeNeighbours(snow.x, snow.z);
        // What found no room waits for the snow ahead to move on, but not forever.
        if (layers > 0) go(new Moving(snow.x, snow.z, moved ? snow.run - 1 : 0, snow.dx, snow.dz));
    }

    /** Two layers more than next door slide down there. */
    private void spread(DriftField field, Moving snow) {
        int most = MAX_STEP;
        int[] to = null;
        for (int i = 0; i < STRAIGHT_SIDES; i++) {
            int toX = snow.x + SIDES[i][0];
            int toZ = snow.z + SIDES[i][1];
            int step = Math.min(field.depth(snow.x, snow.z) - field.depth(toX, toZ), drop(field, snow.x, snow.z, toX, toZ));
            if (step > most) {
                most = step;
                to = new int[] {toX, toZ};
            }
        }
        if (to == null || field.move(snow.x, snow.z, to[0], to[1], most / 2) == 0) return;
        go(new Moving(snow.x, snow.z, 0, 0, 0));
        go(new Moving(to[0], to[1], 0, 0, 0));
        wakeNeighbours(snow.x, snow.z);
    }

    /** Snow that came to rest here before may slide into the gap. Snow that never moved stays, as the edge of the slab. */
    private void wakeNeighbours(int x, int z) {
        for (int i = 0; i < STRAIGHT_SIDES; i++) {
            Moving beside = new Moving(x + SIDES[i][0], z + SIDES[i][1], 0, 0, 0);
            if (touched.contains(key(beside.x, beside.z))) go(beside);
        }
    }

    private void go(Moving snow) {
        touched.add(key(snow.x, snow.z));
        next.merge(key(snow.x, snow.z), snow, (a, b) -> a.run >= b.run ? a : b);
    }

    /** How much lower the surface next door is, or 0 if no snow can go there. */
    private static int drop(DriftField field, int x, int z, int toX, int toZ) {
        return field.ground(toX, toZ) == DriftField.Ground.OPEN ? field.surface(x, z) - field.surface(toX, toZ) : 0;
    }

    private static int ground(DriftField field, int x, int z) {
        return field.surface(x, z) - field.depth(x, z);
    }

    private static double length(int[] side) {
        return Math.hypot(side[0], side[1]);
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }
}
