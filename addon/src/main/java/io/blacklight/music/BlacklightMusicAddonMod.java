package io.blacklight.music;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;

/**
 * Standalone client-side NeoForge 1.21.1 companion addon for Blacklight: Ascension.
 * Registers the 8 situational soundtrack SoundEvents under the "blacklight" sound namespace
 * so external BGM resource packs work out of the box alongside Blacklight 8.0 (1.2.0+).
 */
@Mod(value = BlacklightMusicAddonMod.MOD_ID, dist = Dist.CLIENT)
public final class BlacklightMusicAddonMod {
    public static final String MOD_ID = "blacklight_music";
    public static final String SOUND_NAMESPACE = "blacklight";

    public BlacklightMusicAddonMod(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, MusicClientConfig.SPEC, "blacklight-music-client.toml");
        ModMusicSounds.register(modBus);
    }
}
