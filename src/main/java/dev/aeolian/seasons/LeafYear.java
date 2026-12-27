package dev.aeolian.seasons;

/**
 * What leaves do at one moment of the year. They follow the temperature of their place and not the date, so the change starts on
 * the mountain tops and moves downhill. The date only tells whether it is getting colder or warmer.
 *
 * <p>All methods take the average temperature of a place over the year without its seasons, in degrees Celsius.
 *
 * @param season what the season adds right now
 * @param summer what it adds in the middle of summer, and
 * @param winter in the middle of winter
 */
public record LeafYear(double season, boolean warming, double summer, double winter, Thresholds at) {
    /** Below {@code turn} leaves start to change colour, below {@code fall} they start to fall, and below {@code fallen} all are gone. They come back between {@code bud} and {@code leafy}. */
    public record Thresholds(double turn, double fall, double fallen, double bud, double leafy) {}

    /** Trees keep their leaves until it is this much colder than in the middle of summer, however cold the place is, */
    private static final double SUMMER_MARGIN = 3;
    /** but in ever colder places this shrinks towards 1, or above some height all trees would turn on the same day. */
    private static final double LEAST_MARGIN = 1;
    /** Young leaves are bright until it is this much warmer. */
    private static final double YOUNG = 5;

    /** Position in the year, 0 to 4 seasons: from midwinter to midsummer it gets warmer. */
    public static boolean isWarming(double calendarDay, int daysPerSeason) {
        double seasons = calendarDay / daysPerSeason;
        seasons -= 4 * Math.floor(seasons / 4);
        return seasons < 1.5 || seasons >= 3.5;
    }

    /** Trees in cold places are used to the cold: everything happens this many degrees lower. */
    private double hardiness(double place) {
        double missing = Math.max(0, at.turn + SUMMER_MARGIN - (place + summer));
        return missing - (SUMMER_MARGIN - LEAST_MARGIN) * (1 - Math.exp(-missing / 8));
    }

    /** From 0, green, to 1, full autumn colour. Where winters are so mild that leaves stay on, they turn green again at midwinter. */
    public double turned(double place) {
        return warming ? 0 : part(at.turn - hardiness(place) - place - season, at.turn - at.fall);
    }

    /** The share of leaves that are gone, 0 to 1. */
    public double bare(double place) {
        double hardiness = hardiness(place);
        double coldest = place + winter;
        double mostBare = part(at.fall - hardiness - (warming ? coldest : place + season), at.fall - at.fallen);
        if (!warming) return mostBare;
        double budding = Math.max(at.bud - hardiness, coldest);
        return mostBare * part(budding + at.leafy - at.bud - place - season, at.leafy - at.bud);
    }

    /** From 1, just out, to 0, grown. */
    public double young(double place) {
        if (!warming) return 0;
        return part(at.leafy - hardiness(place) + YOUNG - place - season, YOUNG) * part(at.fall - hardiness(place) - place - winter, at.fall - at.fallen);
    }

    private static double part(double value, double whole) {
        return whole > 0 ? Math.clamp(value / whole, 0, 1) : value > 0 ? 1 : 0;
    }
}
