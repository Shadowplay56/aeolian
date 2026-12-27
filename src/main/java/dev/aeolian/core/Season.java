package dev.aeolian.core;

public enum Season {
    SPRING, SUMMER, AUTUMN, WINTER;

    public static Season of(double calendarDay, int daysPerSeason) {
        return values()[(int) Math.floorMod((long) Math.floor(calendarDay / daysPerSeason), 4L)];
    }

    /** Day within the season, starting at 1. */
    public static int dayOfSeason(double calendarDay, int daysPerSeason) {
        return (int) Math.floorMod((long) Math.floor(calendarDay), (long) daysPerSeason) + 1;
    }

    /**
     * Mixes four mid-season values into one smooth curve: each value is reached in the middle of its season
     * and the curve runs straight between them, so nothing jumps when a season changes.
     */
    public static double blend(double calendarDay, int daysPerSeason, double spring, double summer, double autumn, double winter) {
        double[] mid = {spring, summer, autumn, winter};
        double position = calendarDay / daysPerSeason - 0.5;
        double from = Math.floor(position);
        double a = mid[(int) Math.floorMod((long) from, 4L)];
        double b = mid[(int) Math.floorMod((long) from + 1, 4L)];
        return a + (b - a) * (position - from);
    }
}
