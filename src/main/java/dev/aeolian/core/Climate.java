package dev.aeolian.core;

import dev.aeolian.core.AeolianConfig.Part;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;

/** The only source of temperature. Snow, ice, leaves, crops and players all read this. Water freezes at 0. */
public final class Climate {
    /** Degrees Celsius, split by cause so /aeolian debug temperature can explain itself. */
    public record Temperature(double biome, double season, double altitude, double timeOfDay) {
        public double total() {
            return biome + season + altitude + timeOfDay;
        }
    }

    private Climate() {}

    public static Temperature temperature(ServerLevel level, BlockPos pos) {
        return temperature(level, pos, WorldState.get(level.getServer()).calendarDay());
    }

    /** @param calendarDay see {@link WorldState#calendarDay()} */
    public static Temperature temperature(ServerLevel level, BlockPos pos, double calendarDay) {
        double biome = biome(level.getBiome(pos).value().getBaseTemperature());
        if (!AeolianConfig.simulates(level)) return new Temperature(biome, 0, 0, 0);
        double timeOfDay = AeolianConfig.preset().dayNight.get() * Math.sin(2 * Math.PI * calendarDay);
        return new Temperature(biome, season(calendarDay), altitude(pos.getY(), level.getSeaLevel()), timeOfDay);
    }

    /** What the season adds, the same everywhere. */
    public static double season(double calendarDay) {
        if (!AeolianConfig.enabled(Part.SEASONS)) return 0;
        AeolianConfig.Preset preset = AeolianConfig.preset();
        return Season.blend(calendarDay, AeolianConfig.DAYS_PER_SEASON.get(), preset.spring.get(), preset.summer.get(), preset.autumn.get(), preset.winter.get());
    }

    /** The part that never changes: biome and altitude. With {@link #season} it gives the average of a day. */
    public static double place(ServerLevel level, Biome biome, int y) {
        return place(biome.getBaseTemperature(), y, level.getSeaLevel());
    }

    /** The same for clients, which only know a blend of the biomes around. */
    public static double place(double biomeTemperature, int y, int seaLevel) {
        return biome(biomeTemperature) + altitude(y, seaLevel);
    }

    /** Vanilla biomes run from about -0.7 to 2 and switch from rain to snow at 0.15. This puts that point at 0 degrees and plains at 16. */
    private static double biome(double vanilla) {
        return (vanilla - 0.15) * 25;
    }

    private static double altitude(int y, int seaLevel) {
        return -Math.max(0, y - seaLevel) * AeolianConfig.preset().coolingPer100Blocks.get() / 100;
    }
}
