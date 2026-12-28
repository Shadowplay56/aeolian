package dev.aeolian.caves;

import com.mojang.serialization.MapCodec;
import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.parrot.Parrot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Click a chicken or your parrot with an empty cage to take it along. In bad air it passes out long before you do. */
@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class CageBlock extends BaseEntityBlock {
    public static final BooleanProperty FAINTED = BooleanProperty.create("fainted");
    private static final MapCodec<CageBlock> CODEC = simpleCodec(CageBlock::new);
    private static final VoxelShape SHAPE = Block.column(12, 0, 15);
    private static final double HEARD = 16;

    CageBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FAINTED, false));
    }

    @Override
    protected MapCodec<CageBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FAINTED);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CageBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState before, boolean moved) {
        if (!before.is(this)) level.scheduleTick(pos, this, breathTicks());
    }

    private static int breathTicks() {
        return AeolianConfig.preset().birdSeconds.get() * 20;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!(level.getBlockEntity(pos) instanceof CageBlockEntity cage) || cage.isEmpty()) return;
        level.scheduleTick(pos, this, breathTicks());
        boolean faints = Air.isBad(level, pos);
        if (faints == state.getValue(FAINTED)) return;
        level.setBlock(pos, state.setValue(FAINTED, faints), UPDATE_ALL);
        if (!faints) return;
        level.playSound(null, pos, SoundEvents.PARROT_HURT, SoundSource.NEUTRAL, 1, 0.7F);
        level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, 8, 0.2, 0.2, 0.2, 0.01);
        for (ServerPlayer player : level.players()) if (pos.closerToCenterThan(player.position(), HEARD)) player.sendOverlayMessage(Component.translatable("aeolian.air.bird"));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof CageBlockEntity cage) || cage.isEmpty()) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        Direction free = Stream.of(Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.DOWN)
                .filter(side -> level.getBlockState(pos.relative(side)).getCollisionShape(level, pos.relative(side)).isEmpty()).findFirst().orElse(null);
        if (free == null || cage.release(pos.relative(free)) == null) return InteractionResult.FAIL;
        level.setBlock(pos, state.setValue(FAINTED, false), UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.WOODEN_TRAPDOOR_OPEN, SoundSource.BLOCKS, 1, 1.2F);
        return InteractionResult.SUCCESS_SERVER;
    }

    @SubscribeEvent
    static void onInteract(PlayerInteractEvent.EntityInteract event) {
        Player player = event.getEntity();
        ItemStack held = event.getItemStack();
        boolean done;
        if (held.is(Caves.CAGE_ITEM) && event.getTarget() instanceof Mob mob && fits(player, held, mob)) {
            done = true;
            if (player instanceof ServerPlayer) player.setItemInHand(event.getHand(), putIn(held, mob, player));
        } else {
            done = held.isEmpty() && event.getTarget() instanceof Parrot parrot && parrot.hasPose(Pose.SLEEPING) && parrot.isOwnedBy(player)
                    && (!(player instanceof ServerPlayer server) || Air.pickUp(server, parrot));
        }
        if (!done) return;
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    private static boolean fits(Player player, ItemStack cage, LivingEntity bird) {
        return bird.is(Caves.CAGE_BIRDS) && bird.isAlive() && !cage.has(DataComponents.ENTITY_DATA) && !(bird instanceof TamableAnimal pet && pet.isTame() && !pet.isOwnedBy(player));
    }

    private static ItemStack putIn(ItemStack cage, Mob bird, Player player) {
        if (bird.isLeashed()) bird.dropLeash();
        bird.stopRiding();
        if (bird instanceof TamableAnimal pet) pet.setOrderedToSit(false);
        ItemStack full = cage.copyWithCount(1);
        full.set(DataComponents.ENTITY_DATA, CageBlockEntity.capture(bird));
        bird.level().playSound(null, bird.blockPosition(), SoundEvents.WOODEN_TRAPDOOR_CLOSE, SoundSource.PLAYERS, 1, 1.2F);
        bird.discard();
        return ItemUtils.createFilledResult(cage, player, full, false);
    }
}
