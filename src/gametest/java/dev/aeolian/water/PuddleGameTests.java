package dev.aeolian.water;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.earlygame.FellingGameTests;
import dev.aeolian.gametest.TestPlayer;
import dev.aeolian.seasons.SeasonGameTests;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Rain on the plates of the felling tests. Water runs off their edges, as it would from a hill. Everything happens within one tick, because the weather is the same for all tests. */
public final class PuddleGameTests {
    public static final Map<String, Consumer<GameTestHelper>> TESTS = new LinkedHashMap<>();
    private static final double MIDSUMMER = 36.3;
    private static final double VISIT = 0.04;

    static {
        onPlate("rain_stands_in_hollows_and_dries_up", PuddleGameTests::rain);
        onPlate("pits_do_not_stay_wet_for_weeks", PuddleGameTests::pit);
        onPlate("a_ditch_drains_a_field", PuddleGameTests::ditch);
        onPlate("deep_puddles_drown_crops_and_turn_paths_muddy", PuddleGameTests::fields);
        onPlate("puddles_are_not_in_the_way", PuddleGameTests::building);
        TESTS.put("puddles_survive_saving", PuddleGameTests::saving);
    }

    private PuddleGameTests() {}

    private static void onPlate(String name, BiConsumer<GameTestHelper, BlockPos> test) {
        TESTS.put(name, helper -> FellingGameTests.onPlate(helper, test));
    }

    private static void visits(ServerLevel level, BlockPos foot, double days) {
        for (double at = MIDSUMMER; at < MIDSUMMER + days; at += VISIT) visit(level, foot, at, at + VISIT);
    }

    private static void visit(ServerLevel level, BlockPos foot, double from, double to) {
        SeasonGameTests.eachChunk(foot, pos -> {
            Puddles.Visit visit = new Puddles.Visit(level, level.getChunk(pos.x(), pos.z()), from, to);
            while (!visit.step()) {}
        });
    }

    private static void rain(ServerLevel level, BlockPos foot, double days) {
        level.setRainLevel(1);
        try {
            visits(level, foot, days);
        } finally {
            level.setRainLevel(0);
        }
    }

    private static void set(ServerLevel level, BlockPos pos, Block block) {
        level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    private static void fill(ServerLevel level, BlockPos from, BlockPos to, Block block) {
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) set(level, pos, block);
    }

    /** Raises the ground by one block with a bank of another block around it, so that water doesn't run off the plate. */
    private static void basin(ServerLevel level, BlockPos foot, int size) {
        fill(level, foot.offset(-size - 2, 0, -size - 2), foot.offset(size + 2, 2, size + 2), Blocks.DIRT);
        fill(level, foot.offset(-size, 1, -size), foot.offset(size, 2, size), Blocks.AIR);
    }

    private static int puddles(ServerLevel level, BlockPos foot, int size) {
        int found = 0;
        for (BlockPos pos : BlockPos.betweenClosed(foot.offset(-size, 0, -size), foot.offset(size, 3, size))) {
            BlockState state = level.getBlockState(pos);
            if (state.is(Puddles.PUDDLE)) found++;
            if (!state.getFluidState().isEmpty()) return -1;
        }
        return found;
    }

    private static void rain(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        basin(level, foot, 12);
        BlockPos hollow = foot.offset(4, 0, 4);
        fill(level, hollow, hollow.offset(1, 0, 1), Blocks.AIR);
        rain(level, foot, 0.5);
        helper.assertTrue(Puddles.water(level, hollow) > 6, "a hollow should fill, not hold only " + Puddles.water(level, hollow));
        helper.assertTrue(level.getBlockState(hollow).is(Puddles.PUDDLE), "and look like it, not like " + level.getBlockState(hollow));
        int wet = puddles(level, foot, 12);
        helper.assertTrue(wet > 60 && wet < 450, "some of 625 columns should be wet and none a water source, not " + wet);
        double before = Puddles.water(level, hollow);
        level.setBlockAndUpdate(hollow, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(hollow, Blocks.AIR.defaultBlockState());
        helper.assertValueEqual(Puddles.water(level, hollow), before, "water after building there for a moment");
        visits(level, foot, 2);
        helper.assertValueEqual(puddles(level, foot, 12), 0, "puddles after two dry days");
        rain(level, foot, 0.5);
        helper.assertTrue(puddles(level, foot, 12) > 60, "wet again");
        visit(level, foot, MIDSUMMER, MIDSUMMER + 30);
        helper.assertValueEqual(puddles(level, foot, 12), 0, "puddles after nobody was here for a month");
        rain(level, foot, 0.5);
        try {
            AeolianConfig.toggle(Part.WATER).set(false);
            visit(level, foot, MIDSUMMER, MIDSUMMER + VISIT);
        } finally {
            AeolianConfig.toggle(Part.WATER).set(true);
        }
        helper.assertValueEqual(puddles(level, foot, 12), 0, "puddles after the module was switched off");
        helper.succeed();
    }

    private static void pit(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        basin(level, foot, 8);
        BlockPos pit = foot.offset(3, 0, 3);
        set(level, pit, Blocks.AIR);
        for (BlockPos pos : BlockPos.betweenClosed(foot.offset(2, 1, 2), foot.offset(4, 9, 4))) if (pos.getX() != pit.getX() || pos.getZ() != pit.getZ()) set(level, pos, Blocks.DIRT);
        Puddles.pour(level.getChunkAt(pit), pit.getX(), pit.getZ(), 60);
        visits(level, foot, 2);
        helper.assertValueEqual(Puddles.water(level, pit), 0.0, "water in a pit after two dry days");
        helper.succeed();
    }

    private static void ditch(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        basin(level, foot, 10);
        BlockPos pond = foot.offset(0, -1, 13);
        fill(level, pond.offset(-2, -1, 0), pond.offset(2, -1, 2), Blocks.STONE);
        fill(level, pond.offset(-2, 0, 0), pond.offset(2, 0, 2), Blocks.WATER);
        rain(level, foot, 0.6);
        int flooded = puddles(level, foot, 10);
        visits(level, foot, 2);
        fill(level, foot.offset(0, 0, -10), foot.offset(0, 2, 12), Blocks.AIR);
        rain(level, foot, 0.6);
        int drained = puddles(level, foot, 10);
        // How far it reaches depends on the bumps in the ground.
        helper.assertTrue(flooded > 60 && drained < flooded, "puddles without a ditch: " + flooded + ", with one: " + drained);
        for (int z = -10; z <= 10; z++) {
            for (int x = -1; x <= 1; x += 2) helper.assertFalse(level.getBlockState(foot.offset(x, 1, z)).is(Puddles.PUDDLE), "beside the ditch it should be dry, but not at " + x + ", " + z);
        }
        helper.succeed();
    }

    private static void fields(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        basin(level, foot, 8);
        // In hollows, because the ground is not quite flat.
        BlockPos path = foot.offset(-4, -1, 0);
        BlockPos crop = foot.offset(4, 0, 0);
        set(level, path.above(), Blocks.AIR);
        BlockPos dry = foot.offset(9, 3, 0); // on the bank
        set(level, path, Blocks.DIRT_PATH);
        PlacedBlocks.markAll(level, path, path);
        for (BlockPos wheat : new BlockPos[] {crop, dry}) {
            set(level, wheat.below(), Blocks.FARMLAND);
            set(level, wheat, Blocks.WHEAT);
        }
        var drowning = AeolianConfig.preset().drowning;
        double usual = drowning.get();
        try {
            drowning.set(0.0);
            for (BlockPos pos : BlockPos.betweenClosed(foot.offset(-8, 0, -8), foot.offset(8, 0, 8))) Puddles.pour(level.getChunkAt(pos), pos.getX(), pos.getZ(), 12);
            visit(level, foot, MIDSUMMER, MIDSUMMER + VISIT);
            helper.assertTrue(level.getBlockState(path).is(Blocks.MUD), "a path in deep water should turn to mud");
            helper.assertTrue(level.getBlockState(crop).is(Blocks.WHEAT), "crops should last for a while");
            drowning.set(1.0);
            visit(level, foot, MIDSUMMER, MIDSUMMER + VISIT);
        } finally {
            drowning.set(usual);
        }
        helper.assertFalse(level.getBlockState(crop).is(Blocks.WHEAT), "but not forever");
        helper.assertTrue(level.getBlockState(dry).is(Blocks.WHEAT), "crops on higher ground are safe");
        visits(level, foot, 3);
        helper.assertTrue(level.getBlockState(path).is(Blocks.DIRT_PATH) && PlacedBlocks.isPlaced(level, path), "the path should come back once it is dry, not " + level.getBlockState(path) + ", placed " + PlacedBlocks.isPlaced(level, path) + ", water " + Puddles.water(level, path));
        helper.succeed();
    }

    private static void building(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        basin(level, foot, 8);
        BlockPos pos = foot.offset(2, 0, 2);
        fill(level, pos, pos.offset(1, 0, 0), Blocks.AIR);
        for (BlockPos wet : BlockPos.betweenClosed(foot.offset(-8, 0, -8), foot.offset(8, 0, 8))) Puddles.pour(level.getChunkAt(wet), wet.getX(), wet.getZ(), 12);
        visit(level, foot, MIDSUMMER, MIDSUMMER + VISIT);
        helper.assertTrue(level.getBlockState(pos).is(Puddles.PUDDLE), "a puddle");
        helper.assertTrue(level.getBlockState(pos).getShape(level, pos).isEmpty(), "you should look through it at the ground");
        TestPlayer player = new TestPlayer(helper).hold(Blocks.COBBLESTONE);
        player.snapTo(pos.getX() + 2.5, pos.getY() + 1, pos.getZ() + 0.5);
        player.click(pos.below());
        helper.assertTrue(level.getBlockState(pos).is(Blocks.COBBLESTONE), "a block placed on the ground should go where the puddle was, not " + level.getBlockState(pos));
        BlockPos beside = pos.offset(1, 0, 0);
        helper.assertTrue(level.getBlockState(beside).is(Puddles.PUDDLE), "the puddle goes on beside it");
        player.gameMode.destroyBlock(beside.below());
        helper.assertTrue(level.getBlockState(beside).isAir(), "no puddle hangs in the air");
        helper.succeed();
    }

    private static void saving(GameTestHelper helper) {
        PuddleMap map = new PuddleMap();
        map.set(3, 5, 2.25);
        map.setMuddyPath(17, 20, true); // 1, 4 of another chunk
        var codec = PuddleMap.CODEC.codec();
        PuddleMap loaded = codec.parse(NbtOps.INSTANCE, codec.encodeStart(NbtOps.INSTANCE, map).getOrThrow()).getOrThrow();
        helper.assertValueEqual(List.of(loaded.water(3, 5), loaded.water(4, 5)), List.of(2.25, 0.0), "water");
        helper.assertTrue(loaded.isMuddyPath(1, 4) && !loaded.isMuddyPath(4, 1), "muddy paths");
        helper.assertFalse(loaded.isEmpty() || !new PuddleMap().isEmpty(), "only an empty map is empty");
        helper.succeed();
    }
}
