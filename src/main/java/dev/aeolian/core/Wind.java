package dev.aeolian.core;

import java.util.Random;

/**
 * @param degrees  where the wind blows TO, as a player's yaw: 0 south, 90 west, 180 north, 270 east
 * @param strength 0 calm to 1 storm
 */
public record Wind(double degrees, double strength) {
    public static final Wind CALM = new Wind(0, 0);

    private static final String[] COMPASS = {"south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"};

    public Wind {
        degrees = degrees - 360 * Math.floor(degrees / 360);
        strength = Math.clamp(strength, 0, 1);
    }

    /**
     * One prevailing direction per world seed. It drifts slowly over the year and wobbles over a few days.
     * Everything is a sum of sines, so it can never jump.
     */
    public static Wind prevailing(long seed, double day, double yearDays, double driftDegrees, double wobbleDegrees,
                                  double meanStrength, double strengthVariation) {
        Random random = new Random(seed);
        double base = random.nextDouble() * 360;
        double drift = driftDegrees * wave(day / yearDays, random);
        double wobble = wobbleDegrees * (0.6 * wave(day / 5.3, random) + 0.4 * wave(day / 2.1, random));
        return new Wind(base + drift + wobble, meanStrength + strengthVariation * wave(day / 3.7, random));
    }

    private static double wave(double turns, Random random) {
        return Math.sin(2 * Math.PI * (turns + random.nextDouble()));
    }

    public double dx() {
        return -Math.sin(Math.toRadians(degrees)) + 0.0;
    }

    public double dz() {
        return Math.cos(Math.toRadians(degrees));
    }

    public String compass() {
        return COMPASS[(int) Math.round(degrees / 45) % 8];
    }
}
