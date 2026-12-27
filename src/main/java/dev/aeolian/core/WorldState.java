package dev.aeolian.core;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig.Part;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/** Aeolian's calendar and wind, saved with the world. */
public final class WorldState extends SavedData {
    private static final int TICKS_PER_DAY = 24000;

    private static final Codec<Wind> WIND_CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.DOUBLE.fieldOf("degrees").forGetter(Wind::degrees),
            Codec.DOUBLE.fieldOf("strength").forGetter(Wind::strength)
    ).apply(i, Wind::new));

    public static final Codec<WorldState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.fieldOf("days").forGetter(state -> state.days),
            Codec.LONG.fieldOf("clock_day").forGetter(state -> state.clockDay),
            Codec.LONG.fieldOf("season_shift").forGetter(state -> state.seasonShift),
            Codec.unboundedMap(Level.RESOURCE_KEY_CODEC, WIND_CODEC).fieldOf("fixed_wind").forGetter(state -> state.fixedWind),
            Codec.DOUBLE.optionalFieldOf("wind_shift", 0.0).forGetter(state -> state.windShift)
    ).apply(i, WorldState::new));

    private static final SavedDataType<WorldState> TYPE = new SavedDataType<>(Aeolian.id("world"), WorldState::new, CODEC);

    /** Days passed since Aeolian first ran in this world. Never goes back. */
    private long days;
    /** The game clock's day when we last looked, or -1 before the first look. */
    private long clockDay;
    /** Days added by /aeolian season set. */
    private long seasonShift;
    private final Map<ResourceKey<Level>, Wind> fixedWind;
    /** Days added to the wind's clock by /aeolian simulate. The calendar doesn't follow. */
    private double windShift;
    private double dayFraction;

    public WorldState() {
        this(0, -1, 0, Map.of(), 0);
    }

    private WorldState(long days, long clockDay, long seasonShift, Map<ResourceKey<Level>, Wind> fixedWind, double windShift) {
        this.days = days;
        this.clockDay = clockDay;
        this.seasonShift = seasonShift;
        this.fixedWind = new HashMap<>(fixedWind);
        this.windShift = windShift;
    }

    public static WorldState get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** Follows the game clock. Sleeping and /time add move the calendar on; turning the clock back leaves it alone. */
    public void followClock(long clockTicks) {
        long newDay = Math.floorDiv(clockTicks, TICKS_PER_DAY);
        dayFraction = Math.floorMod(clockTicks, TICKS_PER_DAY) / (double) TICKS_PER_DAY;
        if (newDay == clockDay) return;
        if (clockDay >= 0 && newDay > clockDay) days += newDay - clockDay;
        clockDay = newDay;
        setDirty();
    }

    public long days() {
        return days;
    }

    /** Days passed including the time of day. Only goes back when someone turns the clock back within a day. */
    public double elapsed() {
        return days + dayFraction;
    }

    /** Position in the year, in days; the fraction is the time of day, starting at sunrise. */
    public double calendarDay() {
        return days + seasonShift + dayFraction;
    }

    public Season season() {
        return Season.of(calendarDay(), AeolianConfig.DAYS_PER_SEASON.get());
    }

    /** Moves the calendar forward to the given day (from 1) of the next such season. */
    public void setSeason(Season season, int dayOfSeason) {
        int length = AeolianConfig.DAYS_PER_SEASON.get();
        long target = (long) season.ordinal() * length + Math.min(dayOfSeason, length) - 1;
        seasonShift += Math.floorMod(target - (days + seasonShift), 4L * length);
        setDirty();
    }

    /** The wind's clock in days. Runs with the calendar, but /aeolian simulate moves it on further. */
    public double windDay() {
        return elapsed() + windShift;
    }

    public void advanceWind(double days) {
        windShift += days;
        setDirty();
    }

    public Wind wind(ServerLevel level) {
        return wind(level, windDay());
    }

    /** The wind at any time on its clock. */
    public Wind wind(ServerLevel level, double windDay) {
        if (!AeolianConfig.enabled(Part.WIND) || !AeolianConfig.simulates(level)) return Wind.CALM;
        Wind fixed = fixedWind.get(level.dimension());
        if (fixed != null) return fixed;
        long seed = level.getSeed() ^ level.dimension().identifier().hashCode();
        return Wind.prevailing(seed, windDay, 4.0 * AeolianConfig.DAYS_PER_SEASON.get(), AeolianConfig.WIND_DRIFT.get(),
                AeolianConfig.WIND_WOBBLE.get(), AeolianConfig.WIND_STRENGTH.get(), AeolianConfig.WIND_STRENGTH_VARIATION.get());
    }

    public boolean isWindFixed(ServerLevel level) {
        return fixedWind.containsKey(level.dimension());
    }

    /** Fixes the wind in one dimension, or lets it blow freely again with null. */
    public void fixWind(ServerLevel level, @Nullable Wind wind) {
        if (wind == null) fixedWind.remove(level.dimension());
        else fixedWind.put(level.dimension(), wind);
        setDirty();
    }
}
