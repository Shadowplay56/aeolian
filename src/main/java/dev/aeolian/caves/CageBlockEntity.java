package dev.aeolian.caves;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.component.TypedEntityData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

/** Keeps the bird with everything the game knows about it, such as its name and owner. The item keeps it in the same form. */
public final class CageBlockEntity extends BlockEntity {
    private static final String BIRD = "bird";
    private static final Codec<TypedEntityData<EntityType<?>>> CODEC = TypedEntityData.codec(EntityType.CODEC);

    private @Nullable TypedEntityData<EntityType<?>> bird;
    /** For the client to draw. */
    private @Nullable Entity shown;

    CageBlockEntity(BlockPos pos, BlockState state) {
        super(Caves.CAGE_ENTITY.get(), pos, state);
    }

    boolean isEmpty() {
        return bird == null;
    }

    /** What this creature takes along into a cage. Where it was and who it was in the world stays behind. */
    static TypedEntityData<EntityType<?>> capture(Entity entity) {
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, entity.registryAccess());
        entity.saveWithoutId(output);
        CompoundTag tag = output.buildResult();
        for (String left : new String[] {"UUID", "Pos", "Motion", "fall_distance", "leash", "Passengers"}) tag.remove(left);
        return TypedEntityData.of(entity.getType(), tag);
    }

    private @Nullable Entity create() {
        if (bird == null || level == null) return null;
        Entity entity = bird.type().create(level, EntitySpawnReason.LOAD);
        if (entity == null) return null;
        entity.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), bird.copyTagWithoutId()));
        return entity;
    }

    /** Opens the cage. The bird sits on top of it, or beside it below a ceiling. */
    @Nullable Entity release(BlockPos to) {
        Entity entity = create();
        if (entity == null) return null;
        entity.snapTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 0, 0);
        if (!level.addFreshEntity(entity)) return null;
        bird = null;
        shown = null;
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        return entity;
    }

    public @Nullable Entity shown() {
        if (shown == null) shown = create();
        return shown;
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        bird = input.read(BIRD, CODEC).orElse(null);
        shown = null;
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.storeNullable(BIRD, CODEC, bird);
    }

    @Override
    protected void applyImplicitComponents(DataComponentGetter components) {
        super.applyImplicitComponents(components);
        bird = components.get(DataComponents.ENTITY_DATA);
    }

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        components.set(DataComponents.ENTITY_DATA, bird);
    }

    @Override
    public void removeComponentsFromTag(ValueOutput output) {
        super.removeComponentsFromTag(output);
        output.discard(BIRD);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }
}
