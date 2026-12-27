package dev.aeolian.core;

import dev.aeolian.core.AeolianConfig.Part;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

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
        // Vanilla biomes run from about -0.7 to 2 and switch from rain to snow at 0.15. This puts that point at 0 degrees and plains at 16.
        double biome = (level.getBiome(pos).value().getBaseTemperature() - 0.15) * 25;
        if (!AeolianConfig.simulates(level)) return new Temperature(biome, 0, 0, 0);

        AeolianConfig.Preset preset = AeolianConfig.preset();
        double season = AeolianConfig.enabled(Part.SEASONS)
                ? Season.blend(calendarDay, AeolianConfig.DAYS_PER_SEASON.get(), preset.spring.get(), preset.summer.get(), preset.autumn.get(), preset.winter.get())
                : 0;
        double altitude = -Math.max(0, pos.getY() - level.getSeaLevel()) * preset.coolingPer100Blocks.get() / 100;
        double timeOfDay = preset.dayNight.get() * Math.sin(2 * Math.PI * calendarDay);
        return new Temperature(biome, season, altitude, timeOfDay);
    }
}
