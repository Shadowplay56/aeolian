package dev.aeolian.core;

import com.mojang.serialization.Codec;
import dev.aeolian.Aeolian;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Everything Aeolian saves inside a chunk. */
public final class ChunkData {
    public static final DeferredRegister<AttachmentType<?>> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Aeolian.MOD_ID);

    /** The {@link WorldState#calendarDay()} up to which this chunk follows the seasons. */
    public static final Supplier<AttachmentType<Double>> LAST_DAY = TYPES.register("last_day",
            () -> AttachmentType.builder(() -> 0.0).serialize(Codec.DOUBLE.fieldOf("day")).build());

    public static final Supplier<AttachmentType<PlacedBlocks.Marks>> PLACED = TYPES.register("placed",
            () -> AttachmentType.builder(PlacedBlocks.Marks::new).serialize(PlacedBlocks.Marks.CODEC, marks -> !marks.isEmpty()).build());

    public static final Supplier<AttachmentType<DriftedSand>> DRIFTED = TYPES.register("drifted",
            () -> AttachmentType.builder(DriftedSand::new).serialize(DriftedSand.CODEC, sand -> !sand.isEmpty()).build());

    public static final Supplier<AttachmentType<SandAge>> SAND_AGE = TYPES.register("sand_age",
            () -> AttachmentType.builder(SandAge::new).serialize(SandAge.CODEC).build());

    /** Chances to move that the wind still owes this chunk's sand, see {@link dev.aeolian.wind.Dunes}. */
    public static final Supplier<AttachmentType<Double>> SAND_DEBT = TYPES.register("sand_debt",
            () -> AttachmentType.builder(() -> 0.0).serialize(Codec.DOUBLE.fieldOf("polls")).build());

    /** Water of natural ponds that has dried up and comes back, see {@link dev.aeolian.water.Ponds}. */
    public static final Supplier<AttachmentType<PlacedBlocks.Marks>> DRIED = TYPES.register("dried",
            () -> AttachmentType.builder(PlacedBlocks.Marks::new).serialize(PlacedBlocks.Marks.CODEC, marks -> !marks.isEmpty()).build());

    /** Water that somebody poured, and what it has filled. */
    public static final Supplier<AttachmentType<PlacedBlocks.Marks>> POURED = TYPES.register("poured",
            () -> AttachmentType.builder(PlacedBlocks.Marks::new).serialize(PlacedBlocks.Marks.CODEC, marks -> !marks.isEmpty()).build());

    /** Days of rain on dirt that players placed, by block, see {@link dev.aeolian.water.Mud}. */
    public static final Supplier<AttachmentType<Map<Long, Double>>> SOFTENED = TYPES.register("softened",
            () -> AttachmentType.<Map<Long, Double>>builder(() -> new HashMap<>()).serialize(
                    Codec.unboundedMap(Codec.STRING.xmap(Long::valueOf, String::valueOf), Codec.DOUBLE).<Map<Long, Double>>xmap(HashMap::new, map -> map).fieldOf("days"), map -> !map.isEmpty()).build());

    /** The calendar day on which the grass of each column last burned, see {@link dev.aeolian.fire.BurntLand}. */
    public static final Supplier<AttachmentType<SandAge>> BURNT = TYPES.register("burnt",
            () -> AttachmentType.builder(SandAge::new).serialize(SandAge.CODEC).build());

    private ChunkData() {}
}
