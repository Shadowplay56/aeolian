package dev.aeolian.seasons;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/** What a leaf block is in winter. It still counts as leaves, so it holds up its neighbours, decays and falls with the tree. */
public final class BareBranchesBlock extends LeavesBlock {
    static final EnumProperty<Tree> TREE = EnumProperty.create("tree", Tree.class);
    private static final MapCodec<BareBranchesBlock> CODEC = simpleCodec(BareBranchesBlock::new);

    BareBranchesBlock(Properties properties) {
        super(0, properties);
        registerDefaultState(defaultBlockState().setValue(TREE, Tree.OAK));
    }

    static BlockState from(BlockState leaves, Tree tree) {
        return copy(leaves, Seasons.BARE_BRANCHES.get().defaultBlockState().setValue(TREE, tree));
    }

    static BlockState leavesOf(BlockState bare) {
        return copy(bare, bare.getValue(TREE).leaves.defaultBlockState());
    }

    private static BlockState copy(BlockState from, BlockState to) {
        return to.setValue(DISTANCE, from.getValue(DISTANCE)).setValue(WATERLOGGED, from.getValue(WATERLOGGED));
    }

    @Override
    public MapCodec<BareBranchesBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(TREE);
    }

    @Override
    protected void spawnFallingLeavesParticle(Level level, BlockPos pos, RandomSource random) {}

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return 60;
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return 30;
    }

    @Override
    protected ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state, boolean includeData) {
        return new ItemStack(state.getValue(TREE).leaves);
    }
}
