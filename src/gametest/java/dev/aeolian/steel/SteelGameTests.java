package dev.aeolian.steel;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.earlygame.EarlyGame;
import dev.aeolian.earlygame.EarlyGameTests;
import dev.aeolian.earlygame.FellingGameTests;
import dev.aeolian.earlygame.Iron;
import dev.aeolian.gametest.TestPlayer;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** One test for every rule on the way from iron to diamonds that isn't a plain recipe. */
public final class SteelGameTests {
    public static final Map<String, Consumer<GameTestHelper>> TESTS = new LinkedHashMap<>();

    static {
        TESTS.put("graphite_grows_only_beside_coal", helper -> FellingGameTests.onPlate(helper, SteelGameTests::graphite));
        TESTS.put("graphite_needs_an_iron_pickaxe", SteelGameTests::miningGraphite);
        TESTS.put("a_crucible_is_fired_at_a_campfire", SteelGameTests::crucible);
        TESTS.put("a_crucible_takes_iron_and_charcoal", SteelGameTests::filling);
        TESTS.put("steel_rests_without_the_early_game", SteelGameTests::rests);
    }

    private SteelGameTests() {}

    /** What this grid of 3 by 3 gives. Null is an empty slot. */
    static ItemStack craft(ServerLevel level, ItemLike... grid) {
        return craft(level, Arrays.stream(grid).map(item -> item == null ? ItemStack.EMPTY : new ItemStack(item)).toArray(ItemStack[]::new));
    }

    static ItemStack craft(ServerLevel level, ItemStack... grid) {
        CraftingInput input = CraftingInput.of(3, 3, List.of(grid));
        return level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level).map(recipe -> recipe.value().assemble(input)).orElse(ItemStack.EMPTY);
    }

    // --- graphite

    private static boolean isGraphite(BlockState state) {
        return state.is(Steel.GRAPHITE_ORE) || state.is(Steel.DEEPSLATE_GRAPHITE_ORE);
    }

    /** Fills a chunk with rock at the height where graphite grows, high above the land of the test world. */
    private static void graphite(GameTestHelper helper, BlockPos foot) {
        ServerLevel level = helper.getLevel();
        var feature = level.registryAccess().lookupOrThrow(Registries.CONFIGURED_FEATURE).getValueOrThrow(ResourceKey.create(Registries.CONFIGURED_FEATURE, Aeolian.id("graphite")));
        ChunkPos chunk = ChunkPos.containing(foot);
        BlockPos from = new BlockPos(chunk.getMinBlockX(), 0, chunk.getMinBlockZ());
        List<BlockPos> all = BlockPos.betweenClosedStream(from, from.offset(15, 45, 15)).map(BlockPos::immutable).toList();
        for (int run = 0; run < 30; run++) {
            RandomSource random = RandomSource.create(run);
            BlockState rock = (run % 2 == 0 ? Blocks.STONE : Blocks.DEEPSLATE).defaultBlockState();
            for (BlockPos pos : all) level.setBlock(pos, rock, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            // The last three runs: no coal, coal only above height 40, and coal in air, where there is no rock for graphite.
            boolean grows = run < 27;
            BlockPos seam = from.offset(3 + random.nextInt(9), run == 28 ? 42 : 3 + random.nextInt(34), 3 + random.nextInt(9));
            if (run == 29) for (BlockPos pos : BlockPos.betweenClosed(seam.offset(-3, -3, -3), seam.offset(3, 3, 3))) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            if (run != 27) for (BlockPos pos : BlockPos.betweenClosed(seam, seam.offset(1, 1, 2))) level.setBlock(pos, Blocks.COAL_ORE.defaultBlockState(), Block.UPDATE_CLIENTS);
            helper.assertValueEqual(feature.place(level, level.getChunkSource().getGenerator(), random, from.offset(random.nextInt(16), 0, random.nextInt(16))), grows, "graphite in run " + run);

            List<BlockPos> graphite = all.stream().filter(pos -> isGraphite(level.getBlockState(pos))).toList();
            helper.assertTrue(grows ? graphite.size() >= 2 && graphite.size() <= 5 : graphite.isEmpty(), graphite.size() + " blocks of graphite in run " + run);
            helper.assertValueEqual(all.stream().filter(pos -> level.getBlockState(pos).is(BlockTags.COAL_ORES)).count(), run == 27 ? 0L : 12L, "coal left in run " + run);
            for (BlockPos pos : graphite) {
                helper.assertTrue(level.getBlockState(pos).is(run % 2 == 0 ? Steel.GRAPHITE_ORE : Steel.DEEPSLATE_GRAPHITE_ORE), "the ore should fit the rock");
                helper.assertTrue(pos.getY() >= 0 && pos.getY() <= 40, "graphite at height " + pos.getY());
            }
            if (!grows) continue;
            helper.assertValueEqual(together(graphite), graphite.size(), "blocks that hang together in run " + run);
            helper.assertTrue(graphite.stream().anyMatch(pos -> Direction.stream().anyMatch(side -> level.getBlockState(pos.relative(side)).is(BlockTags.COAL_ORES))), "graphite should touch the coal in run " + run);
        }
        for (BlockPos pos : all) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        helper.succeed();
    }

    /** How many of these blocks can be reached from the first one, side by side. */
    private static int together(List<BlockPos> blocks) {
        Set<BlockPos> reached = new HashSet<>(Set.of(blocks.getFirst()));
        Deque<BlockPos> open = new ArrayDeque<>(reached);
        while (!open.isEmpty()) {
            BlockPos pos = open.pop();
            for (Direction side : Direction.values()) if (blocks.contains(pos.relative(side)) && reached.add(pos.relative(side))) open.add(pos.relative(side));
        }
        return reached.size();
    }

    private static void miningGraphite(GameTestHelper helper) {
        TestPlayer player = new TestPlayer(helper);
        ItemStack fortunate = new ItemStack(Items.IRON_PICKAXE);
        fortunate.enchant(helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.FORTUNE), 3);
        for (Block ore : List.of(Steel.GRAPHITE_ORE.get(), Steel.DEEPSLATE_GRAPHITE_ORE.get())) {
            helper.assertValueEqual(EarlyGameTests.count(EarlyGameTests.breakMany(helper, player.hold(Items.IRON_PICKAXE), ore.defaultBlockState(), 10), Steel.GRAPHITE), 10, "graphite from 10 " + ore);
            helper.assertValueEqual(EarlyGameTests.breakMany(helper, player.hold(Items.COPPER_PICKAXE), ore.defaultBlockState(), 10).size(), 0, "drops with a copper pickaxe");
            player.setItemInHand(InteractionHand.MAIN_HAND, fortunate.copy());
            int lucky = EarlyGameTests.count(EarlyGameTests.breakMany(helper, player, ore.defaultBlockState(), 60), Steel.GRAPHITE);
            helper.assertTrue(lucky > 80, "Fortune 3 should give more than twice as much on average, not " + lucky + " from 60");
        }
        helper.succeed();
    }

    // --- crucible

    private static void crucible(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ItemLike clay = Items.CLAY_BALL;
        ItemLike graphite = Steel.GRAPHITE;
        helper.assertTrue(craft(level, clay, null, clay, graphite, clay, graphite, null, null, null).is(Steel.UNFIRED_CRUCIBLE), "3 clay balls and 2 graphite should make a crucible");
        helper.assertValueEqual(cookingTime(level, Steel.UNFIRED_CRUCIBLE, Steel.CRUCIBLE.get(), helper), cookingTime(level, EarlyGame.UNFIRED_CLAY_POT, EarlyGame.CLAY_POT_ITEM.get(), helper), "ticks to fire it, like a clay pot");
        helper.succeed();
    }

    private static int cookingTime(ServerLevel level, ItemLike raw, Item fired, GameTestHelper helper) {
        SingleRecipeInput input = new SingleRecipeInput(new ItemStack(raw));
        CampfireCookingRecipe recipe = level.recipeAccess().getRecipeFor(RecipeType.CAMPFIRE_COOKING, input, level).orElseThrow().value();
        helper.assertTrue(recipe.assemble(input).is(fired), "a campfire should make " + fired);
        return recipe.cookingTime();
    }

    private static void filling(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ItemStack filled = craft(level, filledWith(Items.IRON_INGOT, Items.CHARCOAL));
        helper.assertTrue(filled.is(Steel.FILLED_CRUCIBLE) && filled.getCount() == 1 && filled.getMaxStackSize() == 1, "4 iron ingots, 4 charcoal and a crucible should make one filled crucible, not " + filled);
        helper.assertTrue(craft(level, filledWith(Iron.WROUGHT_INGOT, Items.CHARCOAL)).isEmpty(), "wrought iron is not what steel is made from");
        helper.assertTrue(craft(level, filledWith(Items.IRON_INGOT, Items.COAL)).isEmpty(), "coal is no charcoal");
        helper.succeed();
    }

    private static ItemLike[] filledWith(ItemLike iron, ItemLike coal) {
        return new ItemLike[] {iron, coal, iron, coal, Steel.CRUCIBLE, coal, iron, coal, iron};
    }

    // --- switches

    private static void rests(GameTestHelper helper) {
        helper.assertTrue(Steel.enabled(), "steel should be on by default");
        for (Part part : List.of(Part.EARLYGAME, Part.STEEL)) {
            AeolianConfig.toggle(part).set(false);
            try {
                helper.assertFalse(Steel.enabled(), "steel should rest without " + part);
            } finally {
                AeolianConfig.toggle(part).set(true);
            }
        }
        helper.succeed();
    }
}
