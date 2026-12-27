package dev.aeolian.snow;

import dev.aeolian.Aeolian;
import dev.aeolian.core.AeolianConfig;
import dev.aeolian.core.Climate;
import dev.aeolian.core.Wind;
import dev.aeolian.core.WorldState;
import io.netty.buffer.ByteBuf;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** Snowfall in strong wind. */
public final class Blizzard {
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Aeolian.MOD_ID);
    private static final StreamCodec<ByteBuf, Wind> WIND_CODEC = StreamCodec.composite(ByteBufCodecs.DOUBLE, Wind::degrees, ByteBufCodecs.DOUBLE, Wind::strength, Wind::new);
    /** The wind on a level, for the clients. It moves in small steps. */
    private static final Supplier<AttachmentType<Wind>> WIND = ATTACHMENTS.register("wind", () -> AttachmentType.builder(() -> Wind.CALM).sync(WIND_CODEC).build());
    private static final double STEP = 0.02;

    private Blizzard() {}

    static void register(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
    }

    public static void showWind(ServerLevel level) {
        Wind wind = WorldState.get(level.getServer()).wind(level);
        Wind shown = wind(level);
        if (Math.abs(wind.strength() - shown.strength()) + Math.abs(wind.dx() - shown.dx()) + Math.abs(wind.dz() - shown.dz()) >= STEP) level.setData(WIND, wind);
    }

    /** The wind the players see. */
    public static Wind wind(Level level) {
        Wind wind = level.getExistingDataOrNull(WIND);
        return wind == null ? Wind.CALM : wind;
    }

    /** Whether a blizzard blows right here. Not below a roof. */
    public static boolean isAt(Level level, BlockPos pos) {
        return isStrong(level) && level.precipitationAt(pos) == Biome.Precipitation.SNOW;
    }

    /** Whether one blows outside, for somebody here. */
    public static boolean blows(Level level, BlockPos pos) {
        return isStrong(level) && level.isRaining() && Climate.precipitation(level, pos, level.getBiome(pos).value().getPrecipitationAt(pos, level.getSeaLevel())) == Biome.Precipitation.SNOW;
    }

    private static boolean isStrong(Level level) {
        return wind(level).strength() >= AeolianConfig.preset().blizzardWind.get();
    }
}
