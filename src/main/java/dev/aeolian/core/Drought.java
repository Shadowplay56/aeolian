package dev.aeolian.core;

/**
 * How dry the land is, counted in dry days. A day of midsummer without rain is one more, rain takes them away again, and so does the cold half of the year.
 * Places where it never rains follow the calendar alone.
 */
public final class Drought {
    /** Share of the time it rains in the game's own weather. For days nobody has seen. */
    static final double USUAL_RAIN = 0.16;
    private static final double STEP = 0.25;

    private Drought() {}

    /**
     * @param warmth 1 in midsummer, 0 in the middle of spring and autumn, negative in winter
     * @param rain   share of these days with rain
     * @param wets   how many dry days a day of rain takes away
     */
    static double after(double dryDays, double days, double warmth, double rain, double wets, double most) {
        return Math.clamp(dryDays + days * (warmth - rain * wets), 0, most);
    }

    interface Warmth {
        double at(double calendarDay);
    }

    /** The same for a long time with the usual weather. */
    static double afterLong(double dryDays, double from, double to, Warmth warmth, double wets, double most) {
        for (double day = from; day < to; day += STEP) dryDays = after(dryDays, Math.min(STEP, to - day), warmth.at(day), USUAL_RAIN, wets, most);
        return dryDays;
    }

    /** From 0 to 1 where it never rains: dry from the middle of summer on, and wet again by the end of autumn. */
    static double withoutRain(double calendarDay, int daysPerSeason) {
        double year = calendarDay / daysPerSeason;
        double sinceSpring = year - 4 * Math.floor(year / 4) - 1;
        return Math.clamp(Math.min(2 * sinceSpring, 2 - sinceSpring), 0, 1);
    }
}
