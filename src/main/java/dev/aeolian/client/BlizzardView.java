package dev.aeolian.client;

import dev.aeolian.Aeolian;
import dev.aeolian.core.Wind;
import dev.aeolian.snow.Blizzard;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jspecify.annotations.Nullable;

/** What a blizzard looks and sounds like: white all around, snow flying sideways and howling wind. */
@EventBusSubscriber(modid = Aeolian.MOD_ID, value = Dist.CLIENT)
final class BlizzardView {
    /** Blocks you can see in the open. */
    private static final float SIGHT = 26;
    private static final float CHANGE_PER_TICK = 0.02F;
    private static final int FLAKES_PER_TICK = 45;
    private static final int FLAKE_REACH = 14;

    /** 0 is clear, 1 is out in the middle of it. */
    private static float strength;
    private static float before;
    private static @Nullable Howl howl;

    private BlizzardView() {}

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null) {
            strength = before = 0;
            return;
        }
        if (minecraft.isPaused()) return;
        Vec3 eye = minecraft.gameRenderer.getMainCamera().position();
        BlockPos pos = BlockPos.containing(eye);
        // Indoors it fades with the daylight.
        float target = Blizzard.blows(level, pos) ? level.getBrightness(LightLayer.SKY, pos) / 15F : 0;
        before = strength;
        strength = Mth.approach(strength, target, CHANGE_PER_TICK);
        if (strength == 0) return;
        if (howl == null || howl.isStopped()) minecraft.getSoundManager().play(howl = new Howl());

        Wind wind = Blizzard.wind(level);
        RandomSource random = level.getRandom();
        for (int i = (int) (FLAKES_PER_TICK * strength); i > 0; i--) {
            // Mostly upwind, so they fly past.
            double x = eye.x + random.nextInt(-FLAKE_REACH, FLAKE_REACH + 1) + random.nextDouble() - 5 * wind.dx();
            double y = eye.y + random.nextInt(-3, 8) + random.nextDouble();
            double z = eye.z + random.nextInt(-FLAKE_REACH, FLAKE_REACH + 1) + random.nextDouble() - 5 * wind.dz();
            if (y < level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z))) continue;
            level.addParticle(ParticleTypes.SNOWFLAKE, x, y, z, wind.dx() * 0.7, -0.05, wind.dz() * 0.7);
        }
    }

    private static float strength(double partialTick) {
        return Mth.lerp((float) partialTick, before, strength);
    }

    @SubscribeEvent
    static void onFog(ViewportEvent.RenderFog event) {
        float amount = strength(event.getPartialTick());
        if (amount == 0 || event.getType() != FogType.ATMOSPHERIC) return;
        FogData fog = event.getFogData();
        fog.environmentalStart = Mth.lerp(amount, fog.environmentalStart, 0);
        fog.environmentalEnd = near(amount, fog.environmentalEnd);
        fog.skyEnd = near(amount, fog.skyEnd);
        fog.cloudEnd = near(amount, fog.cloudEnd);
    }

    /** Far fog has to come closer by the same factor each tick, or it would seem to jump at the end. */
    private static float near(float amount, float usual) {
        return usual <= SIGHT ? usual : (float) (usual * Math.pow(SIGHT / usual, amount));
    }

    @SubscribeEvent
    static void onFogColor(ViewportEvent.ComputeFogColor event) {
        float amount = strength(event.getPartialTick());
        if (amount == 0 || Minecraft.getInstance().gameRenderer.getMainCamera().getFluidInCamera() != FogType.NONE) return;
        float white = Math.min(1, Math.max(event.getRed(), Math.max(event.getGreen(), event.getBlue())) * 1.15F);
        event.setRed(Mth.lerp(amount, event.getRed(), white * 0.94F));
        event.setGreen(Mth.lerp(amount, event.getGreen(), white * 0.97F));
        event.setBlue(Mth.lerp(amount, event.getBlue(), white));
    }

    private static final class Howl extends AbstractTickableSoundInstance {
        private Howl() {
            super(SoundEvents.ELYTRA_FLYING, SoundSource.WEATHER, SoundInstance.createUnseededRandom());
            looping = true;
            relative = true;
            volume = 0.01F;
        }

        @Override
        public void tick() {
            if (strength == 0) {
                stop();
                return;
            }
            // Gusts.
            double seconds = System.nanoTime() / 1e9;
            float gust = (float) (Math.sin(seconds * 0.9) * 0.5 + Math.sin(seconds * 0.37) * 0.5);
            volume = strength * (0.5F + 0.2F * gust);
            pitch = 0.75F + 0.12F * gust;
        }
    }
}
