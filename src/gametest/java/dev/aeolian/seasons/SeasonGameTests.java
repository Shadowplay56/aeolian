package dev.aeolian.seasons;

import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.ChunkData;
import dev.aeolian.core.Climate;
import dev.aeolian.core.WorldState;
import dev.aeolian.earlygame.FellingGameTests;
import dev.aeolian.gametest.TestPlayer;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;

/**
 * Trees and fallen leaves on the plates of the felling tests. The game brings chunks up to the real day whenever it likes, so
 * whatever needs another day happens within one tick.
 */
public final class SeasonGameTests {
    public static final Map<String, Consumer<GameTestHelper>> TESTS = new LinkedHashMap<>();
    private static final double MIDSUMMER = 36;
    private static final double MIDWINTER = 84;
    private static final double YEAR = 96;

    static {
        leaves("oak", TreeFeatures.OAK);
        leaves("birch", TreeFeatures.BIRCH);
        leaves("dark_oak", TreeFeatures.DARK_OAK);
        leaves("pale_oak", TreeFeatures.PALE_OAK);
        leaves("cherry", TreeFeatures.CHERRY);
        onPlate("a_bare_tree_can_be_felled", SeasonGameTests::fellBareTree);
        onPlate("leaves_come_back_with_seasons_off", SeasonGameTests::seasonsOff);
        onPlate("fallen_leaves_drift_and_none_is_lost", SeasonGameTests::piles);
        onPlate("leaves_never_fall_up_onto_a_roof", SeasonGameTests::roof);
        onPlate("fallen_leaves_only_rot_when_it_is_warm", SeasonGameTests::rot);
        onPlate("piles_of_players_stay", SeasonGameTests::placedPiles);
        onPlate("a_deep_pile_breaks_a_fall", SeasonGameTests::softLanding);
        onPlate("plants_need_warmth_or_a_greenhouse", SeasonGameTests::greenhouse);
        onPlate("cold_stops_crops_saplings_and_bone_meal", SeasonGameTests::cold);
    }

    private SeasonGameTests() {}

    private static void onPlate(String name, BiConsumer<GameTestHelper, BlockPos> test) {
        TESTS.put(name, helper -> FellingGameTests.onPlate(helper, test));
    }

    /** Brings the leaves in all chunks of a plate to this day at once. */
    private static void visit(ServerLevel level, BlockPos foot, double day) {
        eachChunk(foot, pos -> {
            LevelChunk chunk = level.getChunk(pos.x(), pos.z());
            Leaves.Visit visit = new Leaves.Visit(level, chunk, Math.min(day, chunk.getData(ChunkData.LAST_DAY)), day);
            while (!visit.step()) {}
            chunk.setData(ChunkData.LAST_DAY, day);
        });
    }

    public static void eachChunk(BlockPos foot, Consumer<ChunkPos> action) {
        ChunkPos middle = ChunkPos.containing(foot);
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) action.accept(new ChunkPos(middle.x() + x, middle.z() + z));
    }

    private static Map<BlockPos, BlockState> find(ServerLevel level, BlockPos foot, Predicate<BlockState> what) {
        Map<BlockPos, BlockState> found = new HashMap<>();
        ChunkPos middle = ChunkPos.containing(foot);
        // Chunks beside the plate are loaded too, and leaves blow into them.
        for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(middle.x() + x, middle.z() + z);
            if (chunk != null) chunk.findBlocks(what, (at, state) -> found.put(at.immutable(), state));
        }
        return found;
    }

    private static int layers(ServerLevel level, BlockPos foot) {
        return find(level, foot, state -> state.is(Seasons.LEAF_PILE)).values().stream().mapToInt(state -> state.getValue(LeafPileBlock.LAYERS)).sum();
    }

    private static BlockState pile(int layers) {
        return Seasons.LEAF_PILE.get().defaultBlockState().setValue(LeafPileBlock.LAYERS, layers);
    }

    private static void leaves(String name, ResourceKey<ConfiguredFeature<?, ?>> kind) {
        onPlate("leaves_of_" + name + "_fall_and_come_back", (helper, foot) -> {
            ServerLevel level = helper.getLevel();
            FellingGameTests.grow(helper, kind, foot);
            BlockPos placed = foot.offset(12, 3, 0);
            BlockPos evergreen = foot.offset(12, 6, 0);
            level.setBlock(placed, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true), Block.UPDATE_CLIENTS);
            level.setBlock(evergreen, Blocks.SPRUCE_LEAVES.defaultBlockState(), Block.UPDATE_CLIENTS);
            Map<BlockPos, BlockState> summer = find(level, foot, state -> Tree.of(state) != null);
            helper.assertTrue(summer.size() > 30, "a tree should have leaves, not " + summer.size());

            double place = Climate.place(level, level.getBiome(foot).value(), foot.getY() + 6);
            double day = MIDSUMMER;
            while (Seasons.leafYear(day).bare(place) < 0.5) day += 0.1;
            visit(level, foot, day);
            double left = find(level, foot, state -> Tree.of(state) != null).size() / (double) summer.size();
            helper.assertTrue(left > 0.15 && left < 0.85, "about half of the leaves should be left on day " + day + ", not " + left);

            visit(level, foot, MIDWINTER);
            Map<BlockPos, BlockState> winter = find(level, foot, state -> state.is(Seasons.BARE_BRANCHES));
            helper.assertValueEqual(winter.keySet(), summer.keySet(), "bare branches in winter");
            winter.forEach((pos, state) -> helper.assertValueEqual(state.getValue(LeavesBlock.DISTANCE), summer.get(pos).getValue(LeavesBlock.DISTANCE), "distance to the trunk"));
            helper.assertTrue(level.getBlockState(placed).is(Blocks.OAK_LEAVES), "leaves of players should stay");
            helper.assertTrue(level.getBlockState(evergreen).is(Blocks.SPRUCE_LEAVES), "spruces should stay green");

            visit(level, foot, YEAR + MIDSUMMER);
            helper.assertValueEqual(find(level, foot, state -> Tree.of(state) != null), summer, "leaves in the next summer");
            helper.succeed();
        });
    }

    private static void fellBareTree(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        FellingGameTests.grow(helper, TreeFeatures.OAK, foot);
        visit(level, foot, MIDWINTER);
        FellingGameTests.lumberjack(helper, foot).gameMode.destroyBlock(foot);
        FellingGameTests.waitUntilDown(helper, foot, () -> helper.assertValueEqual(FellingGameTests.logs(level, foot).size(), 0, "logs of a bare tree left standing"));
    }

    private static void seasonsOff(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        FellingGameTests.grow(helper, TreeFeatures.OAK, foot);
        int summer = find(level, foot, state -> Tree.of(state) != null).size();
        visit(level, foot, MIDWINTER);
        try {
            AeolianConfig.toggle(Part.SEASONS).set(false);
            visit(level, foot, MIDWINTER);
        } finally {
            AeolianConfig.toggle(Part.SEASONS).set(true);
        }
        helper.assertValueEqual(find(level, foot, state -> Tree.of(state) != null).size(), summer, "leaves with seasons switched off");
        helper.succeed();
    }

    private static void piles(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        FellingGameTests.grow(helper, TreeFeatures.FANCY_OAK, foot);
        visit(level, foot, MIDSUMMER);
        double usual = AeolianConfig.preset().pilePerLeaf.get();
        try {
            AeolianConfig.preset().pilePerLeaf.set(1.0);
            visit(level, foot, MIDWINTER);
        } finally {
            AeolianConfig.preset().pilePerLeaf.set(usual);
        }
        int fallen = find(level, foot, state -> state.is(Seasons.BARE_BRANCHES)).size();
        int layers = layers(level, foot);
        helper.assertTrue(layers > fallen / 2 && layers <= fallen, fallen + " leaves fell, but there are " + layers + " layers on the ground");
        int moved = Leaves.simulate(level, ChunkPos.containing(foot), 2, 20);
        helper.assertTrue(moved > 50, "the wind should move the leaves about, not " + moved + " times");
        helper.assertValueEqual(layers(level, foot), layers, "layers after 20 sweeps");
        for (BlockPos pos : find(level, foot, state -> state.is(Seasons.LEAF_PILE)).keySet()) {
            helper.assertTrue(level.getBlockState(pos).canSurvive(level, pos), "leaves must not hang in the air at " + pos);
        }
        helper.succeed();
    }

    private static void roof(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        FellingGameTests.grow(helper, TreeFeatures.OAK, foot);
        BlockPos.betweenClosed(foot.offset(-20, 12, -20), foot.offset(20, 12, 20)).forEach(pos -> level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS));
        visit(level, foot, MIDWINTER);
        helper.assertTrue(find(level, foot, state -> state.is(Seasons.BARE_BRANCHES)).size() > 30, "the tree should be bare");
        find(level, foot, state -> state.is(Seasons.LEAF_PILE)).keySet().forEach(pos -> helper.assertTrue(pos.getY() < foot.getY() + 12, "leaves on the roof at " + pos));
        helper.succeed();
    }

    private static void rot(GameTestHelper helper, BlockPos foot) {
        try {
            AeolianConfig.toggle(Part.WIND).set(false);
            rotInCalmAir(helper, helper.getLevel(), foot);
        } finally {
            AeolianConfig.toggle(Part.WIND).set(true);
        }
        helper.succeed();
    }

    private static void rotInCalmAir(GameTestHelper helper, ServerLevel level, BlockPos foot) {
        for (int x = -10; x < 10; x++) for (int z = -10; z < 10; z++) level.setBlock(foot.offset(x, 0, z), pile(4), Block.UPDATE_CLIENTS);
        eachChunk(foot, pos -> level.getChunk(pos.x(), pos.z()).setData(ChunkData.LAST_DAY, MIDWINTER - 5));
        visit(level, foot, MIDWINTER);
        helper.assertValueEqual(layers(level, foot), 1600, "layers after five days of frost");
        double halfLife = AeolianConfig.preset().pileHalfLife.get();
        eachChunk(foot, pos -> level.getChunk(pos.x(), pos.z()).setData(ChunkData.LAST_DAY, MIDSUMMER - halfLife));
        visit(level, foot, MIDSUMMER);
        int left = layers(level, foot);
        helper.assertTrue(left > 750 && left < 850, "in summer half of 1600 layers should have rotted, " + left + " are left");
        eachChunk(foot, pos -> level.getChunk(pos.x(), pos.z()).setData(ChunkData.LAST_DAY, MIDSUMMER));
        for (int year = 1; year <= 6; year++) visit(level, foot, year * YEAR + MIDSUMMER);
        helper.assertTrue(layers(level, foot) < 10, "after six years " + layers(level, foot) + " layers are left");
    }

    private static void placedPiles(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        TestPlayer player = new TestPlayer(helper).hold(Seasons.LEAF_PILE_ITEM, 10);
        player.snapTo(foot.getX() + 3.5, foot.getY(), foot.getZ() + 0.5);
        for (int i = 0; i < 3; i++) player.click(i == 0 ? foot.below() : foot);
        helper.assertValueEqual(level.getBlockState(foot), pile(3), "a pile of three layers");
        helper.assertValueEqual(player.count(Seasons.LEAF_PILE_ITEM), 7, "leaves left in the hand");
        eachChunk(foot, pos -> level.getChunk(pos.x(), pos.z()).setData(ChunkData.LAST_DAY, MIDSUMMER - 30));
        visit(level, foot, MIDSUMMER);
        Leaves.simulate(level, ChunkPos.containing(foot), 1, 20);
        helper.assertValueEqual(level.getBlockState(foot), pile(3), "the pile after a month and a lot of wind");
        player.gameMode.destroyBlock(foot);
        helper.succeedWhen(() -> helper.assertValueEqual(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(foot).inflate(2)).stream()
                .filter(item -> item.getItem().is(Seasons.LEAF_PILE_ITEM.get())).mapToInt(item -> item.getItem().getCount()).sum(), 3, "leaves dropped by the pile"));
    }

    private static void softLanding(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        for (int layers : new int[] {LeafPileBlock.FULL, 3}) {
            level.setBlock(foot, pile(layers), Block.UPDATE_CLIENTS);
            Cow cow = EntityType.COW.create(level, EntitySpawnReason.COMMAND);
            cow.snapTo(foot.getBottomCenter());
            boolean hurt = cow.causeFallDamage(8, 1, level.damageSources().fall());
            helper.assertValueEqual(hurt, layers < LeafPileBlock.FULL, "hurt by a fall into " + layers + " layers");
        }
        helper.succeed();
    }

    private static void greenhouse(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        helper.assertTrue(Growth.isWarmEnough(level, level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, helper.absolutePos(BlockPos.ZERO)), MIDSUMMER + 0.25), "summer on low ground is warm");
        BlockPos roof = foot.above(4);
        BlockPos heater = foot.offset(3, 0, 0);
        Runnable check = () -> helper.assertFalse(Growth.isWarmEnough(level, foot, MIDWINTER), "too cold with " + level.getBlockState(roof) + " above and " + level.getBlockState(heater) + " beside it");
        check.run();
        level.setBlockAndUpdate(roof, Blocks.GLASS.defaultBlockState());
        check.run();
        level.setBlockAndUpdate(heater, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        check.run();
        level.setBlockAndUpdate(heater, Blocks.CAMPFIRE.defaultBlockState());
        helper.assertTrue(Growth.isWarmEnough(level, foot, MIDWINTER), "a lit campfire below glass should keep plants warm");
        level.setBlockAndUpdate(roof, Blocks.STONE.defaultBlockState());
        check.run();
        level.setBlockAndUpdate(roof, Blocks.WHITE_STAINED_GLASS.defaultBlockState());
        helper.assertTrue(Growth.isWarmEnough(level, foot, MIDWINTER), "coloured glass is fine too");
        level.setBlockAndUpdate(heater, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(foot.offset(7, 0, 0), Blocks.LAVA.defaultBlockState());
        check.run();
        level.setBlockAndUpdate(foot.offset(7, 0, 0), Blocks.AIR.defaultBlockState());
        try {
            AeolianConfig.toggle(Part.SEASONS).set(false);
            helper.assertTrue(Growth.isWarmEnough(level, foot, MIDWINTER), "plants grow anywhere with seasons switched off");
        } finally {
            AeolianConfig.toggle(Part.SEASONS).set(true);
        }
        helper.succeed();
    }

    /** The plate is so high up that it is cold on every day the tests run. */
    private static void cold(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        BlockPos sapling = foot.offset(4, 0, 0);
        helper.assertTrue(Climate.temperature(level, foot).total() < 0, "it should freeze up here");
        level.setBlockAndUpdate(foot.below(), Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(foot, Blocks.WHEAT.defaultBlockState());
        level.setBlockAndUpdate(sapling, Blocks.BIRCH_SAPLING.defaultBlockState().setValue(SaplingBlock.STAGE, 1));
        Runnable wait = () -> {
            for (int i = 0; i < 400; i++) if (level.getBlockState(foot).is(Blocks.WHEAT)) level.getBlockState(foot).randomTick(level, foot, level.getRandom());
        };
        helper.runAfterDelay(40, () -> {
            wait.run();
            helper.assertValueEqual(level.getBlockState(foot), Blocks.WHEAT.defaultBlockState(), "wheat in the cold");
            for (int i = 0; i < 400; i++) if (level.getBlockState(sapling).is(Blocks.BIRCH_SAPLING)) level.getBlockState(sapling).randomTick(level, sapling, level.getRandom());
            helper.assertTrue(level.getBlockState(sapling).is(Blocks.BIRCH_SAPLING), "a sapling should wait in the cold");

            TestPlayer player = new TestPlayer(helper).hold(Items.BONE_MEAL, 5);
            player.snapTo(foot.getX() + 0.5, foot.getY(), foot.getZ() + 2.5);
            player.click(foot);
            helper.assertValueEqual(level.getBlockState(foot), Blocks.WHEAT.defaultBlockState(), "wheat after bone meal in the cold");
            helper.assertValueEqual(player.count(Items.BONE_MEAL), 5, "bone meal left");
            helper.assertTrue(player.messages.contains("aeolian.growth.too_cold"), "the game should say why");

            level.setBlockAndUpdate(foot.above(3), Blocks.GLASS.defaultBlockState());
            level.setBlockAndUpdate(foot.relative(Direction.WEST), Blocks.TORCH.defaultBlockState());
            player.click(foot);
            helper.assertTrue(level.getBlockState(foot).getValue(CropBlock.AGE) > 0, "bone meal should work in a greenhouse");
            level.setBlockAndUpdate(foot, Blocks.WHEAT.defaultBlockState());
            wait.run();
            helper.assertTrue(level.getBlockState(foot).getValue(CropBlock.AGE) > 0, "wheat should grow in a greenhouse");
            helper.succeed();
        });
    }

    /** Whether clients would be told about the right day. */
    public static void assertCalendarShown(GameTestHelper helper) {
        Double shown = Seasons.calendarDay(helper.getLevel());
        helper.assertTrue(shown != null && Math.abs(shown - WorldState.get(helper.getLevel().getServer()).calendarDay()) < 0.1, "players should see the right day, not " + shown);
    }
}
