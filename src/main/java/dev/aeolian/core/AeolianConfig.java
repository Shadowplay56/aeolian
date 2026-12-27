package dev.aeolian.core;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.ModConfigSpec;

/** The one server config. Every balance number belongs in a {@link Preset}, never in code. */
public final class AeolianConfig {
    /** The independent parts of the mod. Each can be switched off, and the others must cope with that. */
    public enum Part { WIND, SEASONS, SNOW, FIRE, WATER, EARLYGAME, ANIMALS, CAVES, BODY }

    /** One difficulty. A harsher one is a second instance with other defaults. */
    public static final class Preset {
        public final ModConfigSpec.DoubleValue spring;
        public final ModConfigSpec.DoubleValue summer;
        public final ModConfigSpec.DoubleValue autumn;
        public final ModConfigSpec.DoubleValue winter;
        public final ModConfigSpec.DoubleValue dayNight;
        public final ModConfigSpec.DoubleValue coolingPer100Blocks;
        public final ModConfigSpec.IntValue villagerDigSeconds;
        public final ModConfigSpec.DoubleValue bushesPerChunk;
        public final ModConfigSpec.DoubleValue cactiPerChunk;
        public final ModConfigSpec.DoubleValue badlandsBushesPerChunk;
        public final ModConfigSpec.DoubleValue badlandsCactiPerChunk;
        public final ModConfigSpec.IntValue plantStillDays;
        public final ModConfigSpec.IntValue plantRegrowDays;

        private Preset(ModConfigSpec.Builder builder, String name) {
            builder.push(name);
            builder.comment("Degrees Celsius added in the middle of each season; in between, the value changes smoothly.").push("temperature");
            spring = builder.defineInRange("spring", 0.0, -100, 100);
            summer = builder.defineInRange("summer", 10.0, -100, 100);
            autumn = builder.defineInRange("autumn", 0.0, -100, 100);
            winter = builder.defineInRange("winter", -24.0, -100, 100);
            dayNight = builder.comment("Noon is this much warmer than the day's average, midnight this much colder.").defineInRange("dayNight", 4.0, 0, 50);
            coolingPer100Blocks = builder.comment("Every 100 blocks above sea level are this much colder.").defineInRange("coolingPer100Blocks", 8.0, 0, 100);
            builder.pop();
            builder.push("villages");
            villagerDigSeconds = builder.comment("Seconds a villager needs to shovel one block of sand away from a blocked door.").defineInRange("digSeconds", 5, 1, 3600);
            builder.pop();
            builder.comment("Dead bushes and cacti come back on natural desert sand that lies still.").push("desertPlants");
            bushesPerChunk = builder.comment("They stop at about this many dead bushes per desert chunk. The defaults are what new land has.").defineInRange("bushesPerChunk", 1.3, 0, 64);
            cactiPerChunk = builder.defineInRange("cactiPerChunk", 0.2, 0, 64);
            badlandsBushesPerChunk = builder.defineInRange("badlandsBushesPerChunk", 11.7, 0, 64);
            badlandsCactiPerChunk = builder.defineInRange("badlandsCactiPerChunk", 0.06, 0, 64);
            plantStillDays = builder.comment("They only grow where the sand has not moved for this many days.").defineInRange("stillDays", 8, 0, 1000);
            plantRegrowDays = builder.comment("Days an empty chunk needs to regrow all of them.").defineInRange("regrowDays", 12, 1, 10000);
            builder.pop(2);
        }
    }

    public static final ModConfigSpec SPEC;

    private static final Map<Part, ModConfigSpec.BooleanValue> PARTS = new EnumMap<>(Part.class);
    private static final ModConfigSpec.ConfigValue<List<? extends String>> DIMENSIONS;
    private static final ModConfigSpec.ConfigValue<String> PRESET;
    private static final Map<String, Preset> PRESETS = new HashMap<>();

    public static final ModConfigSpec.DoubleValue TICK_BUDGET_MS;
    public static final ModConfigSpec.IntValue DAYS_PER_SEASON;
    public static final ModConfigSpec.DoubleValue WIND_DRIFT;
    public static final ModConfigSpec.DoubleValue WIND_WOBBLE;
    public static final ModConfigSpec.DoubleValue WIND_STRENGTH;
    public static final ModConfigSpec.DoubleValue WIND_STRENGTH_VARIATION;
    public static final ModConfigSpec.DoubleValue DUNE_SWEEPS_PER_DAY;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        DIMENSIONS = builder.comment("Dimensions with wind, seasons and moving sand.")
                .defineListAllowEmpty("dimensions", List.of("minecraft:overworld"), () -> "minecraft:overworld",
                        entry -> entry instanceof String name && Identifier.tryParse(name) != null);
        TICK_BUDGET_MS = builder.comment("Most milliseconds per tick for all of Aeolian's world changes together. Work that doesn't fit waits.")
                .defineInRange("tickBudgetMs", 3.0, 0.1, 50);
        DAYS_PER_SEASON = builder.defineInRange("daysPerSeason", 24, 1, 1000);

        builder.comment("Switch whole parts of the mod on or off.").push("modules");
        for (Part part : Part.values()) {
            PARTS.put(part, builder.define(part.name().toLowerCase(Locale.ROOT), true));
        }
        builder.pop();

        builder.push("wind");
        WIND_DRIFT = builder.comment("Degrees the prevailing wind drifts to either side over a year.").defineInRange("driftDegrees", 30.0, 0, 180);
        WIND_WOBBLE = builder.comment("Degrees it wobbles to either side within a few days.").defineInRange("wobbleDegrees", 20.0, 0, 90);
        WIND_STRENGTH = builder.comment("Average strength, 0 (calm) to 1 (storm).").defineInRange("strength", 0.6, 0, 1);
        WIND_STRENGTH_VARIATION = builder.defineInRange("strengthVariation", 0.3, 0, 1);
        DUNE_SWEEPS_PER_DAY = builder.comment("How fast dunes move: the chances per day each column of sand gets to move in average wind. Stronger wind moves more.")
                .defineInRange("duneSweepsPerDay", 0.5, 0, 100);
        builder.pop();

        PRESET = builder.comment("Which set of balance numbers below is used.")
                .define("preset", "normal", name -> name instanceof String && PRESETS.containsKey(name));
        builder.push("presets");
        PRESETS.put("normal", new Preset(builder, "normal"));
        builder.pop();
        SPEC = builder.build();
    }

    private AeolianConfig() {}

    public static boolean enabled(Part part) {
        return PARTS.get(part).get();
    }

    public static ModConfigSpec.BooleanValue toggle(Part part) {
        return PARTS.get(part);
    }

    public static boolean simulates(Level level) {
        return DIMENSIONS.get().contains(level.dimension().identifier().toString());
    }

    /** Every setting that is not at its default, as "wind.strength = 0.5 (default 0.6)". */
    public static List<String> changedSettings() {
        List<String> changed = new ArrayList<>();
        collectChanges(SPEC.getValues(), changed);
        return changed;
    }

    private static void collectChanges(UnmodifiableConfig section, List<String> changed) {
        for (Object entry : section.valueMap().values()) {
            if (entry instanceof UnmodifiableConfig inner) {
                collectChanges(inner, changed);
            } else if (entry instanceof ModConfigSpec.ConfigValue<?> value && !value.get().equals(value.getDefault())) {
                changed.add(String.join(".", value.getPath()) + " = " + value.get() + " (default " + value.getDefault() + ")");
            }
        }
    }

    public static Preset preset() {
        return PRESETS.get(PRESET.get());
    }
}
