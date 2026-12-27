package dev.aeolian.seasons;

import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** The trees that lose their leaves. All others stay green, also those of other mods. */
public enum Tree implements StringRepresentable {
    OAK(Blocks.OAK_LEAVES, 0xFFA232, 0xF0702E),
    BIRCH(Blocks.BIRCH_LEAVES, 0xFFE044, 0xFFC234),
    DARK_OAK(Blocks.DARK_OAK_LEAVES, 0xF0642E, 0xD04A2C),
    /** The leaves of these two have no colour of their own that could be changed. */
    PALE_OAK(Blocks.PALE_OAK_LEAVES, 0xB9B5B0, 0xB9B5B0),
    CHERRY(Blocks.CHERRY_LEAVES, 0xF3B6D3, 0xF3B6D3);

    private static final Map<Block, Tree> BY_LEAVES = new IdentityHashMap<>();

    static {
        for (Tree tree : values()) BY_LEAVES.put(tree.leaves, tree);
    }

    public final Block leaves;
    /** Two autumn colours. Neighbouring trees get different mixtures. */
    public final int autumn;
    public final int lateAutumn;

    Tree(Block leaves, int autumn, int lateAutumn) {
        this.leaves = leaves;
        this.autumn = autumn;
        this.lateAutumn = lateAutumn;
    }

    /** The tree these leaves grew on, or null if they stay as they are. Leaves a player placed are persistent. */
    static @Nullable Tree of(BlockState state) {
        return state.getBlock() instanceof LeavesBlock && !state.getValue(LeavesBlock.PERSISTENT) ? BY_LEAVES.get(state.getBlock()) : null;
    }

    @Override
    public String getSerializedName() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
