package dev.aeolian.food;

import dev.aeolian.body.Thirst;
import dev.aeolian.animals.Animals;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.WorldState;
import dev.aeolian.earlygame.FellingGameTests;
import dev.aeolian.gametest.TestPlayer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.neoforged.neoforge.event.EventHooks;

public final class FoodGameTests {
    public static final Map<String, Consumer<GameTestHelper>> TESTS = new LinkedHashMap<>();
    private static final double SUMMER = 30;

    static {
        TESTS.put("food_spoils_on_its_date", FoodGameTests::dates);
        TESTS.put("dried_and_other_food_keeps", FoodGameTests::keeps);
        TESTS.put("food_of_different_days_stacks", FoodGameTests::stacking);
        TESTS.put("spoiled_food_makes_ill_and_compost", FoodGameTests::spoiled);
        TESTS.put("a_snow_cellar_keeps_food_longer", helper -> FellingGameTests.onPlate(helper, FoodGameTests::cellar));
        TESTS.put("loot_and_furnaces_are_left_alone", helper -> FellingGameTests.onPlate(helper, FoodGameTests::leftAlone));
        TESTS.put("drying_racks_dry_and_smoke", helper -> FellingGameTests.onPlate(helper, FoodGameTests::rack));
    }

    private FoodGameTests() {}

    private static ItemStack fresh(Item item, int count, double day) {
        return Food.age(new ItemStack(item, count), day, 0);
    }

    /** The first tenth of a day on which this is spoiled. */
    private static double spoilsAfter(Item item, double day) {
        ItemStack stack = fresh(item, 5, day);
        for (int tenth = 0; tenth < 1000; tenth++) {
            ItemStack now = Food.age(stack, day + tenth / 10.0, 0);
            if (now != stack) return now.is(Food.SPOILED_FOOD) && now.getCount() == 5 ? tenth / 10.0 : -1;
        }
        return Double.POSITIVE_INFINITY;
    }

    private static void between(GameTestHelper helper, double actual, double least, double most, String what) {
        helper.assertTrue(actual >= least && actual <= most, what + " should be between " + least + " and " + most + ", not " + actual);
    }

    private static void dates(GameTestHelper helper) {
        AeolianConfig.Preset preset = AeolianConfig.preset();
        for (double day : new double[] {0, 10.2, 10.7, 95.9, 200}) {
            for (Item item : new Item[] {Items.BEEF, Items.COD, Items.CHICKEN}) between(helper, spoilsAfter(item, day), preset.rawDays.get() - 0.5, preset.rawDays.get() + 0.6, "days for " + item + " of day " + day);
            for (Item item : new Item[] {Items.COOKED_BEEF, Items.BREAD, Items.SWEET_BERRIES, Items.MELON_SLICE}) between(helper, spoilsAfter(item, day), preset.cookedDays.get() - 0.5, preset.cookedDays.get() + 0.6, "days for " + item + " of day " + day);
            for (Item item : new Item[] {Items.APPLE, Items.POTATO}) between(helper, spoilsAfter(item, day), preset.cropDays.get() - 2.5, preset.cropDays.get() + 2.6, "days for " + item + " of day " + day);
        }
        ItemStack beef = fresh(Items.BEEF, 1, 50);
        Food.age(beef, 5, 0);
        helper.assertTrue(Food.daysLeft(beef, 5) <= preset.rawDays.get(), "turning back the calendar must not make food keep for " + Food.daysLeft(beef, 5) + " days");
        AeolianConfig.toggle(Part.FOOD).set(false);
        try {
            helper.assertTrue(Food.age(beef, 500, 0) == beef && Food.daysLeft(beef, 500) == -1, "with the module off nothing spoils");
        } finally {
            AeolianConfig.toggle(Part.FOOD).set(true);
        }
        helper.succeed();
    }

    private static void keeps(GameTestHelper helper) {
        for (Item item : new Item[] {Food.DRIED_MEAT.get(), Food.DRIED_FISH.get(), Food.DRIED_FRUIT.get(), Food.SMOKED_MEAT.get(), Food.SMOKED_FISH.get(), Food.SPOILED_FOOD.get(),
                Items.GOLDEN_APPLE, Items.GOLDEN_CARROT, Items.COOKIE, Items.DRIED_KELP, Items.HONEY_BOTTLE, Items.ROTTEN_FLESH, Items.WHEAT, Items.MUSHROOM_STEW, Items.IRON_INGOT}) {
            helper.assertValueEqual(spoilsAfter(item, 3), Double.POSITIVE_INFINITY, "days until " + item + " spoils");
            helper.assertTrue(ItemStack.isSameItemSameComponents(fresh(item, 1, 3), new ItemStack(item)), item + " needs no date");
        }
        helper.succeed();
    }

    private static void drop(GameTestHelper helper, TestPlayer player, ItemStack stack) {
        ItemEntity entity = new ItemEntity(helper.getLevel(), player.getX(), player.getY(), player.getZ(), stack);
        entity.setNoPickUpDelay();
        entity.playerTouch(player);
        helper.assertTrue(entity.getItem().isEmpty() || entity.isRemoved(), "the player should pick up everything");
    }

    private static void stacking(GameTestHelper helper) {
        double today = WorldState.get(helper.getLevel().getServer()).calendarDay();
        TestPlayer player = new TestPlayer(helper);
        player.getInventory().clearContent();
        // As if it were two days old.
        player.getInventory().setItem(4, fresh(Items.BEEF, 30, today - 2));
        int old = Food.daysLeft(player.getInventory().getItem(4), today);
        drop(helper, player, new ItemStack(Items.BEEF, 10));
        helper.assertValueEqual(player.getInventory().getItem(4).getCount(), 40, "beef in one stack");
        int mixed = Food.daysLeft(player.getInventory().getItem(4), today);
        helper.assertTrue(mixed >= old && mixed < AeolianConfig.preset().rawDays.get(), "30 old and 10 fresh pieces keep " + mixed + " days, the old ones " + old);
        drop(helper, player, new ItemStack(Items.BEEF, 30));
        helper.assertValueEqual(player.count(Items.BEEF), 70, "beef altogether");
        drop(helper, player, new ItemStack(Items.BREAD, 3));
        helper.assertTrue(player.count(Items.BREAD) == 3 && player.getInventory().getItem(4).is(Items.BEEF), "bread doesn't mix with beef");

        // The same by clicking one stack onto the other.
        player.getInventory().clearContent();
        player.getInventory().setItem(9, fresh(Items.APPLE, 10, today - 12));
        InventoryMenu menu = player.inventoryMenu;
        menu.setCarried(fresh(Items.APPLE, 5, today));
        menu.clicked(9, 0, ContainerInput.PICKUP, player);
        ItemStack apples = player.getInventory().getItem(9);
        helper.assertTrue(apples.getCount() == 15 && menu.getCarried().isEmpty(), "apples in one stack after a click: " + apples + ", in the hand " + menu.getCarried());
        between(helper, Food.daysLeft(apples, today), 13, 19, "days for a mix of 10 older and 5 fresh apples");
        // Different things still swap.
        menu.setCarried(fresh(Items.BREAD, 5, today));
        menu.clicked(9, 0, ContainerInput.PICKUP, player);
        helper.assertTrue(player.getInventory().getItem(9).is(Items.BREAD) && menu.getCarried().is(Items.APPLE), "bread and apples should swap");
        helper.succeed();
    }

    private static void spoiled(GameTestHelper helper) {
        TestPlayer player = new TestPlayer(helper);
        ItemStack food = Food.SPOILED_FOOD.toStack(2);
        EventHooks.onItemUseFinish(player, food, 0, food);
        helper.assertTrue(player.hasEffect(Thirst.STOMACH_ILLNESS), "spoiled food should make you ill");
        helper.assertTrue(ComposterBlock.getValue(food) > 0, "spoiled food should be good for the composter");
        player.getInventory().clearContent();
        player.getInventory().setItem(3, new ItemStack(Items.BREAD, 7));
        double today = WorldState.get(helper.getLevel().getServer()).calendarDay();
        Food.ageAll(player.getInventory(), today, 0);
        Food.ageAll(player.getInventory(), today + 100, 0);
        helper.assertValueEqual(player.count(Food.SPOILED_FOOD), 7, "spoiled food in the inventory");
        helper.succeed();
    }

    private static Container chest(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
        return (Container) level.getBlockEntity(pos);
    }

    private static void visit(ServerLevel level, BlockPos pos, double from, double to) {
        FoodStorage storage = new FoodStorage(level, level.getChunkAt(pos), from, to);
        while (!storage.step()) {}
    }

    /** Days until the beef in this chest is spoiled, with a visit every {@code step} days. */
    private static double spoilsAfter(ServerLevel level, BlockPos pos, double start, double step) {
        Container chest = (Container) level.getBlockEntity(pos);
        chest.clearContent();
        chest.setItem(0, new ItemStack(Items.BEEF, 8));
        visit(level, pos, start, start);
        for (double day = start; day < start + 60; day += step) {
            visit(level, pos, day, day + step);
            if (chest.getItem(0).is(Food.SPOILED_FOOD)) return day + step - start;
        }
        return Double.POSITIVE_INFINITY;
    }

    private static void cellar(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        BlockPos plain = foot.offset(3, 0, 3);
        BlockPos cellar = foot.offset(8, 0, 8);
        chest(level, plain);
        chest(level, cellar);
        level.setBlockAndUpdate(cellar.north(), Blocks.SNOW_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(cellar.east(), Blocks.ICE.defaultBlockState());
        level.setBlockAndUpdate(cellar.below(), Blocks.PACKED_ICE.defaultBlockState());
        BlockPos open = foot.offset(-8, 0, 8);
        level.setBlockAndUpdate(open.north(), Blocks.SNOW_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(open.east(), Blocks.SNOW_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(open.south(), Blocks.SNOW_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(cellar.above(4), Blocks.STONE.defaultBlockState());
        // Light is worked out on another thread.
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(level.canSeeSky(open.above()) && !level.canSeeSky(cellar.above()), "waiting for light"))
                .thenExecute(() -> checkCellar(helper, plain, cellar, open));
    }

    private static void checkCellar(GameTestHelper helper, BlockPos plain, BlockPos cellar, BlockPos open) {
        ServerLevel level = helper.getLevel();
        AeolianConfig.Preset preset = AeolianConfig.preset();
        helper.assertFalse(FoodStorage.isCellar(level, open), "without a roof it is no cellar");
        helper.assertTrue(FoodStorage.isCellar(level, cellar), "snow, ice and a roof make a cellar");
        helper.assertFalse(FoodStorage.isCellar(level, plain), "an ordinary chest is no cellar");
        double raw = preset.rawDays.get();
        for (double step : new double[] {0.043, 0.5, 7}) {
            between(helper, spoilsAfter(level, plain, SUMMER, step), raw - 0.6, raw + 0.6 + step, "days in a chest in summer, visited every " + step);
            between(helper, spoilsAfter(level, cellar, SUMMER, step), raw / preset.coolFactor.get() - 5, raw / preset.coolFactor.get() + 5 + step, "days in a snow cellar in summer, visited every " + step);
        }
        between(helper, spoilsAfter(level, plain, 75, 0.043), raw / preset.coolFactor.get() - 5, raw / preset.coolFactor.get() + 5, "days in any chest in winter");
        level.setBlockAndUpdate(cellar.east(), Blocks.STONE.defaultBlockState());
        helper.assertFalse(FoodStorage.isCellar(level, cellar), "two cold sides are not enough");
        helper.succeed();
    }

    private static void leftAlone(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        BlockPos loot = foot.offset(3, 0, 3);
        chest(level, loot);
        RandomizableContainerBlockEntity chest = (RandomizableContainerBlockEntity) level.getBlockEntity(loot);
        chest.setLootTable(BuiltInLootTables.VILLAGE_PLAINS_HOUSE, 5);
        BlockPos oven = foot.offset(5, 0, 5);
        level.setBlockAndUpdate(oven, Blocks.FURNACE.defaultBlockState());
        Container furnace = (Container) level.getBlockEntity(oven);
        furnace.setItem(2, new ItemStack(Items.COOKED_BEEF, 3));
        visit(level, foot, SUMMER, SUMMER + 90);
        helper.assertTrue(chest.getLootTable() != null, "a chest nobody has opened must keep its loot");
        helper.assertTrue(ItemStack.matches(furnace.getItem(2), new ItemStack(Items.COOKED_BEEF, 3)), "food in a furnace should have no date, or the next piece wouldn't stack");
        helper.succeed();
    }

    private static void rack(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        AeolianConfig.Preset preset = AeolianConfig.preset();
        double dryAbove = preset.dryAbove.get();
        BlockPos pos = foot.offset(4, 2, 4);
        level.setBlockAndUpdate(pos, Food.DRYING_RACK.get().defaultBlockState());
        TestPlayer player = new TestPlayer(helper).hold(Items.BEEF, 3);
        player.snapTo(pos.getX() + 0.5, foot.getY(), pos.getZ() - 1.5);
        DryingRackBlockEntity rack = (DryingRackBlockEntity) level.getBlockEntity(pos);
        for (int i = 0; i < 2; i++) player.click(pos, Direction.NORTH);
        player.hold(Items.COD).click(pos, Direction.NORTH);
        player.hold(Items.APPLE, 2);
        player.click(pos, Direction.NORTH);
        helper.assertTrue(!rack.item(3).isEmpty() && player.count(Items.APPLE) == 1, "two pieces of beef, a cod and an apple should hang there");
        player.hold(Items.STICK).click(pos, Direction.NORTH);
        helper.assertTrue(player.has(Items.APPLE), "a click with something else takes the last piece down");
        player.hold(Items.APPLE).click(pos, Direction.NORTH);
        try {
            double day = 40;
            rack.dry(level, day);
            preset.dryAbove.set(100.0);
            for (int i = 0; i < 200; i++) rack.dry(level, day += 0.02);
            helper.assertTrue(rack.item(0).is(Items.BEEF), "nothing dries in the cold");
            preset.dryAbove.set(-100.0);
            double start = day;
            while (rack.item(0).is(Items.BEEF) && day < start + 10) rack.dry(level, day += 0.02);
            between(helper, day - start, preset.dryDays.get() - 0.05, preset.dryDays.get() + 0.05, "days to dry");
            helper.assertTrue(rack.item(0).is(Food.DRIED_MEAT) && rack.item(1).is(Food.DRIED_MEAT) && rack.item(2).is(Food.DRIED_FISH) && rack.item(3).is(Food.DRIED_FRUIT), "dried beef, fish and apple");
            helper.assertValueEqual(player.hold(Items.STICK).click(pos, Direction.NORTH).consumesAction() && player.has(Food.DRIED_MEAT.get()), true, "a click takes dried meat down");
            player.hold(Animals.RAW_HIDE).click(pos, Direction.NORTH);
            helper.assertTrue(rack.item(0).is(Animals.RAW_HIDE), "a raw hide should hang there");
            for (start = day; day < start + preset.dryDays.get() + 0.05; ) rack.dry(level, day += 0.02);
            helper.assertTrue(rack.takeDown().is(Items.LEATHER), "a raw hide should dry to leather");

            // Over a campfire, in the cold. A long absence counts for nothing there.
            preset.dryAbove.set(100.0);
            level.setBlockAndUpdate(pos.below(2), Blocks.CAMPFIRE.defaultBlockState());
            player.hold(Items.BEEF).click(pos, Direction.NORTH);
            rack.dry(level, day += 5);
            helper.assertTrue(rack.item(0).is(Items.BEEF), "a fire doesn't smoke while nobody is there");
            start = day;
            while (rack.item(0).is(Items.BEEF) && day < start + 10) rack.dry(level, day += 0.005);
            between(helper, day - start, preset.smokeDays.get() - 0.02, preset.smokeDays.get() + 0.02, "days to smoke");
            helper.assertTrue(rack.item(0).is(Food.SMOKED_MEAT), "smoked beef, not " + rack.item(0));
            level.setBlockAndUpdate(pos.below(2), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
            helper.assertValueEqual(rack.weather(level), DryingRackBlockEntity.Weather.NOT_DRY, "a cold campfire doesn't smoke");

            // Away for weeks.
            preset.dryAbove.set(dryAbove);
            player.hold(Items.SALMON);
            rack.takeDown();
            player.click(pos, Direction.NORTH);
            rack.dry(level, 78);
            rack.dry(level, 88);
            helper.assertTrue(java.util.stream.IntStream.range(0, 4).anyMatch(slot -> rack.item(slot).is(Items.SALMON)), "nothing dries in ten winter days");
            rack.dry(level, 96 + 40);
            helper.assertTrue(java.util.stream.IntStream.range(0, 4).noneMatch(slot -> rack.item(slot).is(Items.SALMON)), "but it does in spring");
        } finally {
            preset.dryAbove.set(dryAbove);
        }
        level.destroyBlock(pos, true);
        helper.runAfterDelay(2, () -> {
            var drops = level.getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(3)).stream().map(ItemEntity::getItem).toList();
            helper.assertTrue(drops.stream().anyMatch(stack -> stack.is(Food.DRYING_RACK_ITEM)) && drops.stream().anyMatch(stack -> stack.is(Food.DRIED_FISH)), "a broken rack drops itself and what hung on it, not " + drops);
            helper.succeed();
        });
    }
}
