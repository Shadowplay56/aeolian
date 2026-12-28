package dev.aeolian.fire;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.Wind;
import dev.aeolian.core.WorldState;
import dev.aeolian.earlygame.FellingGameTests;
import dev.aeolian.gametest.TestPlayer;
import dev.aeolian.seasons.SeasonGameTests;
import dev.aeolian.water.SummerGameTests;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.gamerules.GameRules;

/** Fires on a meadow. The weather is the same for all tests, so the flames get all their looks within one tick. */
public final class WildfireGameTests {
    public static final Map<String, Consumer<GameTestHelper>> TESTS = new LinkedHashMap<>();
    private static final int SIZE = 22;

    static {
        onMeadow("fire_runs_with_the_wind_and_stops_at_water_and_bare_ground", 1, WildfireGameTests::spreading);
        onMeadow("a_wildfire_ends_when_it_is_big_enough", 1, WildfireGameTests::limits);
        onMeadow("grass_only_burns_when_it_is_dry", 0.4, WildfireGameTests::green);
        onMeadow("crops_grow_faster_on_burnt_ground", 1, WildfireGameTests::growth);
    }

    private interface MeadowTest {
        void run(GameTestHelper helper, ServerLevel level, BlockPos foot);
    }

    private WildfireGameTests() {}

    private static void onMeadow(String name, double drought, MeadowTest test) {
        TESTS.put(name, helper -> FellingGameTests.onPlate(helper, (h, foot) -> SummerGameTests.inSummer(h.getLevel(), foot, Biomes.PLAINS, drought, () -> {
            ServerLevel level = h.getLevel();
            fill(level, foot.offset(-24, -1, -24), foot.offset(24, -1, 24), Blocks.DIRT);
            fill(level, foot.offset(-SIZE, -1, -SIZE), foot.offset(SIZE, -1, SIZE), Blocks.GRASS_BLOCK);
            WorldState state = WorldState.get(level.getServer());
            GameRules rules = level.getGameRules();
            // Nobody is near, and then the game lets no fire spread.
            int radius = rules.get(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER);
            rules.set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, -1, level.getServer());
            state.fixWind(level, new Wind(0, 0.7));
            Wildfire.forget(level);
            try {
                test.run(h, level, foot);
            } finally {
                state.fixWind(level, null);
                rules.set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, radius, level.getServer());
                for (BlockPos fire : fires(level, foot)) level.removeBlock(fire, false);
            }
        })));
    }

    private static void fill(ServerLevel level, BlockPos from, BlockPos to, Block block) {
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE);
    }

    private static List<BlockPos> fires(ServerLevel level, BlockPos foot) {
        List<BlockPos> fires = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(foot.offset(-26, -2, -26), foot.offset(26, 6, 26))) if (level.getBlockState(pos).is(Blocks.FIRE)) fires.add(pos.immutable());
        return fires;
    }

    /** Lets it burn until it is out. */
    private static void burn(GameTestHelper helper, ServerLevel level, BlockPos foot) {
        for (int look = 0; look < 600; look++) {
            List<BlockPos> fires = fires(level, foot);
            if (fires.isEmpty()) return;
            for (BlockPos fire : fires) if (level.getBlockState(fire).is(Blocks.FIRE)) level.getBlockState(fire).tick(level, fire, level.getRandom());
        }
        throw helper.assertionException("the fire should be out by now");
    }

    private static int burnt(ServerLevel level, BlockPos from, BlockPos to) {
        int burnt = 0;
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) if (level.getBlockState(pos).is(BurntLand.SCORCHED_GROUND)) burnt++;
        return burnt;
    }

    private static void spreading(GameTestHelper helper, ServerLevel level, BlockPos foot) {
        Wind wind = WorldState.get(level.getServer()).wind(level);
        BlockPos down = new BlockPos((int) Math.round(wind.dx()), 0, (int) Math.round(wind.dz()));
        BlockPos side = new BlockPos(down.getZ(), 0, down.getX());
        BlockPos ground = foot.below();
        // Water across the way of the fire, a path beside it. Grass grows on both sides of the path, which is wide enough that sparks don't cross it.
        fill(level, at(ground, down, side, 14, -SIZE), at(ground, down, side, 16, SIZE), Blocks.WATER);
        fill(level, at(ground, down, side, -SIZE, 12), at(ground, down, side, 13, 14), Blocks.DIRT_PATH);
        for (BlockPos pos : BlockPos.betweenClosed(foot.offset(-SIZE, 0, -SIZE), foot.offset(SIZE, 0, SIZE))) {
            if (level.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK) && level.getRandom().nextInt(4) == 0) fill(level, pos.immutable(), pos.immutable(), Blocks.SHORT_GRASS);
        }
        int most = 0;
        int with = 0;
        int against = 0;
        // A single flame may go out before it has found anything.
        for (int i = 0; i < 20 && most < 150; i++) {
            Wildfire.ignite(level, at(ground, down, side, 0, i % 7 - 3));
            burn(helper, level, foot);
            most = burnt(level, ground.offset(-24, 0, -24), ground.offset(24, 0, 24));
            with = burnt(level, at(ground, down, side, 1, -11), at(ground, down, side, 13, 11));
            against = burnt(level, at(ground, down, side, -13, -11), at(ground, down, side, -1, 11));
        }
        helper.assertTrue(most >= 100, "the meadow should burn, not only " + most + " blocks");
        helper.assertTrue(with > 1.5 * against, "fire should run with the wind, not " + with + " blocks with it and " + against + " against it");
        helper.assertValueEqual(burnt(level, at(ground, down, side, 14, -SIZE), at(ground, down, side, SIZE, SIZE)), 0, "burnt blocks behind the water");
        helper.assertValueEqual(burnt(level, at(ground, down, side, -SIZE, 12), at(ground, down, side, SIZE, SIZE)), 0, "burnt blocks behind the path");
        helper.succeed();
    }

    private static BlockPos at(BlockPos start, BlockPos down, BlockPos side, int along, int across) {
        return start.offset(down.multiply(along)).offset(side.multiply(across));
    }

    private static void limits(GameTestHelper helper, ServerLevel level, BlockPos foot) {
        var largest = AeolianConfig.preset().wildfireBlocks;
        int usual = largest.get();
        BlockPos from = foot.offset(-24, -1, -24);
        BlockPos to = foot.offset(24, -1, 24);
        try {
            AeolianConfig.toggle(Part.FIRE).set(false);
            Wildfire.ignite(level, foot.below());
            for (int i = 0; i < 20; i++) for (BlockPos fire : fires(level, foot)) level.getBlockState(fire).tick(level, fire, level.getRandom());
            helper.assertValueEqual(burnt(level, from, to), 0, "burnt blocks with the module switched off");
            AeolianConfig.toggle(Part.FIRE).set(true);
            level.getGameRules().set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0, level.getServer());
            Wildfire.ignite(level, foot.below());
            for (int i = 0; i < 20; i++) for (BlockPos fire : fires(level, foot)) level.getBlockState(fire).tick(level, fire, level.getRandom());
            helper.assertValueEqual(burnt(level, from, to), 0, "burnt blocks when the game rule forbids it");
            level.getGameRules().set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, -1, level.getServer());
            largest.set(40);
            for (int i = 0; i < 20 && burnt(level, from, to) < 40; i++) {
                for (int x = -6; x <= 6; x += 3) Wildfire.ignite(level, foot.offset(x, -1, i % 5));
                burn(helper, level, foot);
            }
            helper.assertValueEqual(burnt(level, from, to), 40, "burnt blocks of the largest fire allowed");
        } finally {
            AeolianConfig.toggle(Part.FIRE).set(true);
            largest.set(usual);
        }
        helper.succeed();
    }

    private static void green(GameTestHelper helper, ServerLevel level, BlockPos foot) {
        helper.assertFalse(Wildfire.ignite(level, foot.below()), "green grass should not burn");
        WorldState state = WorldState.get(level.getServer());
        state.setDrought(1);
        helper.assertTrue(Wildfire.burns(level, foot.below()), "dry grass should burn");
        state.followWeather(true);
        helper.assertFalse(Wildfire.burns(level, foot.below()), "wet grass should not burn");
        state.setDrought(1);
        fill(level, foot.offset(-2, 3, -2), foot.offset(2, 3, 2), Blocks.OAK_LEAVES);
        level.setRainLevel(1);
        try {
            helper.assertFalse(Wildfire.burns(level, foot.below()), "while it rains, grass below trees should not burn either");
        } finally {
            level.setRainLevel(0);
        }
        helper.succeed();
    }

    private static void growth(GameTestHelper helper, ServerLevel level, BlockPos foot) {
        BlockPos from = foot.offset(-8, -1, -8);
        for (BlockPos pos : BlockPos.betweenClosed(from, from.offset(7, 0, 7))) BurntLand.scorch(level, pos.immutable());
        TestPlayer player = new TestPlayer(helper);
        player.hold(Items.IRON_HOE).click(from);
        helper.assertTrue(level.getBlockState(from).is(Blocks.FARMLAND), "a hoe should make a field of burnt ground, not " + level.getBlockState(from));
        fill(level, from, from.offset(3, 0, 7), Blocks.FARMLAND);
        fill(level, from.above(), from.offset(3, 1, 7), Blocks.WHEAT);
        BlockPos other = foot.offset(4, -1, 4);
        fill(level, other, other.offset(3, 0, 7), Blocks.FARMLAND);
        fill(level, other.above(), other.offset(3, 1, 7), Blocks.WHEAT);
        double day = WorldState.get(level.getServer()).calendarDay();
        AeolianConfig.toggle(Part.SEASONS).set(false);
        try {
            for (int i = 0; i < 20; i++) visit(level, foot, day + i * 0.04, day + (i + 1) * 0.04);
        } finally {
            AeolianConfig.toggle(Part.SEASONS).set(true);
        }
        helper.assertTrue(age(level, from.above()) > 32, "wheat on burnt ground should have grown, not " + age(level, from.above()));
        helper.assertValueEqual(age(level, other.above()), 0, "growth without burnt ground and without the game's own ticks");
        int season = AeolianConfig.DAYS_PER_SEASON.get();
        int black = burnt(level, from, from.offset(7, 0, 7));
        helper.assertValueEqual(black, 32, "burnt blocks beside the field");
        visit(level, foot, day + 1, day + season * 0.6);
        int left = burnt(level, from, from.offset(7, 0, 7));
        helper.assertTrue(left > 4 && left < 28, "about half should be green again, not " + (32 - left));
        visit(level, foot, day + 1, day + season + 1);
        helper.assertValueEqual(burnt(level, from, from.offset(7, 0, 7)), 0, "burnt blocks after a season");
        helper.succeed();
    }

    private static int age(ServerLevel level, BlockPos from) {
        int age = 0;
        for (BlockPos pos : BlockPos.betweenClosed(from, from.offset(3, 0, 7))) if (level.getBlockState(pos).getBlock() instanceof CropBlock crop) age += crop.getAge(level.getBlockState(pos));
        return age;
    }

    private static void visit(ServerLevel level, BlockPos foot, double from, double to) {
        SeasonGameTests.eachChunk(foot, pos -> {
            BurntLand visit = new BurntLand(level, level.getChunk(pos.x(), pos.z()), from, to);
            while (!visit.step()) {}
        });
    }
}
