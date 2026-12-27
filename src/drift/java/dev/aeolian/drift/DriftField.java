package dev.aeolian.drift;

/** The ground as the drift solver sees it: one height per column, with loose material on top of some of them. */
public interface DriftField {
    enum Ground {
        /** Part of the dune field: material lands and moves here. Bare rock, roofs and fences count too. */
        OPEN,
        /**
         * Has a plant on it. It catches everything that comes by, and the wind can't take what is below it. The plant is lost when it
         * is buried, or when the ground beside it is gone and its own ground slides away.
         */
        PLANT,
        /** Outside the dune field, such as grass. Material never lands here, but the foot of a dune can slide onto it. */
        EDGE,
        /** Can't take anything, such as water. Its height still counts. */
        CLOSED,
        /** Not loaded, so nothing is known about it. */
        UNLOADED
    }

    /** The surface height of columns that are not loaded. */
    int UNKNOWN = Integer.MIN_VALUE;

    Ground ground(int x, int z);

    /** Height of the surface, or {@link #UNKNOWN}. For water this is the water level, not the bottom. */
    int surface(int x, int z);

    /** How much loose material lies here. It can slide, and blow away unless a plant holds it. */
    int depth(int x, int z);

    default boolean isLoose(int x, int z) {
        return depth(x, z) > 0;
    }

    /** Takes one loose block off this column. The solver always calls {@link #drop} next. */
    void lift(int x, int z);

    /** Puts the lifted block on this column. Returns false if it can't go there right now; dropping it where it was lifted always works. */
    boolean drop(int x, int z);

    /** Moves this many layers at once. Returns how many found room there. */
    default int move(int fromX, int fromZ, int toX, int toZ, int layers) {
        for (int moved = 0; moved < layers; moved++) {
            lift(fromX, fromZ);
            if (drop(toX, toZ)) continue;
            drop(fromX, fromZ);
            return moved;
        }
        return layers;
    }
}
