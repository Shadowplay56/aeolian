package dev.aeolian.core;

import com.mojang.serialization.Codec;
import dev.aeolian.Aeolian;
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

    private ChunkData() {}
}
