package io.blacklight.music;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Independent client-only configuration for Blacklight's dynamic soundtrack director.
 * Persisted to blacklight-music-client.toml so it never collides with visual/HUD configs.
 */
public final class MusicClientConfig {
    public enum ScopeMode {
        /** Play Blacklight soundtrack whenever any Blacklight music resource pack is loaded. */
        ALWAYS,
        /** Only take over soundtrack in Prototype mode, Blacklight cities, or active threats. */
        PROTOTYPE_OR_CRISIS
    }

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.DoubleValue VOLUME;
    public static final ModConfigSpec.EnumValue<ScopeMode> SCOPE;
    public static final ModConfigSpec.BooleanValue PLAY_ON_TITLE_SCREEN;
    public static final ModConfigSpec.IntValue CROSSFADE_TICKS;
    public static final ModConfigSpec.IntValue AMBIENT_TRACK_GAP_TICKS;
    public static final ModConfigSpec.BooleanValue SUPPRESS_VANILLA_MUSIC;
    public static final ModConfigSpec.BooleanValue YIELD_TO_JUKEBOX;
    public static final ModConfigSpec.BooleanValue SIREN_DUCKING;
    public static final ModConfigSpec.BooleanValue SHOW_NOW_PLAYING;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("music");
        ENABLED = b.comment("Enable Blacklight dynamic situational soundtrack when a music resource pack is installed.")
                .define("enabled", true);
        VOLUME = b.comment("Master volume multiplier for Blacklight soundtrack (0.0 - 1.0, scaled by Minecraft Music slider).")
                .defineInRange("volume", 0.78D, 0.0D, 1.0D);
        SCOPE = b.comment("ALWAYS: play Blacklight exploration BGM in any world when a music pack is loaded. PROTOTYPE_OR_CRISIS: only play when infected/Prototype, in Futian/LA, or during active Blacklight threats.")
                .defineEnum("scope", ScopeMode.ALWAYS);
        PLAY_ON_TITLE_SCREEN = b.comment("Play the Blacklight Main Menu theme (music.menu) on the Minecraft title/menu screens when a music pack is loaded.")
                .define("playOnTitleScreen", true);
        CROSSFADE_TICKS = b.comment("Crossfade duration in client ticks (20 ticks = 1 second) when switching music moods.")
                .defineInRange("crossfadeTicks", 45, 10, 200);
        AMBIENT_TRACK_GAP_TICKS = b.comment("Natural silence breather in ticks between consecutive tracks in calm exploration/stealth/menu slots (0 - 600; 100 = 5s). Combat/Boss cues always play with zero gap.")
                .defineInRange("ambientTrackGapTicks", 100, 0, 600);
        SUPPRESS_VANILLA_MUSIC = b.comment("Suppress vanilla Minecraft background music while a Blacklight music track is actively playing.")
                .define("suppressVanillaMusic", true);
        YIELD_TO_JUKEBOX = b.comment("Automatically fade out Blacklight BGM while a Minecraft Jukebox record is playing nearby.")
                .define("yieldToJukebox", true);
        SIREN_DUCKING = b.comment("Gently duck Blacklight BGM (-2.8 dB) while loud nearby emergency sirens or checkpoint alarms are actively audible.")
                .define("sirenDucking", true);
        SHOW_NOW_PLAYING = b.comment("Show a subtle action-bar notice whenever the dynamic soundtrack transitions to a new mood.")
                .define("showNowPlayingNotice", false);
        b.pop();
        SPEC = b.build();
    }

    private MusicClientConfig() {}

    public static boolean isLoaded() {
        return SPEC.isLoaded();
    }

    public static boolean enabled() {
        return !isLoaded() || ENABLED.get();
    }

    public static float volume() {
        double v = isLoaded() ? VOLUME.get() : 0.78D;
        return (float) Math.clamp(v, 0.0D, 1.0D);
    }

    public static ScopeMode scope() {
        return isLoaded() ? SCOPE.get() : ScopeMode.ALWAYS;
    }

    public static boolean playOnTitleScreen() {
        return !isLoaded() || PLAY_ON_TITLE_SCREEN.get();
    }

    public static int crossfadeTicks() {
        return isLoaded() ? Math.clamp(CROSSFADE_TICKS.get(), 10, 200) : 45;
    }

    public static int ambientTrackGapTicks() {
        return isLoaded() ? Math.clamp(AMBIENT_TRACK_GAP_TICKS.get(), 0, 600) : 100;
    }

    public static boolean suppressVanillaMusic() {
        return !isLoaded() || SUPPRESS_VANILLA_MUSIC.get();
    }

    public static boolean yieldToJukebox() {
        return !isLoaded() || YIELD_TO_JUKEBOX.get();
    }

    public static boolean sirenDucking() {
        return !isLoaded() || SIREN_DUCKING.get();
    }

    public static boolean showNowPlaying() {
        return isLoaded() && SHOW_NOW_PLAYING.get();
    }

    public static void saveIfLoaded() {
        if (isLoaded()) {
            SPEC.save();
        }
    }
}
