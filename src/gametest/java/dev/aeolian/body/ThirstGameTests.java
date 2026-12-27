package dev.aeolian.body;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.earlygame.EarlyGame;
import dev.aeolian.gametest.TestPlayer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;

public final class ThirstGameTests {
    public static final Map<String, Consumer<GameTestHelper>> TESTS = new LinkedHashMap<>();
    private static final int DAY = 24000;

    static {
        TESTS.put("water_lasts_a_day_and_a_half", ThirstGameTests::drain);
        TESTS.put("an_empty_water_bar_hurts", ThirstGameTests::damage);
        TESTS.put("untreated_water_can_make_you_ill", ThirstGameTests::illness);
        TESTS.put("drinking_from_a_river_needs_a_river", ThirstGameTests::sip);
        TESTS.put("bottles_buckets_and_fruit_quench_thirst", ThirstGameTests::items);
    }

    private ThirstGameTests() {}

    private static int waterAfter(TestPlayer player, int ticks) {
        Thirst.setWater(player, Thirst.FULL);
        for (int i = 0; i < ticks; i += 20) Thirst.tick(player, 20);
        return Thirst.water(player);
    }

    private static void drain(GameTestHelper helper) {
        TestPlayer player = new TestPlayer(helper);
        helper.setBiome(Biomes.TAIGA);
        helper.assertTrue(Thirst.isOn(player), "a survival player should get thirsty");
        helper.assertValueEqual(Thirst.water(player), Thirst.FULL, "water of a new player");
        helper.assertValueEqual(waterAfter(player, DAY * 3 / 4 + 40), 10, "water after three quarters of a day in the cold");
        helper.assertValueEqual(waterAfter(player, DAY * 3 / 2 + 40), 0, "water after a day and a half in the cold");
        helper.setBiome(Biomes.DESERT);
        double drain = Thirst.drain(player);
        helper.assertTrue(drain >= 1 && drain < 4, "heat should drain a little faster, not " + drain + " times");
        helper.assertTrue(drain > 1 == waterAfter(player, DAY) < 20 - 13, "water after a day in the desert at drain " + drain + ": " + Thirst.water(player));

        player.setGameMode(GameType.CREATIVE);
        helper.assertFalse(Thirst.isOn(player), "creative players don't get thirsty");
        player.setGameMode(GameType.SURVIVAL);
        AeolianConfig.toggle(Part.BODY).set(false);
        try {
            helper.assertFalse(Thirst.isOn(player) || Thirst.drink(player, 1, false), "nobody gets thirsty with the module off");
        } finally {
            AeolianConfig.toggle(Part.BODY).set(true);
        }
        helper.succeed();
    }

    private static void damage(GameTestHelper helper) {
        TestPlayer player = new TestPlayer(helper);
        Thirst.setWater(player, 1);
        for (int second = 0; second < 40; second++) {
            player.tickCount += 20;
            Thirst.tick(player, 20);
        }
        helper.assertValueEqual(player.damage, 0F, "damage with water left");
        Thirst.setWater(player, 0);
        for (int second = 0; second < 40; second++) {
            player.tickCount += 20;
            Thirst.tick(player, 20);
        }
        helper.assertValueEqual(player.damage, 40F / AeolianConfig.preset().thirstDamageSeconds.get() * AeolianConfig.preset().thirstDamage.get().floatValue(), "damage after 40 seconds without water");
        helper.assertValueEqual(player.heals(), 0F, "health a player without water gets back, or eating well would hide the damage");
        Thirst.setWater(player, 1);
        helper.assertTrue(player.heals() > 0, "players with water heal");
        helper.succeed();
    }

    private static void illness(GameTestHelper helper) {
        TestPlayer player = new TestPlayer(helper);
        int ill = 0;
        for (int i = 0; i < 1000; i++) {
            Thirst.setWater(player, 5);
            Thirst.drink(player, 1, false);
            helper.assertValueEqual(Thirst.water(player), 5 + AeolianConfig.preset().waterPerDrink.get(), "water after one drink");
            boolean wasIll = player.removeEffect(Thirst.STOMACH_ILLNESS);
            if (wasIll) ill++;
            helper.assertValueEqual(player.messages, java.util.List.of(wasIll ? "aeolian.water.ill" : "aeolian.water.lucky"), "what the player is told");
            player.messages.clear();
            Thirst.setWater(player, 5);
            Thirst.drink(player, 1, true);
            helper.assertFalse(player.hasEffect(Thirst.STOMACH_ILLNESS) || !player.messages.isEmpty(), "clean water is safe");
        }
        helper.assertTrue(ill > 320 && ill < 480, "about 400 of 1000 drinks should make ill, not " + ill);
        double healthy = Thirst.drain(player);
        player.addEffect(new net.minecraft.world.effect.MobEffectInstance(Thirst.STOMACH_ILLNESS, 100));
        helper.assertValueEqual(Thirst.drain(player), healthy * AeolianConfig.preset().illnessDrain.get(), "drain while ill");
        helper.succeed();
    }

    private static void sip(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(3, 2, 3));
        level.setBlockAndUpdate(pos.below(), Blocks.OBSIDIAN.defaultBlockState());
        TestPlayer player = new TestPlayer(helper);
        player.snapTo(pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, 0, 90);
        Thirst.setWater(player, 5);
        Thirst.sip(player);
        helper.assertValueEqual(Thirst.water(player), 5, "water after sipping air");
        level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
        player.hold(Items.STICK);
        Thirst.sip(player);
        helper.assertValueEqual(Thirst.water(player), 5, "water after sipping with a full hand");
        player.hold(Items.AIR);
        Thirst.sip(player);
        Thirst.sip(player);
        helper.assertValueEqual(Thirst.water(player), 11, "water after two sips at once, of which one counts");
        helper.assertTrue(pos.equals(Thirst.lookedAt(player)), "should see the water");
        player.snapTo(pos.getX() + 0.5, pos.getY() + 0.4 - player.getEyeHeight(), pos.getZ() + 0.5, 0, 90);
        player.baseTick();
        helper.assertTrue(Thirst.lookedAt(player) == null, "a diver should click what is behind the water");
        level.removeBlock(pos, false);
        helper.succeed();
    }

    private static void items(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TestPlayer player = new TestPlayer(helper);
        ItemStack clean = PotionContents.createItemStack(Items.POTION, Potions.WATER);
        clean.set(EarlyGame.CLEAN_WATER.get(), Unit.INSTANCE);
        Map<ItemStack, Integer> quench = Map.of(clean, 6, new ItemStack(Items.MELON_SLICE), 2, new ItemStack(Items.BREAD), 0, EarlyGame.CLAY_CLEAN_WATER_BUCKET.toStack(), 18);
        quench.forEach((stack, points) -> {
            Thirst.setWater(player, 1);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
            player.startUsingItem(InteractionHand.MAIN_HAND);
            net.neoforged.neoforge.event.EventHooks.onItemUseFinish(player, stack.copy(), 0, player.getMainHandItem().finishUsingItem(level, player));
            helper.assertValueEqual(Thirst.water(player), 1 + points, "water after " + stack);
            helper.assertFalse(player.hasEffect(Thirst.STOMACH_ILLNESS), stack + " is safe");
        });
        helper.succeed();
    }
}
