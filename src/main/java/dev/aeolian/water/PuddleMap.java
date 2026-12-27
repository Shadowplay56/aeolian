package dev.aeolian.water;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Arrays;
import java.util.BitSet;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

/** How much water stands on each column of a chunk, and which of its paths have turned to mud. */
final class PuddleMap {
    private static final double PRECISION = 256;
    static final MapCodec<PuddleMap> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT_STREAM.fieldOf("water").forGetter(map -> Arrays.stream(map.water).mapToInt(water -> (int) Math.round(water * PRECISION))),
            Codec.LONG_STREAM.fieldOf("muddy_paths").forGetter(map -> LongStream.of(map.muddyPaths.toLongArray()))
    ).apply(i, PuddleMap::new));

    private final double[] water;
    private final BitSet muddyPaths;
    /** Columns from here to a river, see {@link WaterFlow#way}. Not saved, because every visit finds out again. */
    private final int[] way = new int[256];
    private final double[] rim = new double[256];

    PuddleMap() {
        this(IntStream.empty(), LongStream.empty());
    }

    private PuddleMap(IntStream water, LongStream muddyPaths) {
        this.water = Arrays.copyOf(water.mapToDouble(amount -> amount / PRECISION).toArray(), 256);
        this.muddyPaths = BitSet.valueOf(muddyPaths.toArray());
        Arrays.fill(way, WaterFlow.FAR);
    }

    private static int index(int x, int z) {
        return (z & 15) << 4 | x & 15;
    }

    boolean isEmpty() {
        return muddyPaths.isEmpty() && Arrays.stream(water).allMatch(amount -> amount == 0);
    }

    double water(int x, int z) {
        return water[index(x, z)];
    }

    void set(int x, int z, double amount) {
        water[index(x, z)] = amount;
    }

    int way(int x, int z) {
        return way[index(x, z)];
    }

    /** How high water must stand here to get to that river. */
    double rim(int x, int z) {
        return rim[index(x, z)];
    }

    void setWay(int x, int z, int columns, double height) {
        way[index(x, z)] = columns;
        rim[index(x, z)] = height;
    }

    boolean isMuddyPath(int x, int z) {
        return muddyPaths.get(index(x, z));
    }

    void setMuddyPath(int x, int z, boolean muddy) {
        muddyPaths.set(index(x, z), muddy);
    }
}
