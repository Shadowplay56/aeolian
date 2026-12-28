package dev.aeolian.water;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.core.WorldState;
import dev.aeolian.earlygame.EarlyGame;
import dev.aeolian.earlygame.FellingGameTests;
import dev.aeolian.gametest.TestPlayer;
import dev.aeolian.seasons.SeasonGameTests;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.commands.FillBiomeCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Ponds, mud and wet wood. Drought and rain are the same for all tests, so each does everything within one tick. */
public final class SummerGameTests {
    public static final Map<String, Consumer<GameTestHelper>> TESTS = new LinkedHashMap<>();
    private static final double VISIT = 0.04;

    static {
        onPlate("ponds_dry_up_from_the_top_and_come_back", SummerGameTests::ponds);
        onPlate("only_small_natural_ponds_dry_up", SummerGameTests::otherWater);
        onPlate("placed_dirt_slumps_in_the_rain_but_not_below_a_roof", SummerGameTests::mud);
        onPlate("showers_far_apart_do_not_add_up", SummerGameTests::showers);
        onPlate("wood_from_the_rain_burns_only_when_dry", SummerGameTests::wetWood);
        onPlate("logs_below_a_canopy_are_dry", SummerGameTests::canopy);
    }

    private SummerGameTests() {}

    private static void onPlate(String name, BiConsumer<GameTestHelper, BlockPos> test) {
        TESTS.put(name, helper -> FellingGameTests.onPlate(helper, (h, foot) -> inSummer(h.getLevel(), foot, Biomes.PLAINS, 0, () -> test.accept(h, foot))));
    }

    /** Runs this with a certain drought on a plate of this biome, and puts the weather back. The plates lie high and cold, so here any warmth is enough. */
    public static void inSummer(ServerLevel level, BlockPos foot, ResourceKey<Biome> biome, double drought, Runnable test) {
        var error = FillBiomeCommand.fill(level, foot.offset(-24, -4, -24), foot.offset(24, 8, 24), level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(biome)).right();
        if (error.isPresent()) throw new IllegalStateException(error.get());
        WorldState state = WorldState.get(level.getServer());
        double before = state.drought();
        var heat = AeolianConfig.preset().droughtHeat;
        double usual = heat.get();
        heat.set(1.0);
        state.setDrought(drought);
        try {
            test.run();
        } finally {
            state.setDrought(before);
            heat.set(usual);
        }
    }

    private static void drought(ServerLevel level, double share) {
        WorldState.get(level.getServer()).setDrought(share);
    }

    private static void set(ServerLevel level, BlockPos pos, Block block) {
        level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE);
    }

    private static void fill(ServerLevel level, BlockPos from, BlockPos to, Block block) {
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) set(level, pos, block);
    }

    private static int count(ServerLevel level, BlockPos from, BlockPos to, Predicate<BlockState> what) {
        int found = 0;
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) if (what.test(level.getBlockState(pos))) found++;
        return found;
    }

    private static int water(ServerLevel level, BlockPos from, BlockPos to) {
        return count(level, from, to, state -> state.getFluidState().isSource());
    }

    private static void visitPonds(ServerLevel level, BlockPos foot) {
        SeasonGameTests.eachChunk(foot, pos -> {
            Ponds visit = new Ponds(level, level.getChunk(pos.x(), pos.z()));
            while (!visit.step()) {}
        });
    }

    /** Four chunks meet at the foot of a plate, so this pond lies in all of them. */
    private static void ponds(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        fill(level, foot.offset(-8, 0, -8), foot.offset(8, 3, 8), Blocks.DIRT);
        BlockPos from = foot.offset(-2, 0, -2);
        BlockPos to = foot.offset(2, 3, 2);
        fill(level, from, to, Blocks.WATER);
        set(level, foot.offset(1, 3, 1), Blocks.SEAGRASS);
        set(level, foot.offset(0, 4, 0), Blocks.LILY_PAD);
        visitPonds(level, foot);
        helper.assertValueEqual(water(level, from, to), 100, "water without drought");
        drought(level, 0.4);
        visitPonds(level, foot);
        helper.assertValueEqual(water(level, from, to), 75, "water after a few dry days");
        helper.assertValueEqual(water(level, from.atY(to.getY()), to), 0, "water in the top layer");
        helper.assertTrue(level.getBlockState(foot.offset(0, 3, 0)).is(Blocks.LILY_PAD) && level.getBlockState(foot.offset(0, 4, 0)).isAir(), "the lily pad should sink with the water");
        drought(level, 1);
        visitPonds(level, foot);
        helper.assertValueEqual(water(level, from, to), 0, "water when it is completely dry");
        drought(level, 0.6);
        visitPonds(level, foot);
        helper.assertValueEqual(water(level, from, to), 50, "water after some rain");
        set(level, foot.offset(2, 3, 2), Blocks.STONE);
        drought(level, 0);
        visitPonds(level, foot);
        helper.assertValueEqual(water(level, from, to), 99, "water when the drought is over, but not where somebody has built");
        helper.assertTrue(level.getBlockState(foot.offset(0, 4, 0)).is(Blocks.LILY_PAD), "the lily pad should float on top again");
        drought(level, 1);
        visitPonds(level, foot);
        AeolianConfig.toggle(Part.WATER).set(false);
        try {
            visitPonds(level, foot);
        } finally {
            AeolianConfig.toggle(Part.WATER).set(true);
        }
        helper.assertValueEqual(water(level, from, to), 99, "water with the module switched off");
        helper.succeed();
    }

    private static void otherWater(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        fill(level, foot.offset(-22, 0, -22), foot.offset(22, 1, 22), Blocks.DIRT);
        BlockPos lake = foot.offset(-20, 1, -20);
        fill(level, lake, lake.offset(8, 0, 8), Blocks.WATER);
        BlockPos field = foot.offset(4, 1, 4);
        fill(level, field, field.offset(2, 0, 2), Blocks.WATER);
        set(level, field.offset(3, 0, 1), Blocks.FARMLAND);
        BlockPos cave = foot.offset(4, 1, -14);
        fill(level, cave, cave.offset(2, 0, 2), Blocks.WATER);
        fill(level, cave.offset(-1, 2, -1), cave.offset(3, 2, 3), Blocks.STONE);
        BlockPos poured = foot.offset(-14, 1, 6);
        fill(level, poured, poured.offset(1, 0, 1), Blocks.AIR);
        for (BlockPos pos : new BlockPos[] {poured, poured.offset(1, 0, 1)}) {
            helper.assertTrue(((BucketItem) Items.WATER_BUCKET).emptyContents(new TestPlayer(helper), level, pos, null, new ItemStack(Items.WATER_BUCKET)), "should pour");
        }
        // Two buckets fill the other two corners by themselves.
        for (int i = 0; i < 4; i++) for (BlockPos pos : BlockPos.betweenClosed(poured, poured.offset(1, 0, 1))) if (!level.getFluidState(pos).isEmpty()) level.getFluidState(pos).tick(level, pos.immutable(), level.getBlockState(pos));
        helper.assertValueEqual(water(level, poured, poured.offset(1, 0, 1)), 4, "water from two buckets");
        BlockPos pond = foot.offset(4, 1, 14);
        fill(level, pond, pond.offset(2, 0, 2), Blocks.WATER);
        drought(level, 1);
        visitPonds(level, foot);
        helper.assertValueEqual(water(level, pond, pond.offset(2, 0, 2)), 0, "water in a natural pond");
        helper.assertValueEqual(water(level, lake, lake.offset(8, 0, 8)), 81, "water in a lake");
        helper.assertValueEqual(water(level, field, field.offset(2, 0, 2)), 9, "water beside a field");
        helper.assertValueEqual(water(level, cave, cave.offset(2, 0, 2)), 9, "water below a roof");
        helper.assertValueEqual(water(level, poured, poured.offset(1, 0, 1)), 4, "water that somebody poured");
        helper.succeed();
    }

    private static void visitMud(ServerLevel level, BlockPos foot, double days, boolean rain) {
        if (rain) level.setRainLevel(1);
        try {
            for (double left = days; left > 1e-9; left -= VISIT) {
                double part = Math.min(VISIT, left);
                SeasonGameTests.eachChunk(foot, pos -> {
                    Mud visit = new Mud(level, level.getChunk(pos.x(), pos.z()), 0, part);
                    while (!visit.step()) {}
                });
            }
        } finally {
            level.setRainLevel(0);
        }
    }

    private static void place(ServerLevel level, BlockPos from, BlockPos to) {
        fill(level, from, to, Blocks.DIRT);
        PlacedBlocks.markAll(level, from, to);
    }

    private static void mud(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        BlockPos wall = foot.offset(-10, 0, 0);
        place(level, wall, wall.offset(4, 2, 0));
        BlockPos hut = foot.offset(4, 0, 0);
        place(level, hut, hut.offset(4, 2, 0));
        fill(level, hut.offset(-1, 3, -1), hut.offset(5, 3, 1), Blocks.OAK_PLANKS);
        BlockPos hill = foot.offset(-10, 0, 10);
        fill(level, hill, hill.offset(4, 2, 0), Blocks.DIRT);
        BlockPos patch = foot.offset(4, -1, 10);
        fill(level, patch.offset(-1, -1, -1), patch.offset(1, -1, 1), Blocks.DIRT);
        place(level, patch, patch);

        visitMud(level, foot, 0.6, true);
        helper.assertValueEqual(count(level, wall, wall.offset(4, 2, 0), state -> state.is(Blocks.MUD)), 15, "blocks of the wall that warn");
        visitMud(level, foot, 0.5, true);
        BlockPos around = wall.offset(-4, 0, -4);
        helper.assertValueEqual(count(level, around, wall.offset(8, 2, 4), state -> state.is(Blocks.MUD)), 15, "blocks of mud, none is lost");
        helper.assertValueEqual(count(level, around.above(2), wall.offset(8, 2, 4), state -> !state.isAir()), 0, "blocks left at the top of the wall");
        helper.assertValueEqual(count(level, hut, hut.offset(4, 2, 0), state -> state.is(Blocks.DIRT)), 15, "blocks below the roof");
        helper.assertValueEqual(count(level, hill, hill.offset(4, 2, 0), state -> state.is(Blocks.DIRT)), 15, "blocks nobody has placed");
        helper.assertTrue(level.getBlockState(patch).is(Blocks.DIRT), "dirt in a hole in the ground should stay");
        visitMud(level, foot, 2, true);
        helper.assertValueEqual(count(level, around, wall.offset(8, 2, 4), state -> state.is(Blocks.MUD)), 15, "what has slumped is ground and stays");
        helper.succeed();
    }

    private static void showers(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        BlockPos to = foot.offset(4, 2, 0);
        place(level, foot, to);
        for (int i = 0; i < 3; i++) {
            visitMud(level, foot, 0.7, true);
            helper.assertValueEqual(count(level, foot, to, state -> state.is(Blocks.MUD)), 15, "muddy blocks after shower " + i);
            visitMud(level, foot, 6, false);
            helper.assertValueEqual(count(level, foot, to, state -> state.is(Blocks.DIRT)), 15, "dry blocks a week later");
        }
        AeolianConfig.toggle(Part.WATER).set(false);
        try {
            visitMud(level, foot, 3, true);
        } finally {
            AeolianConfig.toggle(Part.WATER).set(true);
        }
        helper.assertValueEqual(count(level, foot, to, state -> state.is(Blocks.DIRT)), 15, "blocks with the module switched off");
        helper.succeed();
    }

    private static ItemStack chop(GameTestHelper helper, BlockPos pos) {
        ServerLevel level = helper.getLevel();
        level.destroyBlock(pos, true);
        AABB box = new AABB(pos).inflate(1);
        ItemEntity drop = level.getEntitiesOfClass(ItemEntity.class, box, item -> item.getItem().is(Items.OAK_LOG)).stream().findFirst().orElse(null);
        if (drop == null) throw helper.assertionException("the log should drop");
        drop.discard();
        return drop.getItem();
    }

    private static void wetWood(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        FireBlock fire = (FireBlock) Blocks.FIRE;
        TestPlayer player = new TestPlayer(helper);
        fill(level, foot, foot.offset(2, 0, 0), Blocks.OAK_LOG);
        BlockPos roofed = foot.offset(8, 0, 0);
        set(level, roofed, Blocks.OAK_LOG);
        fill(level, roofed.offset(-1, 2, -1), roofed.offset(1, 2, 1), Blocks.STONE);
        helper.assertTrue(fire.canCatchFire(level, foot, Direction.UP), "a dry log should burn");
        helper.assertFalse(WetWood.isWet(chop(helper, foot.offset(2, 0, 0))), "a log should be dry in dry weather");

        level.setRainLevel(1);
        ItemEntity lying = new ItemEntity(level, foot.getX() + 0.5, foot.getY(), foot.getZ() + 6.5, new ItemStack(Items.OAK_PLANKS, 5));
        ItemEntity sheltered = new ItemEntity(level, roofed.getX() + 1.5, roofed.getY(), roofed.getZ() + 0.5, new ItemStack(Items.OAK_PLANKS, 5));
        try {
            WorldState.get(level.getServer()).followWeather(true);
            for (ItemEntity item : new ItemEntity[] {lying, sheltered}) {
                item.tickCount = 20;
                NeoForge.EVENT_BUS.post(new EntityTickEvent.Post(item));
                helper.assertFalse(WetWood.isWet(item.getItem()), "it should take a while to get wet");
                item.tickCount = 6000;
                NeoForge.EVENT_BUS.post(new EntityTickEvent.Post(item));
            }
        } finally {
            level.setRainLevel(0);
        }
        helper.assertTrue(WetWood.isWet(lying.getItem()) && !WetWood.isWet(sheltered.getItem()), "only what lies in the rain should get wet");
        helper.assertFalse(fire.canCatchFire(level, foot, Direction.UP), "a wet log should not burn");
        helper.assertTrue(fire.canCatchFire(level, roofed, Direction.UP), "a log below a roof should burn");
        helper.assertFalse(WetWood.isWet(chop(helper, roofed)), "and be dry");
        ItemStack log = chop(helper, foot);
        helper.assertTrue(WetWood.isWet(log), "a log from the rain should be wet");
        helper.assertValueEqual(log.getBurnTime(null, level.fuelValues()), 0, "burn time of a wet log");
        double day = WorldState.get(level.getServer()).calendarDay();
        helper.assertTrue(WetWood.minutesLeft(log, day + 0.4) > 0 && WetWood.minutesLeft(log, day + 0.51) == 0, "it should be dry after half a day");

        player.inventoryMenu.getCraftSlots().setItem(0, log.copy());
        ItemStack planks = player.inventoryMenu.getSlot(0).getItem();
        helper.assertTrue(planks.is(Items.OAK_PLANKS) && WetWood.isWet(planks), "planks from a wet log should be wet, not " + planks);
        player.inventoryMenu.getCraftSlots().clearContent();

        BlockPos hearth = foot.offset(0, 0, -6);
        set(level, hearth, EarlyGame.PRIMITIVE_CAMPFIRE.get());
        player.getInventory().setItem(0, log.copyWithCount(3));
        player.getInventory().setSelectedSlot(0);
        player.click(hearth);
        helper.assertTrue(player.messages.contains("aeolian.fire.wet_wood") && player.getInventory().getItem(0).getCount() == 3, "wet wood should not go on the fire: " + player.messages);

        player.getInventory().setItem(1, new ItemStack(Items.OAK_LOG, 10));
        WetWood.dry(player, WetWood.second(day + 0.4));
        helper.assertTrue(WetWood.isWet(player.getInventory().getItem(0)), "still wet");
        int before = WetWood.minutesLeft(player.getInventory().getItem(0), day);
        set(level, player.blockPosition().east(), Blocks.CAMPFIRE);
        for (int i = 0; i < 4; i++) WetWood.dry(player, WetWood.second(day + 0.1));
        set(level, player.blockPosition().east(), Blocks.AIR);
        int after = WetWood.minutesLeft(player.getInventory().getItem(0), day);
        helper.assertTrue(after > 0 && after <= before - 2, "20 seconds at a fire should save over 2 minutes, not go from " + before + " to " + after);
        WetWood.dry(player, WetWood.second(day + 0.6));
        helper.assertTrue(player.getInventory().getItem(0).isEmpty() && player.getInventory().getItem(1).getCount() == 13, "dry logs should go to the other dry logs");
        helper.succeed();
    }

    private static void canopy(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        fill(level, foot.offset(-2, 3, -2), foot.offset(2, 4, 2), Blocks.OAK_LEAVES);
        fill(level, foot, foot.above(4), Blocks.OAK_LOG);
        level.setRainLevel(1);
        try {
            WorldState.get(level.getServer()).followWeather(true);
            for (int y = 0; y < 3; y++) helper.assertFalse(WetWood.isWet(chop(helper, foot.above(y))), "a log below leaves should be dry at height " + y);
            helper.assertTrue(WetWood.isWet(chop(helper, foot.above(4))), "the top of the trunk stands in the rain");
        } finally {
            level.setRainLevel(0);
        }
        helper.succeed();
    }
}
