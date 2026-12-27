package dev.aeolian.gametest;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;

/** A survival player who goes through the same code as a real one, but only notes damage. */
public final class TestPlayer extends FakePlayer {
    public float damage;

    public TestPlayer(GameTestHelper helper) {
        super(helper.getLevel(), new GameProfile(UUID.randomUUID(), "tester"));
        setGameMode(GameType.SURVIVAL);
        snapTo(helper.absolutePos(new BlockPos(2, 2, 2)).getCenter());
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        damage += amount;
        return true;
    }

    public TestPlayer hold(ItemLike item, int count) {
        getInventory().clearContent();
        setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item, count));
        return this;
    }

    public TestPlayer hold(ItemLike item) {
        return hold(item, 1);
    }

    public InteractionResult click(BlockPos pos, Direction side) {
        return gameMode.useItemOn(this, level(), getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(pos.getCenter().relative(side, 0.5), side, pos, false));
    }

    public InteractionResult click(BlockPos pos) {
        return click(pos, Direction.UP);
    }

    public int count(ItemLike item) {
        return getInventory().countItem(item.asItem());
    }

    public boolean has(Item item) {
        return count(item) > 0;
    }
}
