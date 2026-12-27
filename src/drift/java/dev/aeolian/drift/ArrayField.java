package dev.aeolian.drift;

import java.util.Arrays;

/** A square piece of ground in plain arrays: for tests, and for fast-forwarding a copy of the world. */
public class ArrayField implements DriftField {
    public final int size;
    /** The time, in any unit. Whoever runs the solver moves it on. */
    public double now;
    /** No column holds more loose material than this. */
    public int deepest = Integer.MAX_VALUE;
    /** The lowest part of each column that doesn't move. */
    public int packed;
    private final int originX;
    private final int originZ;
    private final Ground[] ground;
    private final int[] surface;
    private final int[] depth;
    private final int[] lowest;
    private final double[] lastMoved;
    private int liftedFrom;
    private Ground liftedGround = Ground.OPEN;

    /** Starts out unloaded everywhere. */
    public ArrayField(int originX, int originZ, int size) {
        this.originX = originX;
        this.originZ = originZ;
        this.size = size;
        ground = new Ground[size * size];
        surface = new int[size * size];
        depth = new int[size * size];
        lowest = new int[size * size];
        lastMoved = new double[size * size];
        Arrays.fill(lastMoved, Double.NaN);
        Arrays.fill(ground, Ground.UNLOADED);
        Arrays.fill(surface, UNKNOWN);
    }

    public void set(int x, int z, Ground newGround, int newSurface, int newDepth) {
        int i = index(x, z);
        ground[i] = newGround;
        surface[i] = newSurface;
        depth[i] = newDepth;
        lowest[i] = newSurface;
    }

    /** The {@link #now} at which this column last changed, or NaN if it never did. */
    public double lastMoved(int x, int z) {
        return lastMoved[index(x, z)];
    }

    /** The lowest this column's surface ever was. Everything above has been moved. */
    public int lowest(int x, int z) {
        return lowest[index(x, z)];
    }

    private int index(int x, int z) {
        int dx = x - originX;
        int dz = z - originZ;
        return dx < 0 || dz < 0 || dx >= size || dz >= size ? -1 : dx + dz * size;
    }

    @Override
    public Ground ground(int x, int z) {
        int i = index(x, z);
        return i < 0 ? Ground.UNLOADED : ground[i];
    }

    @Override
    public int surface(int x, int z) {
        int i = index(x, z);
        return i < 0 ? UNKNOWN : surface[i];
    }

    @Override
    public int depth(int x, int z) {
        int i = index(x, z);
        return i < 0 ? 0 : depth[i];
    }

    @Override
    public boolean isLoose(int x, int z) {
        return depth(x, z) > packed;
    }

    @Override
    public void lift(int x, int z) {
        liftedFrom = index(x, z);
        surface[liftedFrom]--;
        depth[liftedFrom]--;
        liftedGround = ground[liftedFrom];
        if (liftedGround == Ground.PLANT) ground[liftedFrom] = Ground.OPEN;
    }

    @Override
    public boolean drop(int x, int z) {
        int i = index(x, z);
        if (i == liftedFrom) {
            ground[i] = liftedGround;
        } else {
            if (depth[i] >= deepest) return false;
            if (ground[i] == Ground.PLANT) ground[i] = Ground.OPEN;
            lowest[liftedFrom] = Math.min(lowest[liftedFrom], surface[liftedFrom]);
            lastMoved[liftedFrom] = now;
            lastMoved[i] = now;
        }
        surface[i]++;
        depth[i]++;
        return true;
    }
}
