package dev.aeolian.body;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.Climate;
import dev.aeolian.core.Wind;
import dev.aeolian.core.WorldState;
import dev.aeolian.earlygame.FellingGameTests;
import dev.aeolian.gametest.TestPlayer;
import dev.aeolian.mixin.FoodDataAccessor;
import dev.aeolian.snow.Blizzard;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;

/** How fast players cool down and what helps. The weather of the day doesn't matter here, only the distance to the point where it gets too cold. */
public final class WarmthGameTests {
    public static final Map<String, Consumer<GameTestHelper>> TESTS = new LinkedHashMap<>();

    static {
        TESTS.put("cold_creeps_up_and_hurts", helper -> onLitPlate(helper, WarmthGameTests::freezing));
        TESTS.put("clothing_shelter_and_dry_skin_keep_warm", helper -> onLitPlate(helper, WarmthGameTests::felt));
        TESTS.put("blizzards_are_twice_as_cold_and_tiring", helper -> onLitPlate(helper, WarmthGameTests::blizzard));
        TESTS.put("leather_can_be_lined_with_wool_once", WarmthGameTests::lining);
    }

    private WarmthGameTests() {}

    private static void onLitPlate(GameTestHelper helper, BiConsumer<GameTestHelper, BlockPos> test) {
        FellingGameTests.onPlate(helper, (h, foot) -> whenDaylightIs(h, foot, 15, () -> test.accept(h, foot)));
    }

    /** Light is worked out on another thread, and test servers don't wait for it. */
    private static void whenDaylightIs(GameTestHelper helper, BlockPos foot, int light, Runnable then) {
        helper.startSequence().thenWaitUntil(() -> helper.assertValueEqual(helper.getLevel().getBrightness(LightLayer.SKY, foot.above()), light, "daylight")).thenExecute(then);
    }

    private static TestPlayer player(GameTestHelper helper, BlockPos foot) {
        TestPlayer player = new TestPlayer(helper);
        player.snapTo(foot.getX() + 0.5, foot.getY(), foot.getZ() + 0.5);
        return player;
    }

    /** Makes it too cold here by this many degrees for the time of the test. */
    private static void tooCold(TestPlayer player, double degrees, Runnable test) {
        var start = AeolianConfig.preset().coldStart;
        double usual = start.get();
        start.set(Math.clamp(Warmth.felt(player) + degrees, -100, 100));
        try {
            test.run();
        } finally {
            start.set(usual);
        }
    }

    private static int secondsUntil(TestPlayer player, double chill) {
        double before = Warmth.chill(player);
        for (int second = 0; second < 10000; second++) {
            if (before < chill ? Warmth.chill(player) >= chill : Warmth.chill(player) <= chill) return second;
            player.tickCount += 20;
            Warmth.tick(player);
        }
        return -1;
    }

    private static void near(GameTestHelper helper, double actual, double expected, String what) {
        helper.assertTrue(Math.abs(actual - expected) <= 0.02 * Math.abs(expected) + 1e-6, what + " should be about " + expected + ", not " + actual);
    }

    private static void freezing(GameTestHelper helper, BlockPos foot) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        TestPlayer player = player(helper, foot);
        tooCold(player, 10, () -> {
            near(helper, secondsUntil(player, 0.5), preset.coldMinutes.get() * 30, "seconds until half frozen at 10 degrees below");
            helper.assertValueEqual(player.messages, List.of("aeolian.cold.starts"), "the only warning");
            helper.assertValueEqual(player.damage, 0F, "damage before frozen");
        });
        tooCold(player, 20, () -> near(helper, secondsUntil(player, 1), preset.coldMinutes.get() * 15, "seconds for the other half at 20 degrees below"));
        tooCold(player, 5, () -> {
            player.damage = 0;
            for (int second = 0; second < 40; second++) {
                player.tickCount += 20;
                Warmth.tick(player);
            }
            near(helper, player.damage, 40.0 / preset.coldDamageSeconds.get() * preset.coldDamage.get(), "damage in 40 seconds");
            helper.assertValueEqual(player.heals(), 0F, "health a frozen player gets back, or eating well would hide the damage");
            helper.getLevel().setBlockAndUpdate(foot.offset(2, 0, 1), Blocks.CAMPFIRE.defaultBlockState());
            near(helper, secondsUntil(player, 0), preset.warmUpSeconds.get(), "seconds to warm up at a fire, however cold it is");
            helper.assertTrue(player.heals() > 0, "warm players heal");
        });
        helper.getLevel().setBlockAndUpdate(foot.offset(2, 0, 1), Blocks.TORCH.defaultBlockState());
        tooCold(player, 100, () -> helper.assertTrue(secondsUntil(player, 1) > 0, "a torch is no fire to warm yourself at"));
        tooCold(player, -1, () -> near(helper, secondsUntil(player, 0), 3 * preset.warmUpSeconds.get(), "seconds to warm up where it is just warm enough"));
        helper.succeed();
    }

    private static void felt(GameTestHelper helper, BlockPos foot) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        ServerLevel level = helper.getLevel();
        TestPlayer player = player(helper, foot);
        double air = Climate.temperature(level, foot).total();
        near(helper, Warmth.felt(player) - air, 0, "difference to the air in the open");
        Map<EquipmentSlot, Item> clothes = Map.of(EquipmentSlot.HEAD, Items.LEATHER_HELMET, EquipmentSlot.CHEST, Items.LEATHER_CHESTPLATE, EquipmentSlot.LEGS, Items.LEATHER_LEGGINGS, EquipmentSlot.FEET, Items.LEATHER_BOOTS);
        clothes.forEach((slot, item) -> player.setItemSlot(slot, new ItemStack(item)));
        near(helper, Warmth.felt(player) - air, 4 * preset.clothingWarmth.get(), "warmth of leather");
        clothes.keySet().forEach(slot -> player.getItemBySlot(slot).set(Warmth.LINED.get(), Unit.INSTANCE));
        near(helper, Warmth.felt(player) - air, 4 * (preset.clothingWarmth.get() + preset.liningWarmth.get()), "warmth of lined leather");
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        near(helper, Warmth.felt(player) - air, 3 * (preset.clothingWarmth.get() + preset.liningWarmth.get()), "warmth with an iron chestplate");
        clothes.keySet().forEach(slot -> player.setItemSlot(slot, ItemStack.EMPTY));
        for (BlockPos pos : BlockPos.betweenClosed(foot.offset(-9, 0, -9), foot.offset(9, 4, 9))) {
            if (Math.abs(pos.getX() - foot.getX()) == 9 || Math.abs(pos.getZ() - foot.getZ()) == 9 || pos.getY() == foot.getY() + 4) level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        }
        whenDaylightIs(helper, foot, 0, () -> {
            double now = Climate.temperature(level, foot).total();
            near(helper, Warmth.felt(player) - now, preset.shelterWarmth.get(), "warmth in a closed room");
            helper.succeed();
        });
    }

    private static void blizzard(GameTestHelper helper, BlockPos foot) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        ServerLevel level = helper.getLevel();
        WorldState state = WorldState.get(level.getServer());
        TestPlayer player = player(helper, foot);
        double cooling = preset.coolingPer100Blocks.get();
        try {
            AeolianConfig.toggle(Part.SNOW).set(true);
            preset.coolingPer100Blocks.set(20.0);
            level.setRainLevel(1);
            state.fixWind(level, new Wind(90, preset.blizzardWind.get() - 0.1));
            Blizzard.showWind(level);
            helper.assertFalse(Blizzard.isAt(level, foot), "snowfall in a light wind is no blizzard");
            state.fixWind(level, new Wind(90, preset.blizzardWind.get() + 0.1));
            Blizzard.showWind(level);
            helper.assertTrue(Blizzard.isAt(level, foot), "snowfall in strong wind is a blizzard");
            level.setBlockAndUpdate(foot.above(5), Blocks.STONE.defaultBlockState());
            helper.assertTrue(!Blizzard.isAt(level, foot) && Blizzard.blows(level, foot), "below a roof it only blows outside");
            level.setBlockAndUpdate(foot.above(5), Blocks.AIR.defaultBlockState());

            // Not yet cold, to look at hunger alone.
            tooCold(player, -1, () -> {
                Warmth.tick(player);
                float before = ((FoodDataAccessor) player.getFoodData()).aeolian$exhaustion();
                player.causeFoodExhaustion(1);
                Warmth.tick(player);
                near(helper, ((FoodDataAccessor) player.getFoodData()).aeolian$exhaustion() - before, preset.blizzardHunger.get(), "exhaustion in a blizzard");
            });
            tooCold(player, 10, () -> near(helper, secondsUntil(player, 1), preset.coldMinutes.get() * 60 / preset.blizzardCold.get(), "seconds until frozen in a blizzard"));
        } finally {
            preset.coolingPer100Blocks.set(cooling);
            level.setRainLevel(0);
            state.fixWind(level, null);
            Blizzard.showWind(level);
            AeolianConfig.toggle(Part.SNOW).set(false);
        }
        helper.succeed();
    }

    private static ItemStack craft(GameTestHelper helper, ItemStack... items) {
        CraftingInput input = CraftingInput.of(items.length, 1, List.of(items));
        return helper.getLevel().recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, helper.getLevel()).map(recipe -> recipe.value().assemble(input)).orElse(ItemStack.EMPTY);
    }

    private static void lining(GameTestHelper helper) {
        for (Item item : new Item[] {Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS}) {
            ItemStack worn = new ItemStack(item);
            worn.setDamageValue(7);
            ItemStack lined = craft(helper, worn, new ItemStack(Items.BLACK_WOOL));
            helper.assertTrue(lined.is(item) && lined.has(Warmth.LINED.get()) && lined.getDamageValue() == 7, "lined " + item + " with the same wear, not " + lined + " " + lined.get(DataComponents.DAMAGE));
            helper.assertTrue(craft(helper, lined, new ItemStack(Items.WHITE_WOOL)).isEmpty(), "a second lining would only waste wool");
        }
        helper.succeed();
    }
}
