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

    /** The {@link WorldState#days()} up to which this chunk has been simulated. */
    public static final Supplier<AttachmentType<Long>> LAST_DAY = TYPES.register("last_day",
            () -> AttachmentType.builder(() -> 0L).serialize(Codec.LONG.fieldOf("day")).build());

    public static final Supplier<AttachmentType<PlacedBlocks.Marks>> PLACED = TYPES.register("placed",
            () -> AttachmentType.builder(PlacedBlocks.Marks::new).serialize(PlacedBlocks.Marks.CODEC, marks -> !marks.isEmpty()).build());

    private ChunkData() {}
}
