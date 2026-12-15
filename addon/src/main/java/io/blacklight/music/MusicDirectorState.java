package io.blacklight.music;

import java.util.function.Predicate;

/**
 * Pure deterministic state machine for Blacklight's dynamic soundtrack director.
 * Keeps all priority arbitration, title-screen playback, jukebox yielding, hysteresis
 * anti-thrash, fallback resolution, and dual-deck smoothstep crossfade math free of
 * Minecraft singletons for fast offline JUnit verification.
 */
public final class MusicDirectorState {
    public static final int DEFAULT_DEESCALATE_DELAY_TICKS = 80;
    public static final int DEFAULT_CROSSFADE_TICKS = 45;
    public static final float SIREN_DUCK_FLOOR = 0.72F;
    public static final float SIREN_DUCK_ATTACK_PER_TICK = 0.02F;
    public static final float SIREN_DUCK_RELEASE_PER_TICK = 0.006F;

    public record Context(
            boolean inWorld,
            boolean onTitleScreen,
            boolean paused,
            boolean enabled,
            boolean playOnTitleScreen,
            boolean jukeboxPlaying,
            boolean alwaysScope,
            boolean prototypeOrInfected,
            boolean inBlacklightCity,
            boolean bossActive,
            boolean hordeWarActive,
            boolean alertOrCombatActive,
            boolean nearHive,
            boolean stealthInfiltration,
            boolean redZone,
            MusicCue forcedCue) {

        public static Context idle() {
            return new Context(false, false, false, false, false, false, true, false, false,
                    false, false, false, false, false, false, null);
        }
    }

    public record Snapshot(
            MusicCue desiredCue,
            MusicCue primaryCue,
            float primaryGain,
            MusicCue outgoingCue,
            float outgoingGain,
            boolean startPrimary,
            boolean demotePrimaryToOutgoing,
            boolean stopOutgoing,
            boolean changedMood) {}

    private MusicCue primaryCue;
    private float primaryProgress;
    private int primaryActiveTicks;

    private MusicCue outgoingCue;
    private float outgoingProgress;

    private MusicCue pendingCandidate;
    private int pendingTicks;

    public void reset() {
        primaryCue = null;
        primaryProgress = 0.0F;
        primaryActiveTicks = 0;
        outgoingCue = null;
        outgoingProgress = 0.0F;
        pendingCandidate = null;
        pendingTicks = 0;
    }

    public MusicCue primaryCue() {
        return primaryCue;
    }

    public MusicCue outgoingCue() {
        return outgoingCue;
    }

    public float primaryGain() {
        return primaryCue == null ? 0.0F : smoothstep(primaryProgress);
    }

    public float outgoingGain() {
        return outgoingCue == null ? 0.0F : smoothstep(outgoingProgress);
    }

    public boolean isSuppressingVanilla() {
        return (primaryCue != null && primaryProgress > 0.001F)
                || (outgoingCue != null && outgoingProgress > 0.001F);
    }

    public static MusicCue evaluateDesired(Context ctx, Predicate<MusicCue> hasTrack) {
        if (ctx == null || !ctx.enabled()) {
            return null;
        }
        if (!ctx.inWorld()) {
            if (ctx.onTitleScreen() && ctx.playOnTitleScreen()) {
                return resolveAvailable(MusicCue.TITLE_MENU, hasTrack);
            }
            return null;
        }
        if (ctx.jukeboxPlaying()) {
            return null;
        }
        if (ctx.forcedCue() != null) {
            return resolveAvailable(ctx.forcedCue(), hasTrack);
        }
        MusicCue raw;
        if (ctx.bossActive()) {
            raw = MusicCue.BOSS;
        } else if (ctx.hordeWarActive()) {
            raw = MusicCue.HORDE_WAR;
        } else if (ctx.alertOrCombatActive()) {
            raw = MusicCue.ALERT_CHASE;
        } else if (ctx.nearHive()) {
            raw = MusicCue.HIVE;
        } else if (ctx.stealthInfiltration()) {
            raw = MusicCue.STEALTH;
        } else if (ctx.redZone()) {
            raw = MusicCue.RED_ZONE;
        } else if (ctx.alwaysScope() || ctx.prototypeOrInfected() || ctx.inBlacklightCity()) {
            raw = MusicCue.CITY_EXPLORE;
        } else {
            return null;
        }
        return resolveAvailable(raw, hasTrack);
    }

    public static MusicCue resolveAvailable(MusicCue requested, Predicate<MusicCue> hasTrack) {
        if (requested == null || hasTrack == null) {
            return null;
        }
        for (MusicCue candidate : requested.fallbackChain()) {
            if (hasTrack.test(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    public Snapshot tick(Context ctx, Predicate<MusicCue> hasTrack, int crossfadeTicks) {
        int fadeDuration = Math.max(1, crossfadeTicks);
        if (ctx == null || (!ctx.inWorld() && !ctx.onTitleScreen())) {
            boolean hadAny = outgoingCue != null || primaryCue != null;
            reset();
            return new Snapshot(null, null, 0.0F, null, 0.0F, false, false, hadAny, false);
        }
        if (ctx.inWorld() && ctx.paused()) {
            return new Snapshot(primaryCue, primaryCue, primaryGain(), outgoingCue, outgoingGain(),
                    false, false, false, false);
        }

        MusicCue desired = evaluateDesired(ctx, hasTrack);
        boolean forcedSwitch = ctx.inWorld() && ctx.forcedCue() != null && desired != primaryCue;
        boolean menuBoundarySwitch = (primaryCue == MusicCue.TITLE_MENU && desired != MusicCue.TITLE_MENU)
                || (primaryCue != MusicCue.TITLE_MENU && desired == MusicCue.TITLE_MENU);
        boolean startPrimary = false;
        boolean demotePrimaryToOutgoing = false;
        boolean stopOutgoing = false;
        boolean changedMood = false;

        if (desired == primaryCue) {
            pendingCandidate = null;
            pendingTicks = 0;
        } else {
            if (pendingCandidate == desired) {
                pendingTicks++;
            } else {
                pendingCandidate = desired;
                pendingTicks = 1;
            }

            if (shouldCommitTransition(desired, forcedSwitch, menuBoundarySwitch, ctx.jukeboxPlaying())) {
                if (primaryCue != null && primaryProgress > 0.01F) {
                    if (outgoingCue != null) {
                        stopOutgoing = true;
                    }
                    outgoingCue = primaryCue;
                    outgoingProgress = primaryProgress;
                    demotePrimaryToOutgoing = true;
                }
                primaryCue = desired;
                primaryProgress = 0.0F;
                primaryActiveTicks = 0;
                pendingCandidate = null;
                pendingTicks = 0;
                startPrimary = primaryCue != null;
                changedMood = primaryCue != null;
            }
        }

        float step = 1.0F / fadeDuration;
        if (primaryCue != null) {
            primaryActiveTicks++;
            primaryProgress = Math.min(1.0F, primaryProgress + step);
        }
        if (outgoingCue != null) {
            outgoingProgress = Math.max(0.0F, outgoingProgress - step);
            if (outgoingProgress <= 0.0001F) {
                outgoingCue = null;
                outgoingProgress = 0.0F;
                stopOutgoing = true;
            }
        }

        return new Snapshot(
                desired,
                primaryCue,
                primaryGain(),
                outgoingCue,
                outgoingGain(),
                startPrimary,
                demotePrimaryToOutgoing,
                stopOutgoing,
                changedMood);
    }

    private boolean shouldCommitTransition(MusicCue desired, boolean forcedSwitch,
                                           boolean menuBoundarySwitch, boolean jukeboxYield) {
        if (forcedSwitch || menuBoundarySwitch) {
            return true;
        }
        if (desired == null) {
            return primaryCue == null || jukeboxYield || pendingTicks >= 10;
        }
        if (primaryCue == null) {
            return pendingTicks >= Math.min(10, desired.escalateDebounceTicks());
        }
        if (desired.priority() > primaryCue.priority()) {
            return pendingTicks >= desired.escalateDebounceTicks();
        }
        return primaryActiveTicks >= primaryCue.minHoldTicks() && pendingTicks >= DEFAULT_DEESCALATE_DELAY_TICKS;
    }

    public static float smoothstep(float t) {
        float x = Math.clamp(t, 0.0F, 1.0F);
        return x * x * (3.0F - 2.0F * x);
    }

    /**
     * Smooth asymmetric ducking envelope (~0.7s attack down to 0.72, ~2.3s gentle release back to 1.0)
     * so nearby emergency sirens and checkpoint alarms stay clear without pumping the soundtrack.
     */
    public static float stepDuckingFactor(float current, boolean duckActive) {
        float clamped = Float.isFinite(current) ? Math.clamp(current, SIREN_DUCK_FLOOR, 1.0F) : 1.0F;
        if (duckActive) {
            return Math.max(SIREN_DUCK_FLOOR, clamped - SIREN_DUCK_ATTACK_PER_TICK);
        }
        return Math.min(1.0F, clamped + SIREN_DUCK_RELEASE_PER_TICK);
    }
}
