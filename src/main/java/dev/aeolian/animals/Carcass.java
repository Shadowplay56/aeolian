package dev.aeolian.animals;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.Climate;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.core.WorldState;
import dev.aeolian.earlygame.EarlyGame;
import dev.aeolian.earlygame.Iron;
import dev.aeolian.food.Food;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.IEntityWithComplexSpawn;
import org.jspecify.annotations.Nullable;

/**
 * A dead animal. It lies on the ground, hangs on a hook, follows on a rope or sits on somebody's back. On a back it moves by itself
 * to where its carrier is, so when the carrier dies, leaves or changes the dimension, it simply stays behind.
 */
public final class Carcass extends Entity implements Leashable, IEntityWithComplexSpawn {
    private static final EntityDataAccessor<Integer> CUTS = SynchedEntityData.defineId(Carcass.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CARRIER = SynchedEntityData.defineId(Carcass.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> HANGING = SynchedEntityData.defineId(Carcass.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> SPOILT = SynchedEntityData.defineId(Carcass.class, EntityDataSerializers.BOOLEAN);
    private static final int NOBODY = -1;
    private static final int CUT_TICKS = 10;
    /** How long the animal takes to fall over. */
    public static final int FALL_TICKS = 12;
    private static final EntityDimensions HANGING_SIZE = EntityDimensions.fixed(0.9F, 1.6F);
    /** From the hook down to the lowest point. */
    private static final double HANGS_DOWN = 1.3;
    private static final Identifier CARRYING = Aeolian.id("carrying");
    private static final Identifier DRAGGING = Aeolian.id("dragging");
    /** What doesn't matter for the looks of an animal. */
    private static final List<String> FORGET = List.of("UUID", "Pos", "Motion", "Rotation", "Health", "HurtTime", "DeathTime", "Fire", "Brain", "attributes", "active_effects",
            "equipment", "drop_chances", "Inventory", "Items", "Passengers", "leash", "NeoForgeData", "neoforge:attachments", "CustomName", "HandDropChances");

    private EntityType<?> animal = EntityType.COW;
    private CompoundTag looks = new CompoundTag();
    /** Clients draw this. */
    private @Nullable LivingEntity body;
    private @Nullable BlockPos hook;
    private Leashable.@Nullable LeashData leash;
    /** How many warm days it has been lying around, up to this calendar day. */
    double age;
    private double day = Double.NaN;
    /** Seconds a wolf has been chewing on this piece. */
    private int chewed;
    private final InterpolationHandler interpolation = new InterpolationHandler(this, 3);

    public Carcass(EntityType<? extends Carcass> type, Level level) {
        super(type, level);
    }

    static Carcass of(ServerLevel level, LivingEntity dead) {
        Carcass carcass = new Carcass(Animals.CARCASS.get(), level);
        TagValueOutput looks = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        dead.saveWithoutId(looks);
        carcass.looks = looks.buildResult();
        FORGET.forEach(carcass.looks::remove);
        carcass.animal = dead.getType();
        carcass.refreshDimensions();
        carcass.snapTo(dead.position(), dead.yBodyRot, 0);
        carcass.setDeltaMovement(dead.getDeltaMovement());
        return carcass;
    }

    // --- what it is

    public int cuts() {
        return entityData.get(CUTS);
    }

    public boolean isHanging() {
        return entityData.get(HANGING);
    }

    public boolean isSpoilt() {
        return entityData.get(SPOILT);
    }

    public EntityType<?> animal() {
        return animal;
    }

    public @Nullable Entity carrier() {
        return entityData.get(CARRIER) == NOBODY ? null : level().getEntity(entityData.get(CARRIER));
    }

    private boolean isCarried() {
        return entityData.get(CARRIER) != NOBODY;
    }

    /** The animal as it was, only for clients. */
    public @Nullable LivingEntity body() {
        if (body == null) {
            body = EntityType.create(animal, TagValueInput.create(ProblemReporter.DISCARDING, registryAccess(), looks), level(), EntitySpawnReason.LOAD)
                    .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast).orElse(null);
        }
        return body;
    }

    /** Wolves can only reach what lies on the ground. */
    boolean isWithinReachOfWolves() {
        return !isRemoved() && !isHanging() && !isCarried();
    }

    private Item meat() {
        return animal.builtInRegistryHolder().is(Animals.PORK) ? Items.PORKCHOP : animal.builtInRegistryHolder().is(Animals.MUTTON) ? Items.MUTTON : Items.BEEF;
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        if (entityData != null && isHanging()) return HANGING_SIZE;
        return animal == null ? super.getDimensions(pose) : EntityDimensions.fixed(Math.min(1.4F, animal.getHeight()), Math.min(1, animal.getWidth()) * 0.8F);
    }

    // --- moving

    @Override
    public void tick() {
        super.tick();
        if (level() instanceof ServerLevel level) {
            if (tickCount % 20 == 0) getOlder(level, WorldState.get(level.getServer()).calendarDay());
            if (!isRemoved()) move(level);
        } else {
            Entity carrier = carrier();
            if (carrier != null) setPos(onBack(carrier));
            else interpolation.interpolate();
            if (isSpoilt() && random.nextInt(4) == 0) level().addParticle(ParticleTypes.MYCELIUM, getRandomX(0.8), getY() + random.nextDouble() * getBbHeight() + 0.2, getRandomZ(0.8), 0, 0, 0);
        }
    }

    private static Vec3 onBack(Entity carrier) {
        return carrier.position().add(0, carrier.getBbHeight() * 0.6, 0);
    }

    private void move(ServerLevel level) {
        if (isCarried()) {
            Entity carrier = carrier();
            if (carrier != null && carrier.isAlive() && !carrier.isSpectator()) {
                setPos(onBack(carrier));
                setDeltaMovement(Vec3.ZERO);
                resetFallDistance();
                return;
            }
            entityData.set(CARRIER, NOBODY);
        }
        if (isHanging()) {
            if (hook != null && level.getBlockState(hook).is(Animals.HOOKS)) return;
            unhook();
        }
        applyGravity();
        if (isInWater()) setDeltaMovement(getDeltaMovement().multiply(0.9, 0.8, 0.9).add(0, 0.07, 0));
        move(MoverType.SELF, getDeltaMovement());
        applyEffectsFromBlocks();
        double drag = onGround() ? 0.55 : 0.98;
        setDeltaMovement(getDeltaMovement().multiply(drag, 0.98, drag));
    }

    @Override
    protected double getDefaultGravity() {
        return 0.04;
    }

    @Override
    public float maxUpStep() {
        return 1;
    }

    @Override
    public InterpolationHandler getInterpolation() {
        return interpolation;
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> data) {
        super.onSyncedDataUpdated(data);
        if (HANGING.equals(data)) refreshDimensions();
    }

    // --- on the back, on a rope, on a hook

    static @Nullable Carcass carriedBy(ServerPlayer player) {
        for (Carcass carcass : player.level().getEntitiesOfClass(Carcass.class, player.getBoundingBox().inflate(4))) if (carcass.entityData.get(CARRIER) == player.getId()) return carcass;
        return null;
    }

    static @Nullable Carcass draggedBy(ServerPlayer player) {
        for (Leashable leashed : Leashable.leashableLeashedTo(player)) if (leashed instanceof Carcass carcass) return carcass;
        return null;
    }

    /** The slower walk is known to the client too, so that is what it looks at. */
    public static boolean isCarrying(Player player) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        return speed != null && speed.hasModifier(CARRYING);
    }

    static void updateBurden(ServerPlayer player) {
        burden(player, CARRYING, carriedBy(player) != null, AeolianConfig.preset().carrySpeed.get());
        burden(player, DRAGGING, draggedBy(player) != null, AeolianConfig.preset().dragSpeed.get());
    }

    private static void burden(ServerPlayer player, Identifier kind, boolean on, double factor) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed.hasModifier(kind) == on) return;
        if (on) speed.addTransientModifier(new AttributeModifier(kind, factor - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        else speed.removeModifier(kind);
    }

    private void lift(ServerPlayer player) {
        if (carriedBy(player) != null) {
            Animals.say(player, "aeolian.carcass.one_is_enough");
            return;
        }
        if (isLeashed()) dropLeash();
        unhook();
        entityData.set(CARRIER, player.getId());
        setPos(onBack(player));
        player.setSprinting(false);
        updateBurden(player);
        playSound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1, 0.7F);
        Animals.say(player, "aeolian.carcass.carried");
    }

    void putDown(BlockHitResult hit) {
        Entity carrier = carrier();
        entityData.set(CARRIER, NOBODY);
        Vec3 at = hit.getDirection() == Direction.UP ? hit.getLocation() : Vec3.atBottomCenterOf(hit.getBlockPos().relative(hit.getDirection()));
        setPos(at);
        if (carrier != null) setYRot(carrier.getYRot() + 90);
        playSound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1, 0.5F);
        if (carrier instanceof ServerPlayer player) updateBurden(player);
    }

    private void tie(ServerPlayer player, ItemStack rope) {
        if (getLeashHolder() == player) {
            dropLeash();
            return;
        }
        if (isLeashed()) dropLeash();
        rope.consume(1, player);
        setLeashedTo(player, true);
        playSound(SoundEvents.LEAD_TIED);
    }

    /** Hangs it up below the hook at this place. */
    void hangOn(BlockPos hook, ServerPlayer player) {
        if (isLeashed()) dropLeash();
        entityData.set(CARRIER, NOBODY);
        this.hook = hook;
        entityData.set(HANGING, true);
        refreshDimensions();
        setDeltaMovement(Vec3.ZERO);
        snapTo(hook.getX() + 0.5, hook.getY() - HANGS_DOWN, hook.getZ() + 0.5, player.getYRot(), 0);
        updateBurden(player);
        playSound(SoundEvents.CHAIN_PLACE, 1, 0.8F);
        EarlyGame.award(player, "hook");
    }

    boolean hangsOn(BlockPos pos) {
        return pos.equals(hook);
    }

    private void unhook() {
        hook = null;
        if (!isHanging()) return;
        entityData.set(HANGING, false);
        refreshDimensions();
    }

    // --- using it

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer server) use(server, player.getItemInHand(hand));
        return InteractionResult.SUCCESS;
    }

    private void use(ServerPlayer player, ItemStack held) {
        boolean blade = held.is(EarlyGame.KNIVES) || held.is(Iron.CLEAVERS);
        if (held.isEmpty()) lift(player);
        else if (blade && isHanging()) cut(player, held);
        else if (held.is(EarlyGame.ROPE) && !isHanging()) tie(player, held);
        else Animals.say(player, isHanging() ? "aeolian.carcass.needs_blade" : blade ? "aeolian.carcass.needs_hook" : "aeolian.carcass.how");
    }

    /** The part of a yield that comes off with this cut, so that all cuts together give the yield. */
    private static int share(int cut, int cuts, double yield) {
        return (int) (yield * (cut + 1) / cuts + 1e-6) - (int) (yield * cut / cuts + 1e-6);
    }

    private void cut(ServerPlayer player, ItemStack blade) {
        if (player.getCooldowns().isOnCooldown(blade)) return;
        ServerLevel level = player.level();
        AeolianConfig.Preset preset = AeolianConfig.preset();
        boolean cleaver = blade.is(Iron.CLEAVERS);
        int cut = cuts();
        int cuts = preset.carcassCuts.get();
        player.getCooldowns().addCooldown(blade, CUT_TICKS);
        blade.hurtAndBreak(1, player, InteractionHand.MAIN_HAND);
        drop(level, isSpoilt() ? Food.SPOILED_FOOD : meat(), share(cut, cuts, preset.carcassMeat.get() * (cleaver ? 1 : preset.knifeShare.get())));
        if (cleaver) {
            if (!isSpoilt() && Animals.leavesHide(animal)) drop(level, Animals.RAW_HIDE, share(cut, cuts, preset.carcassHides.get()));
            drop(level, Items.BONE, share(cut, cuts, preset.carcassBones.get()));
        }
        stain(level, cut == 0);
        playSound(SoundEvents.HONEY_BLOCK_BREAK, 1, 0.7F + random.nextFloat() * 0.2F);
        if (cleaver) EarlyGame.award(player, "butcher");
        if (cut + 1 < cuts) {
            entityData.set(CUTS, cut + 1);
            return;
        }
        if (hook != null && level.getBlockState(hook).is(Animals.ROPE_HOOK) && random.nextDouble() < preset.hookBreakChance.get()) level.destroyBlock(hook, false);
        discard();
    }

    private void drop(ServerLevel level, ItemLike item, int count) {
        if (count == 0) return;
        ItemStack stack = Food.aged(new ItemStack(item, count), WorldState.get(level.getServer()).calendarDay(), (int) age);
        ItemEntity dropped = new ItemEntity(level, getX(), getY() + 0.2, getZ(), stack, 0, 0, 0);
        dropped.setDefaultPickUpDelay();
        level.addFreshEntity(dropped);
    }

    /** Without a grate, every cut leaves a mark on the floor below or beside it. */
    private void stain(ServerLevel level, boolean first) {
        BlockPos.MutableBlockPos pos = blockPosition().mutable();
        for (int depth = 0; depth < 4 && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty(); depth++) pos.move(Direction.DOWN);
        if (level.getBlockState(pos).is(Animals.GRATES)) return;
        BlockPos spot = first ? pos.above() : pos.offset(random.nextInt(3) - 1, 1, random.nextInt(3) - 1);
        BlockState stain = Animals.STAIN.get().defaultBlockState();
        if (!level.getBlockState(spot).isAir() || !stain.canSurvive(level, spot)) return;
        level.setBlock(spot, stain, Block.UPDATE_ALL);
        PlacedBlocks.clear(level, spot);
    }

    // --- time and wolves

    void getOlder(ServerLevel level, double today) {
        double days = Double.isNaN(day) ? 0 : Math.max(0, today - day);
        AeolianConfig.Preset preset = AeolianConfig.preset();
        if (days > 0) {
            double warm = Climate.daysAbove(level, blockPosition(), day, today, preset.coolBelow.get());
            age += warm + (days - warm) * preset.coolFactor.get();
        }
        day = today;
        double keeps = preset.carcassDays.get();
        entityData.set(SPOILT, age >= keeps);
        if (age < 2 * keeps) return;
        drop(level, Items.BONE, preset.carcassBones.get());
        if (isLeashed()) dropLeash();
        discard();
    }

    /** A wolf calls this once a second. */
    void chew(ServerLevel level) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        playSound(SoundEvents.GENERIC_EAT.value(), 0.6F, 0.8F + random.nextFloat() * 0.3F);
        if (++chewed * preset.carcassCuts.get() < preset.wolfMealSeconds.get()) return;
        chewed = 0;
        entityData.set(CUTS, cuts() + 1);
        if (cuts() < preset.carcassCuts.get()) return;
        drop(level, Items.BONE, 1);
        if (isLeashed()) dropLeash();
        discard();
    }

    // --- what every entity needs

    @Override
    public Leashable.@Nullable LeashData getLeashData() {
        return leash;
    }

    @Override
    public void setLeashData(Leashable.@Nullable LeashData leash) {
        this.leash = leash;
    }

    @Override
    public double leashElasticDistance() {
        return 3;
    }

    /** The game always drops a lead, and this one was only a rope. */
    @Override
    public @Nullable ItemEntity spawnAtLocation(ServerLevel level, ItemLike item) {
        return super.spawnAtLocation(level, item == Items.LEAD ? EarlyGame.ROPE : item);
    }

    @Override
    public boolean isPickable() {
        return !isRemoved() && !isCarried();
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        return false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder data) {
        data.define(CUTS, 0);
        data.define(CARRIER, NOBODY);
        data.define(HANGING, false);
        data.define(SPOILT, false);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        animal = input.read("Animal", BuiltInRegistries.ENTITY_TYPE.byNameCodec()).orElse(EntityType.COW);
        looks = input.read("Looks", CompoundTag.CODEC).orElseGet(CompoundTag::new);
        entityData.set(CUTS, input.getIntOr("Cuts", 0));
        age = input.getDoubleOr("Age", 0);
        day = input.getDoubleOr("Day", Double.NaN);
        hook = input.read("Hook", BlockPos.CODEC).orElse(null);
        entityData.set(HANGING, hook != null);
        readLeashData(input);
        tickCount = FALL_TICKS;
        refreshDimensions();
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        output.store("Animal", BuiltInRegistries.ENTITY_TYPE.byNameCodec(), animal);
        output.store("Looks", CompoundTag.CODEC, looks);
        output.putInt("Cuts", cuts());
        output.putDouble("Age", age);
        if (!Double.isNaN(day)) output.putDouble("Day", day);
        output.storeNullable("Hook", BlockPos.CODEC, hook);
        writeLeashData(output, leash);
    }

    @Override
    public void writeSpawnData(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(BuiltInRegistries.ENTITY_TYPE.getId(animal));
        buffer.writeNbt(looks);
        buffer.writeVarInt(tickCount);
    }

    @Override
    public void readSpawnData(RegistryFriendlyByteBuf buffer) {
        animal = BuiltInRegistries.ENTITY_TYPE.byId(buffer.readVarInt());
        CompoundTag sent = buffer.readNbt();
        looks = sent == null ? new CompoundTag() : sent;
        tickCount = buffer.readVarInt();
        refreshDimensions();
    }
}
