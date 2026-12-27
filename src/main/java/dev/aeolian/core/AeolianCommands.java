package dev.aeolian.core;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.aeolian.Aeolian;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import javax.imageio.ImageIO;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = Aeolian.MOD_ID)
public final class AeolianCommands {
    private static final int HEIGHTMAP_CHUNKS = 10;

    private AeolianCommands() {}

    @SubscribeEvent
    static void register(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> seasonSet = literal("set");
        for (Season season : Season.values()) {
            seasonSet.then(literal(season.name().toLowerCase(Locale.ROOT))
                    .executes(c -> setSeason(c.getSource(), season, 1))
                    .then(argument("day", IntegerArgumentType.integer(1))
                            .executes(c -> setSeason(c.getSource(), season, IntegerArgumentType.getInteger(c, "day")))));
        }

        event.getDispatcher().register(literal(Aeolian.MOD_ID).requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(literal("wind")
                        .then(literal("get").executes(c -> showWind(c.getSource())))
                        .then(literal("set")
                                .then(literal("natural").executes(c -> setWind(c.getSource(), null)))
                                .then(argument("degrees", DoubleArgumentType.doubleArg(-360, 360))
                                        .then(argument("strength", DoubleArgumentType.doubleArg(0, 1))
                                                .executes(c -> setWind(c.getSource(), new Wind(DoubleArgumentType.getDouble(c, "degrees"),
                                                        DoubleArgumentType.getDouble(c, "strength"))))))))
                .then(literal("season")
                        .then(literal("get").executes(c -> showSeason(c.getSource())))
                        .then(seasonSet))
                .then(literal("simulate").then(argument("sweeps", IntegerArgumentType.integer(1)).executes(notYet("Moving sand", 2))))
                .then(literal("debug")
                        .then(literal("heightmap").executes(c -> heightmap(c.getSource())))
                        .then(literal("temperature")
                                .executes(c -> showTemperature(c.getSource(), BlockPos.containing(c.getSource().getPosition())))
                                .then(argument("pos", BlockPosArgument.blockPos())
                                        .executes(c -> showTemperature(c.getSource(), BlockPosArgument.getLoadedBlockPos(c, "pos")))))
                        .then(literal("built").then(argument("pos", BlockPosArgument.blockPos())
                                .executes(c -> showBuilt(c.getSource(), BlockPosArgument.getLoadedBlockPos(c, "pos")))))
                        .then(literal("stability").executes(notYet("Cave stability", 8)))
                        .then(literal("air").executes(notYet("Bad air", 8))))
                .then(literal("perf").executes(c -> showPerf(c.getSource()))));
    }

    private static Command<CommandSourceStack> notYet(String what, int milestone) {
        return c -> {
            c.getSource().sendFailure(Component.literal(what + " arrives with milestone " + milestone + "."));
            return 0;
        };
    }

    private static int say(CommandSourceStack source, String format, Object... args) {
        String text = String.format(Locale.ROOT, format, args);
        source.sendSuccess(() -> Component.literal(text), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int showWind(CommandSourceStack source) {
        WorldState state = WorldState.get(source.getServer());
        Wind wind = state.wind(source.getLevel());
        if (wind.strength() == 0) return say(source, "No wind here.");
        return say(source, "Wind blows to the %s (%.0f degrees), strength %.2f%s", wind.compass(), wind.degrees(), wind.strength(),
                state.isWindFixed(source.getLevel()) ? ", fixed by command" : "");
    }

    private static int setWind(CommandSourceStack source, Wind wind) {
        WorldState.get(source.getServer()).fixWind(source.getLevel(), wind);
        return showWind(source);
    }

    private static int showSeason(CommandSourceStack source) {
        WorldState state = WorldState.get(source.getServer());
        int length = AeolianConfig.DAYS_PER_SEASON.get();
        return say(source, "%s, day %d of %d", state.season().name().toLowerCase(Locale.ROOT), Season.dayOfSeason(state.calendarDay(), length), length);
    }

    private static int setSeason(CommandSourceStack source, Season season, int day) {
        WorldState.get(source.getServer()).setSeason(season, day);
        return showSeason(source);
    }

    private static int showTemperature(CommandSourceStack source, BlockPos pos) {
        Climate.Temperature t = Climate.temperature(source.getLevel(), pos);
        return say(source, "%.1f degrees C = biome %.1f, season %+.1f, altitude %+.1f, time of day %+.1f",
                t.total(), t.biome(), t.season(), t.altitude(), t.timeOfDay());
    }

    private static int showBuilt(CommandSourceStack source, BlockPos pos) {
        ServerLevel level = source.getLevel();
        String verdict = PlacedBlocks.isPlaced(level, pos) ? "built (placed by a player)"
                : PlacedBlocks.isBuilt(level, pos) ? "built (part of a structure)" : "natural";
        return say(source, "%s is %s", level.getBlockState(pos).getBlock().getName().getString(), verdict);
    }

    private static int showPerf(CommandSourceStack source) {
        WorkScheduler.Stats stats = AeolianServer.scheduler().stats();
        return say(source, "Aeolian: average %.3f ms, longest %.3f ms per tick over the last %d ticks; %d jobs waiting",
                stats.averageMs(), stats.maxMs(), stats.ticks(), stats.pending());
    }

    /** Writes a picture of the loaded surface around the source: brighter is higher, black is unloaded. */
    private static int heightmap(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        int centerX = SectionPos.blockToSectionCoord(source.getPosition().x);
        int centerZ = SectionPos.blockToSectionCoord(source.getPosition().z);
        int size = (2 * HEIGHTMAP_CHUNKS + 1) * 16;
        int[] heights = new int[size * size];
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        Arrays.fill(heights, Integer.MIN_VALUE);
        for (int i = 0; i < heights.length; i++) {
            int x = i % size;
            int z = i / size;
            LevelChunk chunk = level.getChunkSource().getChunkNow(centerX - HEIGHTMAP_CHUNKS + x / 16, centerZ - HEIGHTMAP_CHUNKS + z / 16);
            if (chunk == null) continue;
            heights[i] = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x % 16, z % 16);
            low = Math.min(low, heights[i]);
            high = Math.max(high, heights[i]);
        }
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < heights.length; i++) {
            if (heights[i] == Integer.MIN_VALUE) continue;
            int shade = 40 + 215 * (heights[i] - low) / Math.max(1, high - low);
            image.setRGB(i % size, i / size, shade << 16 | shade << 8 | shade);
        }
        Path file = source.getServer().getWorldPath(LevelResource.ROOT).resolve(Aeolian.MOD_ID).resolve("heightmap_" + level.getGameTime() + ".png").toAbsolutePath().normalize();
        try {
            Files.createDirectories(file.getParent());
            ImageIO.write(image, "png", file.toFile());
        } catch (IOException e) {
            source.sendFailure(Component.literal("Could not write " + file + ": " + e.getMessage()));
            return 0;
        }
        return say(source, "Surface from y %d to %d, saved to %s", low, high, file);
    }
}
