package dev.aeolian.client;

import dev.aeolian.Aeolian;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.config.ModConfigs;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.ModConfigSpec;

/** What each player decides for themselves. Also in the game, under Mods. */
@Mod(value = Aeolian.MOD_ID, dist = Dist.CLIENT)
public final class ClientConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    static final ModConfigSpec.BooleanValue GORE = BUILDER.comment("Red stains and red meat on a carcass. Off: brown stains, and the carcass only gets thinner.").define("gore", true);
    private static final ModConfigSpec SPEC = BUILDER.build();

    public ClientConfig(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, SPEC);
        container.registerExtensionPoint(IConfigScreenFactory.class, ClientConfig::screen);
    }

    /** Only this file. The balance of the server is over a hundred numbers, which are explained in their own file. */
    private static Screen screen(ModContainer container, Screen parent) {
        ModConfig config = ModConfigs.getModConfigs(Aeolian.MOD_ID).stream().filter(file -> file.getType() == ModConfig.Type.CLIENT).findFirst().orElseThrow();
        return new ConfigurationScreen.ConfigurationSectionScreen(parent, ModConfig.Type.CLIENT, config, Component.literal(container.getModInfo().getDisplayName()));
    }

    static boolean gore() {
        return SPEC.isLoaded() && GORE.get();
    }
}
