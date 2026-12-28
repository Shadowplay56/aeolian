package dev.aeolian.core;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Arrays;
import java.util.stream.IntStream;

/** Remembers for each column of a chunk when its sand last moved, on the wind's clock. Plants only regrow where sand lies still. Burnt land uses the same on the calendar. */
public final class SandAge {
    static final MapCodec<SandAge> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT_STREAM.fieldOf("last_moved").forGetter(age -> Arrays.stream(age.lastMoved)),
            Codec.DOUBLE.fieldOf("regrown_until").forGetter(age -> age.regrownUntil)
    ).apply(i, SandAge::new));

    private static final int NEVER = Integer.MIN_VALUE;

    private final int[] lastMoved = new int[256];
    /** The time up to which plants have regrown here. */
    public double regrownUntil;

    SandAge() {
        Arrays.fill(lastMoved, NEVER);
        regrownUntil = Double.NaN;
    }

    private SandAge(IntStream saved, double regrownUntil) {
        this();
        int[] days = saved.toArray();
        System.arraycopy(days, 0, lastMoved, 0, Math.min(days.length, lastMoved.length));
        this.regrownUntil = regrownUntil;
    }

    private static int index(int x, int z) {
        return (z & 15) << 4 | x & 15;
    }

    public void moved(int x, int z, double windDay) {
        lastMoved[index(x, z)] = (int) Math.floor(windDay);
    }

    /** Chunks are saved more often than the clock, so after a crash they can be ahead of it. Then the sand moved just now. */
    public void notAfter(double windDay) {
        int day = (int) Math.floor(windDay);
        for (int i = 0; i < lastMoved.length; i++) lastMoved[i] = Math.min(lastMoved[i], day);
    }

    /** Days since the sand here last moved. */
    public double stillDays(int x, int z, double windDay) {
        int day = lastMoved[index(x, z)];
        return day == NEVER ? Double.POSITIVE_INFINITY : windDay - day;
    }
}
