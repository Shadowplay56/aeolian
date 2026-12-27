package dev.aeolian.wind;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.AeolianConfig.Part;
import dev.aeolian.core.AeolianServer;
import dev.aeolian.core.ChunkData;
import dev.aeolian.core.PlacedBlocks;
import dev.aeolian.core.WorkScheduler;
import dev.aeolian.core.WorldState;
import dev.aeolian.drift.DriftField;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidPiece;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class DuneGameTests {
    public static final Map<String, Consumer<GameTestHelper>> TESTS = new HashMap<>(Map.of(
            "dunes_move_and_keep_every_block", DuneGameTests::dunes,
            "sand_stays_out_of_water", DuneGameTests::water,
            "sand_over_a_cave_stays_closed", DuneGameTests::cave,
            "plants_topple_when_their_ground_is_gone", DuneGameTests::plants,
            "sand_spares_builds", DuneGameTests::builds,
            "village_floor_stays_and_blown_sand_leaves", DuneGameTests::village,
            "villager_digs_out_a_door", DuneGameTests::door,
            "beach_does_not_move", DuneGameTests::beach,
            "sand_never_lands_on_someone", DuneGameTests::people));

    static {
        // Two deserts far apart that move at the same time, as with two players.
        TESTS.put("dunes_move_by_themselves_and_in_budget", helper -> live(helper, 1));
        TESTS.put("dunes_move_in_a_second_desert_at_the_same_time", helper -> live(helper, 12));
        TESTS.put("wind_module_off_stops_dunes", DuneGameTests::moduleOff);
        TESTS.put("moved_sand_takes_the_colour_of_the_biome", DuneGameTests::colour);
        TESTS.put("simulating_turns_the_wind", DuneGameTests::windClock);
        TESTS.put("desert_plants_regrow_on_still_sand", DuneGameTests::regrowth);
        TESTS.put("desert_plants_regrow_after_a_crash_lost_the_clock", DuneGameTests::lostClock);
    }

    private DuneGameTests() {}

    private static boolean sand(BlockState state) {
        return state.is(Blocks.SAND) || state.is(Blocks.RED_SAND);
    }

    private static void dunes(GameTestHelper helper) {
        TestDesert desert = new TestDesert(helper, 0, 6);
        desert.whenReady(3, Biomes.DESERT).thenExecute(() -> {
            helper.assertValueEqual(desert.count(DuneGameTests::sand), 3 * desert.size * desert.size, "sand to start with");
            Dunes.Result result = desert.simulate(50);
            helper.assertTrue(result.sweeps() == 50 && result.blocks() > 10_000, "the wind should move a lot of sand, got " + result);
            helper.assertValueEqual(desert.count(DuneGameTests::sand), 3 * desert.size * desert.size, "sand after 50 sweeps");
            int tallest = 0;
            int bare = 0;
            for (int x = 0; x < desert.size; x++) {
                for (int z = 0; z < desert.size; z++) {
                    tallest = Math.max(tallest, desert.surface(x, z) - TestDesert.FLOOR);
                    if (desert.surface(x, z) == TestDesert.FLOOR) bare++;
                }
            }
            helper.assertTrue(tallest >= 6 && bare > 0, "dunes should have formed, tallest " + tallest + ", bare " + bare);
        }).thenIdle(20).thenExecute(() -> {
            AABB area = new AABB(desert.pos(-16, 0, -16).getCenter(), desert.pos(desert.size + 16, 200, desert.size + 16).getCenter());
            helper.assertTrue(desert.level.getEntities((Entity) null, area, e -> e.getType() == EntityType.FALLING_BLOCK).isEmpty(), "no sand may fall");
            desert.release();
        }).thenSucceed();
    }

    private static void colour(GameTestHelper helper) {
        // Yellow sand in badlands and red sand in a desert, so every block that moves has to change its colour.
        TestDesert desert = new TestDesert(helper, 10, 6);
        desert.whenReady(3, Biomes.BADLANDS, Biomes.DESERT).thenExecute(() -> {
            desert.simulate(30);
            helper.assertValueEqual(desert.count(DuneGameTests::sand), 3 * desert.size * desert.size, "sand after 30 sweeps");
            int moved = 0;
            for (int x = 0; x < desert.size; x++) {
                for (int z = 0; z < desert.size; z++) {
                    BlockPos top = desert.pos(x, desert.surface(x, z) - 1, z);
                    BlockState sand = desert.level.getBlockState(top);
                    boolean hasMoved = desert.level.getChunkAt(top).getData(ChunkData.SAND_AGE).stillDays(top.getX(), top.getZ(), desert.dunes.windDay()) < 1000;
                    if (!hasMoved || !sand(sand) || top.getY() < TestDesert.FLOOR + 3) continue;
                    moved++;
                    boolean badlands = desert.level.getBiome(top).is(Biomes.BADLANDS);
                    // Biome borders are blurred, also in height.
                    if (Math.min(Math.min(x, desert.size - 1 - x), Math.min(z, desert.size - 1 - z)) < 8 || Math.abs(x - desert.size / 2) < 8) continue;
                    helper.assertTrue(sand.is(badlands ? Blocks.RED_SAND : Blocks.SAND), sand + " on top at " + x + " " + z);
                }
            }
            helper.assertTrue(moved > 500, "only " + moved + " columns with sand on top that moved");
            desert.release();
        }).thenSucceed();
    }

    private static void windClock(GameTestHelper helper) {
        WorldState state = WorldState.get(helper.getLevel().getServer());
        state.fixWind(helper.getLevel(), null);
        double day = state.windDay();
        double calendar = state.calendarDay();
        Dunes.Result result = Dunes.of(helper.getLevel()).simulate(new ChunkPos(helper.absolutePos(BlockPos.ZERO).getX() >> 4, helper.absolutePos(BlockPos.ZERO).getZ() >> 4), 1, 48);
        // 48 sweeps at 0.5 per day are 96 days on average; the wind's strength varies.
        helper.assertTrue(result.days() > 85 && result.days() < 107, "48 sweeps took " + result.days() + " days of wind");
        helper.assertTrue(Math.abs(state.windDay() - day - result.days()) < 0.01, "the wind's clock should have moved on");
        helper.assertTrue(Math.abs(state.calendarDay() - calendar) < 0.01, "the calendar should not");
        double least = 360;
        double most = -360;
        double start = state.wind(helper.getLevel(), day).degrees();
        for (double d = day; d < state.windDay(); d++) {
            double turned = Math.IEEEremainder(state.wind(helper.getLevel(), d).degrees() - start, 360);
            least = Math.min(least, turned);
            most = Math.max(most, turned);
        }
        helper.assertTrue(most - least > 20, "the wind turned by only " + (most - least) + " degrees");
        helper.succeed();
    }

    private static void regrowth(GameTestHelper helper) {
        TestDesert desert = new TestDesert(helper, 11, 6);
        desert.whenReady(3, Biomes.DESERT).thenExecute(() -> {
            // One chunk whose sand has just moved, one built by a player, and one without sand.
            double now = desert.dunes.windDay();
            LevelChunk restless = chunk(desert, 1, 1);
            moved(restless, now);
            PlacedBlocks.markAll(desert.level, desert.pos(32, TestDesert.FLOOR, 16), desert.pos(47, TestDesert.FLOOR + 2, 31));
            for (int x = 48; x < 64; x++) for (int z = 16; z < 32; z++) for (int y = 0; y < 3; y++) desert.set(x, TestDesert.FLOOR + y, z, Blocks.AIR.defaultBlockState());

            regrow(desert, now);
            helper.assertValueEqual(plants(desert, Blocks.DEAD_BUSH), 0, "bushes right after the first look");
            regrow(desert, now + 6);
            int early = plants(desert, Blocks.DEAD_BUSH);
            moved(restless, now + 995);
            regrow(desert, now + 1000);
            regrow(desert, now + 2000 - 1005); // the clock turned back: nothing may happen
            int bushes = plants(desert, Blocks.DEAD_BUSH);
            int cacti = plants(desert, Blocks.CACTUS);
            Aeolian.LOGGER.info("Regrown in 33 chunks: {} bushes after 6 days, {} bushes and {} cacti after 1000", early, bushes, cacti);
            helper.assertTrue(early > 5 && early < 35, early + " bushes after half the time");
            // Neighbours make up for the three chunks where nothing can grow, and every 3x3 chunks fill up on their own, so it can be some more.
            helper.assertTrue(bushes >= 35 && bushes <= 68, bushes + " bushes, a new desert has about 47");
            helper.assertTrue(cacti >= 2 && cacti <= 13, cacti + " cacti, a new desert has about 7");
            for (int x = 16; x < 64; x++) {
                for (int z = 16; z < 32; z++) {
                    for (int y = 0; y < 6; y++) helper.assertFalse(desert.get(x, TestDesert.FLOOR + y, z).is(Blocks.DEAD_BUSH), "a bush grew at " + x + " " + z);
                }
            }
            desert.release();
        }).thenSucceed();
    }

    /** Chunks are saved more often than the clock, so after a crash they can be ahead of it, by a lot after /aeolian simulate. */
    private static void lostClock(GameTestHelper helper) {
        TestDesert desert = new TestDesert(helper, 13, 3);
        desert.whenReady(3, Biomes.DESERT).thenExecute(() -> {
            double now = desert.dunes.windDay();
            for (int x = 0; x < desert.chunks; x++) for (int z = 0; z < desert.chunks; z++) moved(chunk(desert, x, z), now + 400);
            regrow(desert, now);
            regrow(desert, now + 6);
            helper.assertValueEqual(plants(desert, Blocks.DEAD_BUSH), 0, "bushes on sand that moved at most 6 days ago");
            regrow(desert, now + 40);
            helper.assertTrue(plants(desert, Blocks.DEAD_BUSH) > 0, "no bush grew in 40 days, the sand still counts as moving");
            desert.release();
        }).thenSucceed();
    }

    private static void moved(LevelChunk chunk, double windDay) {
        for (int i = 0; i < 256; i++) chunk.getData(ChunkData.SAND_AGE).moved(i & 15, i >> 4, windDay);
    }

    private static void regrow(TestDesert desert, double windDay) {
        SandField field = (SandField) desert.dunes.view();
        for (int x = 0; x < desert.chunks; x++) {
            for (int z = 0; z < desert.chunks; z++) DesertPlants.regrow(desert.level, field, chunk(desert, x, z), desert.dunes.duneChunksAround(chunk(desert, x, z)), windDay, new SplittableRandom(x * 100 + z));
        }
    }

    private static int plants(TestDesert desert, Block plant) {
        return desert.count(state -> state.is(plant));
    }

    private static void live(GameTestHelper helper, int spot) {
        TestDesert desert = new TestDesert(helper, spot, 6);
        int[] sand = new int[1];
        desert.whenReady(3, Biomes.DESERT).thenIdle(2).thenExecute(() -> {
            sand[0] = desert.count(DuneGameTests::sand);
            // Visit every chunk once so each knows what time it is, then let two days pass.
            for (int x = 0; x < desert.chunks; x++) for (int z = 0; z < desert.chunks; z++) chunk(desert, x, z).setData(ChunkData.SAND_DEBT, 2.0 * 256);
        }).thenWaitUntil(() -> {
            for (int x = 0; x < desert.chunks; x++) {
                for (int z = 0; z < desert.chunks; z++) helper.assertTrue(chunk(desert, x, z).getData(ChunkData.SAND_DEBT) < 1, "the wind still owes some work");
            }
        }).thenExecute(() -> {
            WorkScheduler.Stats stats = AeolianServer.scheduler().stats();
            Aeolian.LOGGER.info("While dunes moved: {}", stats);
            helper.assertValueEqual(desert.count(DuneGameTests::sand), sand[0], "sand after two days");
            helper.assertTrue(stats.blocksChanged() > 1000, "sand should have moved, changed only " + stats.blocksChanged());
            helper.assertTrue(stats.averageMs() <= 3, "average " + stats.averageMs() + " ms per tick");
            desert.release();
        }).thenSucceed();
    }

    private static void moduleOff(GameTestHelper helper) {
        ServerTickEvent.Post tick = new ServerTickEvent.Post(() -> true, helper.getLevel().getServer());
        int idle = AeolianServer.scheduler().stats().pending();
        AeolianConfig.toggle(Part.WIND).set(false);
        try {
            Dunes.onTick(tick);
            helper.assertValueEqual(AeolianServer.scheduler().stats().pending(), idle, "jobs with the wind module off");
        } finally {
            AeolianConfig.toggle(Part.WIND).set(true);
        }
        Dunes.onTick(tick);
        helper.assertTrue(AeolianServer.scheduler().stats().pending() > idle, "with the module on there should be a job");
        helper.succeed();
    }

    private static LevelChunk chunk(TestDesert desert, int x, int z) {
        return desert.level.getChunk((desert.x0 >> 4) + x, (desert.z0 >> 4) + z);
    }

    private static void water(GameTestHelper helper) {
        TestDesert desert = new TestDesert(helper, 2, 4);
        int level = TestDesert.FLOOR + 2; // the first free block above the water, one below the sand around it
        desert.whenReady(3, Biomes.DESERT).thenExecute(() -> {
            for (int x = 20; x < 44; x++) {
                for (int z = 20; z < 44; z++) {
                    for (int y = TestDesert.FLOOR - 6; y < level; y++) desert.set(x, y, z, Blocks.WATER.defaultBlockState());
                    desert.set(x, level, z, Blocks.AIR.defaultBlockState());
                    desert.set(x, TestDesert.FLOOR - 7, z, Blocks.SANDSTONE.defaultBlockState());
                }
            }
            DriftField field = desert.dunes.view();
            helper.assertValueEqual(field.surface(desert.x0 + 30, desert.z0 + 30), level, "the surface of 8 blocks deep water");
            helper.assertValueEqual(field.ground(desert.x0 + 30, desert.z0 + 30), DriftField.Ground.CLOSED, "ground at the water");
            int water = desert.count(state -> state.is(Blocks.WATER));
            int sand = desert.count(DuneGameTests::sand);
            desert.simulate(40);
            helper.assertValueEqual(desert.count(state -> state.is(Blocks.WATER)), water, "water blocks after 40 sweeps");
            helper.assertValueEqual(desert.count(DuneGameTests::sand), sand, "sand after 40 sweeps");
            for (int x = 20; x < 44; x++) {
                for (int z = 20; z < 44; z++) helper.assertValueEqual(desert.surface(x, z), level, "water level after 40 sweeps");
                helper.assertTrue(desert.surface(x, 19) >= level && desert.surface(x, 44) >= level, "the shore must not be dug away below the water level");
            }
            desert.release();
        }).thenSucceed();
    }

    private static void cave(GameTestHelper helper) {
        TestDesert desert = new TestDesert(helper, 8, 4);
        desert.whenReady(3, Biomes.DESERT).thenExecute(() -> {
            // Generated sand often lies over a cave with nothing below it.
            for (int x = 20; x < 44; x++) {
                for (int z = 20; z < 44; z++) {
                    desert.set(x, TestDesert.FLOOR - 1, z, Blocks.AIR.defaultBlockState());
                    desert.set(x, TestDesert.FLOOR - 7, z, Blocks.SANDSTONE.defaultBlockState());
                }
            }
            int sand = desert.count(DuneGameTests::sand);
            desert.simulate(60);
            helper.assertValueEqual(desert.count(DuneGameTests::sand), sand, "sand after 60 sweeps");
            for (int x = 20; x < 44; x++) {
                for (int z = 20; z < 44; z++) helper.assertTrue(desert.surface(x, z) > TestDesert.FLOOR, "the wind opened the cave");
            }
            desert.release();
        }).thenSucceed();
    }

    private static void plants(GameTestHelper helper) {
        TestDesert desert = new TestDesert(helper, 9, 4);
        int y = TestDesert.FLOOR + 3;
        BlockState tall = Blocks.TALL_DRY_GRASS.defaultBlockState();
        desert.whenReady(3, Biomes.DESERT).thenExecute(() -> {
            for (int x = 2; x < desert.size; x += 5) for (int z = 2; z < desert.size; z += 5) desert.set(x, y, z, x % 2 == 0 ? tall : Blocks.DEAD_BUSH.defaultBlockState());
            helper.assertValueEqual(desert.dunes.view().ground(desert.x0 + 2, desert.z0 + 2), DriftField.Ground.PLANT, "ground below a plant");
            int sand = desert.count(DuneGameTests::sand);
            desert.simulate(40);
            helper.assertValueEqual(desert.count(DuneGameTests::sand), sand, "sand after 40 sweeps");
            // Biome borders are blurred, so sand near the rim may belong to the plains and stay.
            for (int x = 8; x < desert.size - 8; x++) {
                for (int z = 8; z < desert.size - 8; z++) {
                    int top = desert.surface(x, z);
                    BlockState above = desert.get(x, top, z);
                    helper.assertTrue(above.isAir() || above.canSurvive(desert.level, desert.pos(x, top, z)), "a plant floats at " + x + " " + z);
                    if (desert.get(x, top - 1, z).is(Blocks.CACTUS)) continue; // regrown, and solid like a block of its own
                    int lowest = Math.min(Math.min(desert.surface(x - 1, z), desert.surface(x + 1, z)), Math.min(desert.surface(x, z - 1), desert.surface(x, z + 1)));
                    helper.assertTrue(top - lowest <= 1, "a pillar stands at " + x + " " + z);
                }
            }
            desert.release();
        }).thenSucceed();
    }

    private static void builds(GameTestHelper helper) {
        TestDesert desert = new TestDesert(helper, 3, 4);
        BlockState stone = Blocks.STONE_BRICKS.defaultBlockState();
        int y = TestDesert.FLOOR + 3;
        desert.whenReady(3, Biomes.DESERT).thenExecute(() -> {
            // A closed house, a player's block of sand, a chest and a torch.
            for (int x = 20; x < 29; x++) {
                for (int z = 20; z < 29; z++) {
                    for (int h = 0; h < 5; h++) {
                        boolean wall = x == 20 || z == 20 || x == 28 || z == 28 || h == 4;
                        desert.set(x, y + h, z, wall ? stone : Blocks.AIR.defaultBlockState());
                    }
                }
            }
            for (int h = 0; h < 4; h++) desert.set(40, y + h, 40, Blocks.SAND.defaultBlockState());
            helper.assertValueEqual(PlacedBlocks.markAll(desert.level, desert.pos(40, y, 40), desert.pos(40, y + 10, 40)), 4, "marked blocks, air left out");
            desert.set(50, y, 20, Blocks.CHEST.defaultBlockState());
            desert.set(50, y, 40, Blocks.TORCH.defaultBlockState());
            int bricks = desert.count(state -> state.is(Blocks.STONE_BRICKS));
            desert.simulate(100);
            helper.assertValueEqual(desert.count(state -> state.is(Blocks.STONE_BRICKS)), bricks, "bricks of the house");
            for (int x = 21; x < 28; x++) {
                for (int z = 21; z < 28; z++) for (int h = 0; h < 4; h++) helper.assertTrue(desert.get(x, y + h, z).isAir(), "sand got into a closed room");
            }
            for (int h = 0; h < 4; h++) helper.assertTrue(desert.get(40, y + h, 40).is(Blocks.SAND), "a player's sand must stay");
            helper.assertTrue(desert.get(50, y, 20).is(Blocks.CHEST), "the chest must stay");
            helper.assertTrue(desert.get(50, y, 40).is(Blocks.TORCH) && !desert.get(50, y - 1, 40).isAir(), "the torch must stay on its block");
            desert.release();
        }).thenSucceed();
    }

    private static void village(GameTestHelper helper) {
        TestDesert desert = new TestDesert(helper, 4, 4);
        int ground = TestDesert.FLOOR + 3;
        Structure structure = desert.level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getValueOrThrow(BuiltinStructures.DESERT_PYRAMID);
        BoundingBox[] box = new BoundingBox[1];
        desert.whenReady(3, Biomes.DESERT).thenExecute(() -> {
            // A structure whose floor is the top layer of sand, reaching over several chunks.
            StructurePiece piece = new DesertPyramidPiece(RandomSource.create(0), desert.x0 + 20, desert.z0 + 20);
            piece.move(0, ground - 1 - piece.getBoundingBox().minY(), 0);
            box[0] = piece.getBoundingBox();
            StructureStart start = new StructureStart(structure, chunk(desert, 1, 1).getPos(), 0, new PiecesContainer(List.of(piece)));
            chunk(desert, 1, 1).setStartForStructure(structure, start);
            for (int x = 0; x < 4; x++) {
                for (int z = 0; z < 4; z++) {
                    chunk(desert, x, z).addReferenceForStructure(structure, chunk(desert, 1, 1).getPos().pack());
                    desert.dunes.infos.remove(chunk(desert, x, z).getPos().pack());
                }
            }
            int sand = desert.count(DuneGameTests::sand);
            boolean[] covered = new boolean[1];
            boolean[] freed = new boolean[1];
            int middleX = box[0].getCenter().getX() - desert.x0;
            int middleZ = box[0].getCenter().getZ() - desert.z0;
            for (int i = 0; i < 80; i++) {
                desert.simulate(3);
                for (int x = box[0].minX(); x <= box[0].maxX(); x++) {
                    for (int z = box[0].minZ(); z <= box[0].maxZ(); z++) {
                        helper.assertTrue(desert.surface(x - desert.x0, z - desert.z0) >= ground, "the wind dug into the floor");
                    }
                }
                int top = desert.surface(middleX, middleZ);
                if (top > ground) {
                    if (!covered[0]) {
                        helper.assertFalse(PlacedBlocks.isBuilt(desert.level, desert.pos(middleX, top - 1, middleZ)), "blown sand is not part of the structure");
                        helper.assertTrue(PlacedBlocks.isBuilt(desert.level, desert.pos(middleX, ground - 1, middleZ)), "the floor below is");
                    }
                    covered[0] = true;
                } else if (covered[0]) {
                    freed[0] = true;
                }
            }
            helper.assertTrue(covered[0] && freed[0], "the floor should be covered and uncovered again, covered " + covered[0] + ", freed " + freed[0]);
            helper.assertValueEqual(desert.count(DuneGameTests::sand), sand, "sand");
            chunk(desert, 1, 1).setStartForStructure(structure, StructureStart.INVALID_START);
            desert.release();
        }).thenSucceed();
    }

    private static void door(GameTestHelper helper) {
        TestDesert desert = new TestDesert(helper, 5, 3);
        int y = TestDesert.FLOOR + 3;
        BlockState wall = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
        desert.whenReady(3, Biomes.DESERT).thenExecute(() -> {
            for (int x = 20; x < 25; x++) {
                for (int z = 20; z < 25; z++) {
                    for (int h = 0; h < 4; h++) desert.set(x, y + h, z, x == 20 || z == 20 || x == 24 || z == 24 || h == 3 ? wall : Blocks.AIR.defaultBlockState());
                }
            }
            BlockState door = Blocks.JUNGLE_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST);
            desert.set(24, y, 22, door);
            desert.set(24, y + 1, 22, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
            // A small dune against the door, up to the lintel.
            for (int x = 25; x < 28; x++) for (int z = 20; z < 25; z++) for (int h = 0; h < 28 - x; h++) desert.set(x, y + h, z, Blocks.SAND.defaultBlockState());
            Villager villager = EntityType.VILLAGER.create(desert.level, EntitySpawnReason.COMMAND);
            villager.snapTo(desert.pos(22, y, 22).getBottomCenter());
            villager.setNoAi(true);
            desert.level.addFreshEntity(villager);
            helper.assertFalse(desert.get(25, y, 22).isAir() || desert.get(25, y + 1, 22).isAir(), "the door should start blocked");
        }).thenWaitUntil(() -> helper.assertTrue(desert.get(25, y, 22).isAir() && desert.get(25, y + 1, 22).isAir(), "the door is still blocked"))
                .thenExecute(() -> {
                    helper.assertValueEqual(desert.count(DuneGameTests::sand), 3 * desert.size * desert.size + (3 + 2 + 1) * 5, "sand");
                    desert.release();
                }).thenSucceed();
    }

    private static void beach(GameTestHelper helper) {
        TestDesert desert = new TestDesert(helper, 6, 2);
        desert.whenReady(3, Biomes.BEACH).thenExecute(() -> {
            Dunes.Result result = desert.simulate(20);
            helper.assertValueEqual(result.blocks(), 0L, "blocks moved on a beach");
            desert.release();
        }).thenSucceed();
    }

    private static void people(GameTestHelper helper) {
        TestDesert desert = new TestDesert(helper, 7, 2);
        int y = TestDesert.FLOOR + 3;
        BlockPos feet = desert.pos(10, y, 10);
        desert.whenReady(3, Biomes.DESERT).thenExecute(() -> {
            var cow = EntityType.COW.create(desert.level, EntitySpawnReason.COMMAND);
            cow.snapTo(feet.getBottomCenter());
            cow.setNoAi(true);
            desert.level.addFreshEntity(cow);
        }).thenIdle(2).thenExecute(() -> {
            DriftField field = desert.dunes.view();
            field.lift(desert.x0 + 20, desert.z0 + 20);
            helper.assertFalse(field.drop(feet.getX(), feet.getZ()), "sand must not land on a cow");
            helper.assertTrue(field.drop(desert.x0 + 20, desert.z0 + 20), "it goes back to where it was");
            helper.assertTrue(desert.level.getBlockState(feet).isAir() && desert.get(20, y - 1, 20).is(Blocks.RED_SAND), "nothing may have changed");
            desert.simulate(30);
            for (var cow : desert.level.getEntities(EntityType.COW, new AABB(feet).inflate(1, 40, 1), e -> true)) {
                helper.assertTrue(desert.level.getBlockState(cow.blockPosition()).isAir(), "fast-forwarding must not bury anyone");
            }
            desert.release();
        }).thenSucceed();
    }
}
