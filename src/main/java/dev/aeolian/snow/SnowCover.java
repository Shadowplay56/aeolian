package dev.aeolian.snow;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.IntStream;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * Where fallen snow begins in each column of a chunk, and which plant is below it. Only this snow drifts and melts. All other
 * snow blocks, such as those of an igloo or a mountain top, are ground like stone.
 */
final class SnowCover {
    static final int NONE = Integer.MIN_VALUE;
    static final MapCodec<SnowCover> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT_STREAM.fieldOf("base").forGetter(cover -> IntStream.of(cover.base)),
            Codec.unboundedMap(Codec.STRING.xmap(Integer::valueOf, String::valueOf), BlockState.CODEC).fieldOf("plants").forGetter(cover -> cover.plants)
    ).apply(i, SnowCover::new));

    private final int[] base;
    private final Map<Integer, BlockState> plants;

    SnowCover() {
        this(IntStream.empty(), Map.of());
    }

    private SnowCover(IntStream base, Map<Integer, BlockState> plants) {
        int[] saved = base.toArray();
        this.base = Arrays.copyOf(saved, 256);
        if (saved.length < 256) Arrays.fill(this.base, saved.length, 256, NONE);
        this.plants = new HashMap<>(plants);
    }

    boolean isEmpty() {
        return IntStream.of(base).allMatch(y -> y == NONE);
    }

    private static int index(int x, int z) {
        return (z & 15) << 4 | x & 15;
    }

    /** The first block of snow above the ground, or {@link #NONE}. */
    int base(int x, int z) {
        return base[index(x, z)];
    }

    void begin(int x, int z, int y, @Nullable BlockState plant) {
        base[index(x, z)] = y;
        if (plant == null) plants.remove(index(x, z));
        else plants.put(index(x, z), plant);
    }

    /** Forgets the column. Returns the plant that was below the snow. */
    @Nullable BlockState end(int x, int z) {
        base[index(x, z)] = NONE;
        return plants.remove(index(x, z));
    }
}
