package io.blacklight.music;

import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.BlacklightHydra;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.BlacklightMutant;
import com.codex.blacklight.entity.BlacklightSupremeHunter;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.EncounterMob;
import com.codex.blacklight.entity.GreeneGoddess;
import com.codex.blacklight.entity.GreeneSpider;
import com.codex.blacklight.entity.HiveVariant;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.registry.ModAttachments;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;

/**
 * Client-side dynamic situational music director for Blacklight: Ascension.
 * - Plays Main Menu theme on title/menu screens and transitions smoothly into world moods.
 * - Filters out planted/arrival/molt-captive Hydras, friendly recruited swarm squads
 *   (with periodic silent roster sync), and peaceful patrols with alert == 0.
 * - Cleanly stops & recovers when MC's Master or Music volume slider is muted to 0% and raised again.
 * - Yields only to streaming Jukebox records (ignoring Note Blocks on SoundSource.RECORDS).
 * - Inserts a natural configurable breather between calm exploration songs while keeping
 *   combat/chase/boss music relentless and zero-gap.
 */
@EventBusSubscriber(modid = BlacklightMusicAddonMod.MOD_ID, value = Dist.CLIENT)
public final class BlacklightMusicDirector {
    private static final int SCAN_INTERVAL_TICKS = 10;
    private static final int SWARM_SYNC_INTERVAL_TICKS = 200;
    private static final int COMBAT_TAIL_TICKS = 120;
    private static final double BOSS_RANGE_SQR = 96.0 * 96.0;
    private static final double HYDRA_RANGE_SQR = 72.0 * 72.0;
    private static final double HIVE_RANGE_SQR = 48.0 * 48.0;
    private static final double MILITARY_RANGE_SQR = 56.0 * 56.0;
    private static final double HELI_RANGE_SQR = 64.0 * 64.0;
    private static final double INFECTED_RANGE_SQR = 52.0 * 52.0;
    private static final double CLOSE_THREAT_SQR = 30.0 * 30.0;
    private static final double SIREN_DUCK_RANGE_SQR = 42.0 * 42.0;
    private static final int MAX_TRACKED_DUCK_SOUNDS = 12;

    private static final MusicDirectorState STATE = new MusicDirectorState();
    private static final Map<MusicCue, Boolean> AVAILABILITY = new EnumMap<>(MusicCue.class);
    private static final Map<MusicCue, Boolean> MULTI_TRACK = new EnumMap<>(MusicCue.class);
    private static final Map<MusicCue, ResourceLocation> LAST_TRACK = new EnumMap<>(MusicCue.class);
    private static final List<SoundInstance> ACTIVE_RECORDS = new ArrayList<>();
    private static final List<SoundInstance> ACTIVE_DUCK_SOUNDS = new ArrayList<>();
    private static float duckGain = 1.0F;

    private static boolean availabilityScanned;
    private static Object lastWorld;
    private static int scanCooldown;
    private static int swarmSyncCooldown;
    private static long combatUntilTick = -1000L;

    // Cached environmental flags refreshed every SCAN_INTERVAL_TICKS.
    private static boolean sensedBoss;
    private static boolean sensedHordeWar;
    private static boolean sensedAlertOrCombat;
    private static boolean sensedHive;
    private static boolean sensedStealth;
    private static boolean sensedRedZone;
    private static boolean sensedInCity;
    private static boolean sensedPrototype;
    private static boolean sensedNearbyCombatTarget;

    private static MusicCue forcedCue;
    private static MusicVoice primaryVoice;
    private static MusicVoice outgoingVoice;
    private static int restartGraceTicks;
    private static int interTrackGapTicks;

    public enum SkipResult { SKIPPED, NO_ACTIVE_CUE, SINGLE_TRACK_ONLY }

    private BlacklightMusicDirector() {}

    /** Pure filter distinguishing real Jukebox discs from Note Blocks (both share SoundSource.RECORDS). */
    public static boolean isJukeboxRecordSound(ResourceLocation soundId, boolean streaming) {
        if (soundId == null || !streaming) {
            return false;
        }
        String path = soundId.getPath();
        return !path.startsWith("block.note_block.");
    }

    /**
     * Pure filter for R13 high-salience emergency sirens, checkpoint alarms, and heavy horns
     * that warrant gentle music ducking (-2.8 dB) so dense urban chaos remains acoustically clear.
     */
    public static boolean isDuckingAlertSound(ResourceLocation soundId) {
        if (soundId == null || !BlacklightMusicAddonMod.SOUND_NAMESPACE.equals(soundId.getNamespace())) {
            return false;
        }
        String path = soundId.getPath();
        return path.startsWith("vehicle.civ_siren_")
                || "vehicle.checkpoint_alarm".equals(path)
                || "vehicle.civ_horn_heavy".equals(path);
    }

    public static boolean isAudioAudible(Minecraft mc) {
        if (mc == null || mc.options == null) {
            return false;
        }
        return mc.options.getSoundSourceVolume(SoundSource.MASTER) > 0.001F
                && mc.options.getSoundSourceVolume(SoundSource.MUSIC) > 0.001F;
    }

    public static boolean isSuppressingVanillaMusic() {
        Minecraft mc = Minecraft.getInstance();
        return MusicClientConfig.enabled()
                && MusicClientConfig.suppressVanillaMusic()
                && isAudioAudible(mc)
                && !isJukeboxActive(mc)
                && (STATE.isSuppressingVanilla() || primaryVoice != null || outgoingVoice != null);
    }

    public static MusicCue activeCue() {
        return STATE.primaryCue();
    }

    public static MusicCue forcedCue() {
        return forcedCue;
    }

    public static void setForcedCue(MusicCue cue) {
        forcedCue = cue;
        scanCooldown = 0;
        interTrackGapTicks = 0;
    }

    public static ResourceLocation activeTrackLocation() {
        return primaryVoice == null ? null : primaryVoice.resolvedTrack();
    }

    public static int availableCueCount() {
        Minecraft mc = Minecraft.getInstance();
        ensureAvailabilityScanned(mc);
        int count = 0;
        for (MusicCue cue : MusicCue.values()) {
            if (Boolean.TRUE.equals(AVAILABILITY.get(cue))) {
                count++;
            }
        }
        return count;
    }

    public static boolean isCueAvailable(MusicCue cue) {
        if (cue == null) {
            return false;
        }
        ensureAvailabilityScanned(Minecraft.getInstance());
        return Boolean.TRUE.equals(AVAILABILITY.get(cue));
    }

    public static boolean hasMultipleTracks(MusicCue cue) {
        if (cue == null) {
            return false;
        }
        ensureAvailabilityScanned(Minecraft.getInstance());
        return Boolean.TRUE.equals(MULTI_TRACK.get(cue));
    }

    public static SkipResult skipToNextTrack() {
        Minecraft mc = Minecraft.getInstance();
        MusicCue cue = STATE.primaryCue();
        if (mc == null || cue == null || !isCueAvailable(cue) || !isAudioAudible(mc)) {
            return SkipResult.NO_ACTIVE_CUE;
        }
        if (!hasMultipleTracks(cue)) {
            return SkipResult.SINGLE_TRACK_ONLY;
        }
        interTrackGapTicks = 0;
        stopVoice(mc, primaryVoice);
        primaryVoice = launchVoice(mc, cue, STATE.primaryGain());
        restartGraceTicks = 12;
        return SkipResult.SKIPPED;
    }

    public static void invalidateAvailabilityCache() {
        AVAILABILITY.clear();
        MULTI_TRACK.clear();
        availabilityScanned = false;
        scanCooldown = 0;
    }

    public static void stopAll() {
        Minecraft mc = Minecraft.getInstance();
        stopVoice(mc, primaryVoice);
        stopVoice(mc, outgoingVoice);
        primaryVoice = null;
        outgoingVoice = null;
        ACTIVE_RECORDS.clear();
        ACTIVE_DUCK_SOUNDS.clear();
        duckGain = 1.0F;
        STATE.reset();
        restartGraceTicks = 0;
        interTrackGapTicks = 0;
        scanCooldown = 0;
        swarmSyncCooldown = 0;
        combatUntilTick = -1000L;
        lastWorld = null;
        sensedBoss = false;
        sensedHordeWar = false;
        sensedAlertOrCombat = false;
        sensedHive = false;
        sensedStealth = false;
        sensedRedZone = false;
        sensedInCity = false;
        sensedPrototype = false;
        sensedNearbyCombatTarget = false;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stopAll();
        forcedCue = null;
    }

    @SubscribeEvent
    public static void onPlaySound(PlaySoundEvent event) {
        SoundInstance sound = event.getSound();
        if (sound == null) {
            return;
        }
        if (sound.getSource() == SoundSource.RECORDS) {
            if (isStreamingRecord(sound)) {
                ACTIVE_RECORDS.add(sound);
                if (ACTIVE_RECORDS.size() > 8) {
                    ACTIVE_RECORDS.remove(0);
                }
            }
            return;
        }
        if (MusicClientConfig.sirenDucking() && isDuckingAlertSound(sound.getLocation())) {
            ACTIVE_DUCK_SOUNDS.add(sound);
            if (ACTIVE_DUCK_SOUNDS.size() > MAX_TRACKED_DUCK_SOUNDS) {
                ACTIVE_DUCK_SOUNDS.remove(0);
            }
            return;
        }
        if (isSuppressingVanillaMusic()
                && sound.getSource() == SoundSource.MUSIC
                && !BlacklightMusicAddonMod.SOUND_NAMESPACE.equals(sound.getLocation().getNamespace())) {
            event.setSound(null);
        }
    }

    private static boolean isStreamingRecord(SoundInstance sound) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getSoundManager() == null) {
            return false;
        }
        ResourceLocation id = sound.getLocation();
        WeighedSoundEvents events = mc.getSoundManager().getSoundEvent(id);
        boolean streaming = false;
        if (events != null && events.getWeight() > 0) {
            Sound s = events.getSound(SoundInstance.createUnseededRandom());
            streaming = s != null && s != SoundManager.EMPTY_SOUND && s.shouldStream();
        }
        return isJukeboxRecordSound(id, streaming);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        ensureAvailabilityScanned(mc);
        if (!availabilityScanned) {
            return;
        }

        boolean inWorld = mc.level != null && mc.player != null;
        boolean onTitleScreen = !inWorld;

        if (inWorld && mc.level != lastWorld) {
            // World/dimension change: Minecraft.setLevel() already cleared SoundEngine channels.
            stopAll();
            lastWorld = mc.level;
            swarmSyncCooldown = 20;
        } else if (!inWorld && lastWorld != null) {
            stopAll();
        }

        if (inWorld && mc.isPaused()) {
            return;
        }

        boolean jukeboxPlaying = inWorld && MusicClientConfig.yieldToJukebox() && isJukeboxActive(mc);
        long now = inWorld ? mc.level.getGameTime() : 0L;

        if (inWorld) {
            // Poll hurt and melee swing EVERY tick so fast 6-tick swings are never missed between 10-tick entity scans.
            if (mc.player.hurtTime > 0
                    || ((mc.player.attackAnim > 0.0F || mc.player.swinging) && sensedNearbyCombatTarget)) {
                combatUntilTick = Math.max(combatUntilTick, now + COMBAT_TAIL_TICKS);
            }
            if (--scanCooldown <= 0) {
                scanCooldown = SCAN_INTERVAL_TICKS;
                senseEnvironment(mc, now);
            }
            if (sensedPrototype && --swarmSyncCooldown <= 0) {
                swarmSyncCooldown = SWARM_SYNC_INTERVAL_TICKS;
                MusicZoneBridge.requestSilentSwarmSync(mc);
            }
        }

        boolean audible = isAudioAudible(mc);
        boolean directorEnabled = MusicClientConfig.enabled() && MusicClientConfig.volume() > 0.001F && audible;
        boolean alwaysScope = MusicClientConfig.scope() == MusicClientConfig.ScopeMode.ALWAYS;

        MusicDirectorState.Context ctx = new MusicDirectorState.Context(
                inWorld,
                onTitleScreen,
                false,
                directorEnabled,
                MusicClientConfig.playOnTitleScreen(),
                jukeboxPlaying,
                alwaysScope,
                inWorld && sensedPrototype,
                inWorld && sensedInCity,
                inWorld && sensedBoss,
                inWorld && sensedHordeWar,
                inWorld && (sensedAlertOrCombat || now <= combatUntilTick),
                inWorld && sensedHive,
                inWorld && sensedStealth,
                inWorld && sensedRedZone,
                inWorld ? forcedCue : null);

        MusicDirectorState.Snapshot snap = STATE.tick(
                ctx,
                cue -> Boolean.TRUE.equals(AVAILABILITY.get(cue)),
                MusicClientConfig.crossfadeTicks());

        // If user muted MC Music/Master to 0%, drop active handles cleanly so SoundEngine never leaks dead instances.
        if (!audible) {
            if (primaryVoice != null) {
                stopVoice(mc, primaryVoice);
                primaryVoice = null;
            }
            if (outgoingVoice != null) {
                stopVoice(mc, outgoingVoice);
                outgoingVoice = null;
            }
            return;
        }

        boolean sirenDuckActive = inWorld && MusicClientConfig.sirenDucking() && isNearbyAlertAudioActive(mc);
        duckGain = MusicDirectorState.stepDuckingFactor(duckGain, sirenDuckActive);
        float master = MusicClientConfig.volume() * duckGain;

        if (snap.stopOutgoing() && outgoingVoice != null) {
            stopVoice(mc, outgoingVoice);
            outgoingVoice = null;
        }

        if (snap.startPrimary()) {
            if (snap.demotePrimaryToOutgoing()) {
                if (outgoingVoice != null) {
                    stopVoice(mc, outgoingVoice);
                }
                outgoingVoice = primaryVoice;
                primaryVoice = null;
            } else if (primaryVoice != null) {
                // Aborted a barely-started track without replacing the existing outgoing fade-out.
                stopVoice(mc, primaryVoice);
                primaryVoice = null;
            }
            interTrackGapTicks = 0;

            if (snap.primaryCue() != null) {
                if (MusicClientConfig.suppressVanillaMusic() && !jukeboxPlaying) {
                    mc.getMusicManager().stopPlaying();
                }
                primaryVoice = launchVoice(mc, snap.primaryCue(), snap.primaryGain());
                restartGraceTicks = 12;
                if (inWorld && snap.changedMood() && MusicClientConfig.showNowPlaying()) {
                    mc.player.displayClientMessage(
                            Component.translatable("music.blacklight.now_playing",
                                    Component.translatable(snap.primaryCue().translationKey())),
                            true);
                }
            }
        } else if (snap.primaryCue() == null && primaryVoice != null) {
            if (snap.demotePrimaryToOutgoing()) {
                if (outgoingVoice != null) {
                    stopVoice(mc, outgoingVoice);
                }
                outgoingVoice = primaryVoice;
            } else {
                stopVoice(mc, primaryVoice);
            }
            primaryVoice = null;
            interTrackGapTicks = 0;
        }

        if (primaryVoice != null) {
            primaryVoice.setTargetGain(snap.primaryGain() * master);
            if (restartGraceTicks > 0) {
                restartGraceTicks--;
            } else if (snap.primaryCue() != null
                    && !primaryVoice.isStopped()
                    && !mc.getSoundManager().isActive(primaryVoice)) {
                // Playlist track finished naturally.
                stopVoice(mc, primaryVoice);
                primaryVoice = null;
                int baseGap = snap.primaryCue().calmAmbient() ? MusicClientConfig.ambientTrackGapTicks() : 0;
                if (baseGap > 0) {
                    int jitter = Math.max(1, baseGap / 5);
                    interTrackGapTicks = baseGap + ThreadLocalRandom.current().nextInt(-jitter, jitter + 1);
                } else {
                    primaryVoice = launchVoice(mc, snap.primaryCue(), snap.primaryGain());
                    restartGraceTicks = 12;
                }
            }
        } else if (snap.primaryCue() != null) {
            // Also recovers cleanly if primaryVoice was stopped while muted and audio is now audible again.
            if (interTrackGapTicks > 0) {
                interTrackGapTicks--;
            }
            if (interTrackGapTicks <= 0) {
                primaryVoice = launchVoice(mc, snap.primaryCue(), snap.primaryGain());
                restartGraceTicks = 12;
            }
        }

        if (outgoingVoice != null) {
            outgoingVoice.setTargetGain(snap.outgoingGain() * master);
            if (snap.outgoingCue() == null || snap.outgoingGain() <= 0.0005F) {
                stopVoice(mc, outgoingVoice);
                outgoingVoice = null;
            }
        }
    }

    private static boolean isJukeboxActive(Minecraft mc) {
        if (mc == null || mc.getSoundManager() == null || ACTIVE_RECORDS.isEmpty()) {
            return false;
        }
        SoundManager sm = mc.getSoundManager();
        ACTIVE_RECORDS.removeIf(inst -> inst == null || !sm.isActive(inst));
        return !ACTIVE_RECORDS.isEmpty();
    }

    /**
     * Checks whether any tracked nearby R13 siren/alarm sound is actively playing AND audible
     * in its own SoundSource category (so muting NEUTRAL/HOSTILE never falsely ducks music).
     */
    private static boolean isNearbyAlertAudioActive(Minecraft mc) {
        if (mc == null || mc.getSoundManager() == null || mc.options == null || ACTIVE_DUCK_SOUNDS.isEmpty()) {
            return false;
        }
        if (mc.options.getSoundSourceVolume(SoundSource.MASTER) <= 0.001F) {
            return false;
        }
        SoundManager sm = mc.getSoundManager();
        var anchor = MusicZoneBridge.listenerPosition(mc);
        boolean found = false;
        for (var it = ACTIVE_DUCK_SOUNDS.iterator(); it.hasNext(); ) {
            SoundInstance inst = it.next();
            if (inst == null || !sm.isActive(inst)) {
                it.remove();
                continue;
            }
            if (mc.options.getSoundSourceVolume(inst.getSource()) <= 0.001F) {
                continue;
            }
            if (inst.getSound() != null && inst.getVolume() <= 0.02F) {
                continue;
            }
            if (inst.isRelative()) {
                found = true;
            } else {
                double dx = inst.getX() - anchor.x;
                double dy = inst.getY() - anchor.y;
                double dz = inst.getZ() - anchor.z;
                if (dx * dx + dy * dy + dz * dz <= SIREN_DUCK_RANGE_SQR) {
                    found = true;
                }
            }
        }
        return found;
    }

    private static void senseEnvironment(Minecraft mc, long now) {
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null) {
            return;
        }
        var state = player.getData(ModAttachments.PLAYER_STATE);
        boolean disguised = DisguiseSystem.active(player);
        int alert = state.getAlert();
        var anchor = MusicZoneBridge.listenerPosition(mc);

        sensedPrototype = state.isInfected() || state.isPrototypeMode();
        sensedInCity = MusicZoneBridge.isInBlacklightCity(mc, anchor);
        boolean redZone = MusicZoneBridge.isRedZoneOrCrisis(mc, anchor);
        boolean majorTheaterBattle = MusicZoneBridge.isMajorTheaterBattle(mc, anchor);
        boolean rtsActive = MusicZoneBridge.isRtsTacticalViewActive();
        boolean militaryDronePod = MusicZoneBridge.isMilitaryDronePodActive();
        Set<Integer> recruitedIds = MusicZoneBridge.recruitedSwarmIds();
        int attackingSwarm = MusicZoneBridge.activeAttackingSwarmCount();

        boolean boss = false;
        boolean hive = false;
        boolean hostileInfectedThreat = false;
        int nearbyMilitary = 0;
        int nearbyHeli = 0;
        int nearbyHostileInfected = 0;
        int nearbyHiveVariants = 0;

        for (Entity entity : level.entitiesForRendering()) {
            if (entity == null || entity == player || entity.isRemoved()) {
                continue;
            }
            if (entity instanceof LivingEntity living && !living.isAlive()) {
                continue;
            }
            double dx = entity.getX() - anchor.x;
            double dy = entity.getY() - anchor.y;
            double dz = entity.getZ() - anchor.z;
            double distSqr = dx * dx + dy * dy + dz * dz;
            if (distSqr > BOSS_RANGE_SQR) {
                continue;
            }

            boolean allied = player.isAlliedTo(entity) || entity.isAlliedTo(player) || recruitedIds.contains(entity.getId());

            if (entity instanceof BlacklightSupremeHunter
                    || entity instanceof GreeneSpider
                    || entity instanceof GreeneGoddess
                    || (entity instanceof EncounterMob em && em.kind().boss)) {
                if (!allied) {
                    boss = true;
                }
                continue;
            }
            if (entity instanceof BlacklightHydra hydra) {
                // Only free wild Hydras trigger Boss music (excludes planted portals, arrival-only portals, and molt captives).
                if (hydra.freeWild() && !allied && distSqr <= HYDRA_RANGE_SQR) {
                    boss = true;
                }
                continue;
            }
            if (entity instanceof BlacklightHive && distSqr <= HIVE_RANGE_SQR) {
                hive = true;
                if (!allied) {
                    nearbyHostileInfected += 2;
                }
                continue;
            }
            if (entity instanceof BlackwatchHelicopter && distSqr <= HELI_RANGE_SQR) {
                nearbyHeli++;
                nearbyMilitary++;
                continue;
            }
            if (entity instanceof MilitarySoldier || entity instanceof MilitaryVehicle) {
                if (distSqr <= MILITARY_RANGE_SQR) {
                    nearbyMilitary++;
                }
                continue;
            }
            if (allied) {
                continue;
            }
            if (entity instanceof HiveVariant) {
                if (distSqr <= INFECTED_RANGE_SQR) {
                    nearbyHostileInfected++;
                    if (distSqr <= CLOSE_THREAT_SQR) {
                        nearbyHiveVariants++;
                        hostileInfectedThreat = true;
                    }
                }
                continue;
            }
            if (entity instanceof BlacklightHunter || entity instanceof BlacklightMutant) {
                if (distSqr <= INFECTED_RANGE_SQR) {
                    nearbyHostileInfected++;
                    if (distSqr <= CLOSE_THREAT_SQR) {
                        hostileInfectedThreat = true;
                    }
                }
                continue;
            }
            if (entity instanceof BlacklightCommonInfected || entity instanceof BlacklightInfectedHost) {
                if (distSqr <= INFECTED_RANGE_SQR) {
                    nearbyHostileInfected++;
                }
                continue;
            }
            if (entity instanceof EncounterMob em && distSqr <= INFECTED_RANGE_SQR) {
                if (em.kind().military) {
                    nearbyMilitary++;
                } else {
                    nearbyHostileInfected++;
                    if (distSqr <= CLOSE_THREAT_SQR) {
                        hostileInfectedThreat = true;
                    }
                }
            }
        }

        if (nearbyHiveVariants >= 2) {
            hive = true;
        }
        sensedNearbyCombatTarget = hostileInfectedThreat
                || nearbyHostileInfected > 0
                || (sensedPrototype && nearbyMilitary > 0);
        if ((player.attackAnim > 0.0F || player.swinging) && sensedNearbyCombatTarget) {
            combatUntilTick = Math.max(combatUntilTick, now + COMBAT_TAIL_TICKS);
        }

        sensedBoss = boss;
        sensedHive = hive;
        sensedHordeWar = rtsActive
                || majorTheaterBattle
                || (nearbyMilitary >= 5 && (nearbyHostileInfected >= 5 || attackingSwarm >= 4))
                || nearbyHostileInfected >= 14;
        sensedAlertOrCombat = alert > 0 || hostileInfectedThreat || militaryDronePod;
        sensedStealth = disguised && alert == 0 && !boss && !sensedHordeWar && !militaryDronePod
                && (nearbyMilitary >= 1 || nearbyHeli > 0);
        sensedRedZone = redZone || nearbyHostileInfected >= 5;
    }

    private static void ensureAvailabilityScanned(Minecraft mc) {
        if (availabilityScanned || mc == null || mc.getOverlay() != null
                || mc.getSoundManager() == null || mc.getResourceManager() == null) {
            return;
        }
        SoundManager sm = mc.getSoundManager();
        var rm = mc.getResourceManager();
        for (MusicCue cue : MusicCue.values()) {
            WeighedSoundEvents events = sm.getSoundEvent(cue.location());
            if (events == null || events.getWeight() <= 0) {
                AVAILABILITY.put(cue, false);
                MULTI_TRACK.put(cue, false);
                continue;
            }
            Set<ResourceLocation> distinct = new HashSet<>();
            int weight = events.getWeight();
            // Stride evenly across [0, weight) so heavily weighted multi-track custom packs are never misdetected.
            int probes = Math.min(32, Math.max(4, weight));
            for (int i = 0; i < probes; i++) {
                final int slot = (int) (((long) i * weight) / probes);
                Sound sample = events.getSound(new LegacyRandomSource(1337L + i * 31L) {
                    @Override
                    public int nextInt(int bound) {
                        return bound <= 1 ? 0 : Math.floorMod(slot, bound);
                    }
                });
                if (sample != null && sample != SoundManager.EMPTY_SOUND) {
                    ResourceLocation filePath = sample.getPath();
                    if (rm.getResource(filePath).isPresent()) {
                        distinct.add(sample.getLocation());
                    }
                }
            }
            AVAILABILITY.put(cue, !distinct.isEmpty());
            MULTI_TRACK.put(cue, distinct.size() > 1);
        }
        availabilityScanned = true;
    }

    private static MusicVoice launchVoice(Minecraft mc, MusicCue cue, float initialGain) {
        boolean loopSingle = !Boolean.TRUE.equals(MULTI_TRACK.get(cue));
        MusicVoice voice = new MusicVoice(cue, loopSingle, initialGain * MusicClientConfig.volume() * duckGain);
        mc.getSoundManager().play(voice);
        return voice;
    }

    private static void stopVoice(Minecraft mc, MusicVoice voice) {
        if (voice == null) {
            return;
        }
        voice.terminate();
        if (mc != null && mc.getSoundManager() != null) {
            mc.getSoundManager().stop(voice);
        }
    }

    private static final class MusicVoice extends AbstractTickableSoundInstance {
        private final MusicCue cue;
        private ResourceLocation resolvedTrack;

        MusicVoice(MusicCue cue, boolean loopSingle, float initialVolume) {
            super(ModMusicSounds.event(cue), SoundSource.MUSIC, SoundInstance.createUnseededRandom());
            this.cue = cue;
            this.looping = loopSingle;
            this.delay = 0;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
            this.x = 0.0D;
            this.y = 0.0D;
            this.z = 0.0D;
            this.pitch = 1.0F;
            this.volume = Math.clamp(initialVolume, 0.0001F, 1.0F);
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public WeighedSoundEvents resolve(SoundManager manager) {
            WeighedSoundEvents events = super.resolve(manager);
            if (events == null || events.getWeight() <= 0 || this.sound == null || this.sound == SoundManager.EMPTY_SOUND) {
                return events;
            }
            ResourceLocation last = LAST_TRACK.get(cue);
            if (last != null && last.equals(this.sound.getLocation()) && events.getWeight() > 1) {
                int weight = events.getWeight();
                int probes = Math.min(32, weight);
                int offset = random.nextInt(weight);
                for (int i = 0; i < probes; i++) {
                    final int slot = (int) ((offset + ((long) i * weight) / probes) % weight);
                    Sound alt = events.getSound(new LegacyRandomSource(random.nextLong()) {
                        @Override
                        public int nextInt(int bound) {
                            return bound <= 1 ? 0 : Math.floorMod(slot, bound);
                        }
                    });
                    if (alt != null && alt != SoundManager.EMPTY_SOUND && !last.equals(alt.getLocation())) {
                        this.sound = alt;
                        break;
                    }
                }
            }
            this.resolvedTrack = this.sound.getLocation();
            LAST_TRACK.put(cue, this.resolvedTrack);
            return events;
        }

        ResourceLocation resolvedTrack() {
            return resolvedTrack;
        }

        void setTargetGain(float gain) {
            this.volume = Math.clamp(gain, 0.0001F, 1.0F);
        }

        void terminate() {
            this.volume = 0.0F;
            stop();
        }

        @Override
        public void tick() {
            if (Minecraft.getInstance() == null) {
                terminate();
            }
        }
    }

    @SubscribeEvent
    public static void onReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                mc.execute(() -> {
                    stopAll();
                    invalidateAvailabilityCache();
                });
            }
        });
    }
}
