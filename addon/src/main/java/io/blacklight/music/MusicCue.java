package io.blacklight.music;

import java.util.List;
import java.util.Locale;
import net.minecraft.resources.ResourceLocation;

/**
 * Situational soundtrack cues for Blacklight: Ascension (8 slots including Title Menu).
 * Sound events are registered by the mod; audio tracks are supplied by external
 * music resource packs so the mod jar stays lightweight and degrades silently to
 * vanilla music whenever no music pack is equipped.
 */
public enum MusicCue {
    TITLE_MENU("music.menu", "menu", 25, 40, 4, true),
    CITY_EXPLORE("music.explore.city", "city", 50, 80, 20, true),
    RED_ZONE("music.explore.red_zone", "red_zone", 100, 100, 20, true),
    STEALTH("music.stealth", "stealth", 200, 100, 16, true),
    HIVE("music.hive", "hive", 300, 120, 16, true),
    ALERT_CHASE("music.alert_chase", "alert_chase", 400, 120, 8, false),
    HORDE_WAR("music.horde_war", "horde_war", 500, 140, 14, false),
    BOSS("music.boss.greene", "boss", 600, 160, 6, false);

    private final String eventPath;
    private final String commandName;
    private final int priority;
    private final int minHoldTicks;
    private final int escalateDebounceTicks;
    private final boolean calmAmbient;
    private final ResourceLocation location;

    MusicCue(String eventPath, String commandName, int priority, int minHoldTicks,
             int escalateDebounceTicks, boolean calmAmbient) {
        this.eventPath = eventPath;
        this.commandName = commandName;
        this.priority = priority;
        this.minHoldTicks = minHoldTicks;
        this.escalateDebounceTicks = escalateDebounceTicks;
        this.calmAmbient = calmAmbient;
        this.location = ResourceLocation.fromNamespaceAndPath(BlacklightMusicAddonMod.SOUND_NAMESPACE, eventPath);
    }

    public String eventPath() {
        return eventPath;
    }

    public String commandName() {
        return commandName;
    }

    public int priority() {
        return priority;
    }

    public int minHoldTicks() {
        return minHoldTicks;
    }

    public int escalateDebounceTicks() {
        return escalateDebounceTicks;
    }

    /** Calm exploration/menu/stealth cues insert a brief breather between playlist songs; combat cues stay relentless. */
    public boolean calmAmbient() {
        return calmAmbient;
    }

    public ResourceLocation location() {
        return location;
    }

    public String translationKey() {
        return "music.blacklight.cue." + commandName;
    }

    /**
     * Graceful fallback chain when a user-provided resource pack populates only a subset of cues.
     */
    public List<MusicCue> fallbackChain() {
        return switch (this) {
            case TITLE_MENU -> List.of(TITLE_MENU, CITY_EXPLORE);
            case BOSS -> List.of(BOSS, HORDE_WAR, ALERT_CHASE, RED_ZONE, CITY_EXPLORE);
            case HORDE_WAR -> List.of(HORDE_WAR, ALERT_CHASE, RED_ZONE, CITY_EXPLORE);
            case ALERT_CHASE -> List.of(ALERT_CHASE, HORDE_WAR, RED_ZONE, CITY_EXPLORE);
            case HIVE -> List.of(HIVE, RED_ZONE, CITY_EXPLORE);
            case STEALTH -> List.of(STEALTH, RED_ZONE, CITY_EXPLORE);
            case RED_ZONE -> List.of(RED_ZONE, CITY_EXPLORE);
            case CITY_EXPLORE -> List.of(CITY_EXPLORE);
        };
    }

    public static MusicCue fromCommandName(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        for (MusicCue cue : values()) {
            if (cue.commandName.equals(norm) || cue.name().toLowerCase(Locale.ROOT).equals(norm) || cue.eventPath.equals(norm)) {
                return cue;
            }
        }
        return null;
    }
}
