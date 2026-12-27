package dev.aeolian.snow;

import java.util.function.DoubleUnaryOperator;

/**
 * What a stretch of days does to snow and ice. It only needs the temperature, so a place nobody visited for months can be worked
 * out at once. A place is given by its average temperature over the year without its seasons, in degrees Celsius.
 */
public final class SnowYear {
    private final double[] seasons;
    /** Days per entry of {@link #seasons}, at most one. */
    private final double step;

    /** @param season what the season adds on a calendar day */
    public SnowYear(DoubleUnaryOperator season, double from, double to) {
        seasons = new double[(int) Math.max(1, Math.ceil(to - from))];
        step = Math.max(0, to - from) / seasons.length;
        for (int i = 0; i < seasons.length; i++) seasons[i] = season.applyAsDouble(from + (i + 0.5) * step);
    }

    /**
     * How deep the snow is after these days.
     *
     * @param layers how deep it was before
     * @param fall layers that fall on a day when it freezes
     * @param settleDays snow packs down to about a third within this time, so it never grows without end
     * @param melt layers that melt per day and degree above freezing
     */
    public double snow(double layers, double place, double fall, double settleDays, double melt) {
        double packed = Math.exp(-step / settleDays);
        for (double season : seasons) {
            double degrees = place + season;
            layers = Math.max(0, layers + (degrees < 0 ? fall : -melt * degrees) * step) * packed;
        }
        return layers;
    }

    /** How hard it froze: degrees below zero added up over the days. Warm days take them away again, this many times faster. */
    public double frost(double place, double thaw, double most) {
        double frost = 0;
        for (double season : seasons) {
            double degrees = place + season;
            frost = Math.clamp(frost - degrees * step * (degrees > 0 ? thaw : 1), 0, most);
        }
        return frost;
    }
}
