package dev.aeolian.drift;

import java.util.Arrays;

/** A square piece of ground in plain arrays: for tests, and for fast-forwarding a copy of the world. */
public final class ArrayField implements DriftField {
    public final int size;
    private final int originX;
    private final int originZ;
    private final Ground[] ground;
    private final int[] surface;
    private final int[] depth;
    /** Each loose block is one of two kinds, one bit each, the top block lowest. shortcut: piles over 64 blocks forget the kinds at their bottom. */
    private final long[] kinds;
    private int liftedFrom;
    private long liftedKind;
    private Ground liftedGround = Ground.OPEN;

    /** Starts out unloaded everywhere. */
    public ArrayField(int originX, int originZ, int size) {
        this.originX = originX;
        this.originZ = originZ;
        this.size = size;
        ground = new Ground[size * size];
        surface = new int[size * size];
        depth = new int[size * size];
        kinds = new long[size * size];
        Arrays.fill(ground, Ground.UNLOADED);
        Arrays.fill(surface, UNKNOWN);
    }

    public void set(int x, int z, Ground newGround, int newSurface, int newDepth) {
        int i = index(x, z);
        ground[i] = newGround;
        surface[i] = newSurface;
        depth[i] = newDepth;
    }

    public long kinds(int x, int z) {
        return kinds[index(x, z)];
    }

    public void setKinds(int x, int z, long newKinds) {
        kinds[index(x, z)] = newKinds;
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
    public boolean isLoose(int x, int z) {
        int i = index(x, z);
        return i >= 0 && depth[i] > 0;
    }

    /** How many loose blocks lie on this column. */
    public int depth(int x, int z) {
        return depth[index(x, z)];
    }

    @Override
    public void lift(int x, int z) {
        liftedFrom = index(x, z);
        surface[liftedFrom]--;
        depth[liftedFrom]--;
        liftedKind = kinds[liftedFrom] & 1;
        kinds[liftedFrom] >>>= 1;
        liftedGround = ground[liftedFrom];
        if (liftedGround == Ground.PLANT) ground[liftedFrom] = Ground.OPEN;
    }

    @Override
    public boolean drop(int x, int z) {
        int i = index(x, z);
        if (i == liftedFrom) ground[i] = liftedGround;
        else if (ground[i] == Ground.PLANT) ground[i] = Ground.OPEN;
        surface[i]++;
        depth[i]++;
        kinds[i] = kinds[i] << 1 | liftedKind;
        return true;
    }
}
