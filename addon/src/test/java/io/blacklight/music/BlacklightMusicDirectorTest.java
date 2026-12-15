package io.blacklight.music;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

final class BlacklightMusicDirectorTest {
    private static final Set<MusicCue> ALL_CUES = EnumSet.allOf(MusicCue.class);

    private static MusicDirectorState.Context worldCtx(
            boolean paused,
            boolean enabled,
            boolean jukebox,
            boolean alwaysScope,
            boolean prototypeOrInfected,
            boolean inCity,
            boolean boss,
            boolean hordeWar,
            boolean alert,
            boolean hive,
            boolean stealth,
            boolean redZone,
            MusicCue forced) {
        return new MusicDirectorState.Context(
                true, false, paused, enabled, true, jukebox, alwaysScope, prototypeOrInfected, inCity,
                boss, hordeWar, alert, hive, stealth, redZone, forced);
    }

    private static MusicDirectorState.Context titleCtx(boolean enabled, boolean playOnTitle) {
        return new MusicDirectorState.Context(
                false, true, false, enabled, playOnTitle, false, true, false, false,
                false, false, false, false, false, false, null);
    }

    @Test
    void priorityOrderMatchesPrototypeSituationalHierarchy() {
        var all = worldCtx(false, true, false, true, true, true, true, true, true, true, true, true, null);
        assertEquals(MusicCue.BOSS, MusicDirectorState.evaluateDesired(all, ALL_CUES::contains));

        var war = worldCtx(false, true, false, true, true, true, false, true, true, true, true, true, null);
        assertEquals(MusicCue.HORDE_WAR, MusicDirectorState.evaluateDesired(war, ALL_CUES::contains));

        var alert = worldCtx(false, true, false, true, true, true, false, false, true, true, true, true, null);
        assertEquals(MusicCue.ALERT_CHASE, MusicDirectorState.evaluateDesired(alert, ALL_CUES::contains));

        var hive = worldCtx(false, true, false, true, true, true, false, false, false, true, true, true, null);
        assertEquals(MusicCue.HIVE, MusicDirectorState.evaluateDesired(hive, ALL_CUES::contains));

        var stealth = worldCtx(false, true, false, true, true, true, false, false, false, false, true, true, null);
        assertEquals(MusicCue.STEALTH, MusicDirectorState.evaluateDesired(stealth, ALL_CUES::contains));

        var red = worldCtx(false, true, false, true, true, true, false, false, false, false, false, true, null);
        assertEquals(MusicCue.RED_ZONE, MusicDirectorState.evaluateDesired(red, ALL_CUES::contains));

        var city = worldCtx(false, true, false, true, false, false, false, false, false, false, false, false, null);
        assertEquals(MusicCue.CITY_EXPLORE, MusicDirectorState.evaluateDesired(city, ALL_CUES::contains));
    }

    @Test
    void titleScreenPlaysMenuCueAndSmoothlyCrossfadesIntoWorld() {
        MusicDirectorState state = new MusicDirectorState();
        var menuOn = titleCtx(true, true);
        var menuOff = titleCtx(true, false);

        assertNull(MusicDirectorState.evaluateDesired(menuOff, ALL_CUES::contains));
        assertEquals(MusicCue.TITLE_MENU, MusicDirectorState.evaluateDesired(menuOn, ALL_CUES::contains));

        Set<MusicCue> noMenuPack = EnumSet.of(MusicCue.CITY_EXPLORE);
        assertEquals(MusicCue.CITY_EXPLORE, MusicDirectorState.evaluateDesired(menuOn, noMenuPack::contains));

        for (int i = 0; i < 30; i++) {
            state.tick(menuOn, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.TITLE_MENU, state.primaryCue());
        assertEquals(1.0F, state.primaryGain(), 1e-4F);

        var city = worldCtx(false, true, false, true, true, true, false, false, false, false, false, false, null);
        var snap = state.tick(city, ALL_CUES::contains, 20);
        assertTrue(snap.startPrimary());
        assertTrue(snap.demotePrimaryToOutgoing());
        assertEquals(MusicCue.CITY_EXPLORE, snap.primaryCue());
        assertEquals(MusicCue.TITLE_MENU, snap.outgoingCue());
    }

    @Test
    void jukeboxPlaybackYieldsBlacklightMusicImmediatelyAndNoteBlocksAreIgnored() {
        assertFalse(BlacklightMusicDirector.isJukeboxRecordSound(
                ResourceLocation.fromNamespaceAndPath("minecraft", "block.note_block.harp"), false));
        assertFalse(BlacklightMusicDirector.isJukeboxRecordSound(
                ResourceLocation.fromNamespaceAndPath("minecraft", "block.note_block.harp"), true));
        assertFalse(BlacklightMusicDirector.isJukeboxRecordSound(
                ResourceLocation.fromNamespaceAndPath("minecraft", "music_disc.cat"), false));
        assertTrue(BlacklightMusicDirector.isJukeboxRecordSound(
                ResourceLocation.fromNamespaceAndPath("minecraft", "music_disc.cat"), true));

        MusicDirectorState state = new MusicDirectorState();
        var city = worldCtx(false, true, false, true, true, true, false, false, false, false, false, false, null);
        for (int i = 0; i < 40; i++) {
            state.tick(city, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.CITY_EXPLORE, state.primaryCue());

        var jukebox = worldCtx(false, true, true, true, true, true, false, false, false, false, false, false, null);
        var yieldSnap = state.tick(jukebox, ALL_CUES::contains, 20);
        assertNull(yieldSnap.primaryCue());
        assertTrue(yieldSnap.demotePrimaryToOutgoing());
        assertEquals(MusicCue.CITY_EXPLORE, yieldSnap.outgoingCue());

        for (int i = 0; i < 25; i++) {
            state.tick(jukebox, ALL_CUES::contains, 20);
        }
        assertNull(state.primaryCue());
        assertNull(state.outgoingCue());
        assertFalse(state.isSuppressingVanilla());

        for (int i = 0; i < 35; i++) {
            state.tick(city, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.CITY_EXPLORE, state.primaryCue());
    }

    @Test
    void rapidMoodSwitchDoesNotDemoteBarelyStartedTrackOrSpikeOutgoingVolume() {
        MusicDirectorState state = new MusicDirectorState();
        var city = worldCtx(false, true, false, true, true, true, false, false, false, false, false, false, null);
        for (int i = 0; i < 60; i++) {
            state.tick(city, ALL_CUES::contains, 200);
        }
        // Switch 1: CITY -> STEALTH (crossfade = 200 ticks, so tick 1 gives primaryProgress = 0.005 <= 0.01).
        var forceStealth = worldCtx(false, true, false, true, true, true, false, false, false, false, false, false, MusicCue.STEALTH);
        var s1 = state.tick(forceStealth, ALL_CUES::contains, 200);
        assertTrue(s1.startPrimary());
        assertTrue(s1.demotePrimaryToOutgoing());
        assertEquals(MusicCue.STEALTH, s1.primaryCue());
        assertEquals(MusicCue.CITY_EXPLORE, s1.outgoingCue());

        // Switch 2 on very next tick: STEALTH (progress=0.005) -> BOSS while CITY is still fading out.
        var forceBoss = worldCtx(false, true, false, true, true, true, false, false, false, false, false, false, MusicCue.BOSS);
        var s2 = state.tick(forceBoss, ALL_CUES::contains, 200);
        assertTrue(s2.startPrimary());
        assertFalse(s2.demotePrimaryToOutgoing(), "Barely-started STEALTH must NOT overwrite fading CITY outgoing track");
        assertEquals(MusicCue.BOSS, s2.primaryCue());
        assertEquals(MusicCue.CITY_EXPLORE, s2.outgoingCue());
    }

    @Test
    void sirenDuckingFilterAndSmoothEnvelopeStayBoundedAndNonPumping() {
        // R13 high-salience emergency sirens, checkpoint alarm, and heavy horn trigger gentle ducking.
        assertTrue(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.civ_siren_wail")));
        assertTrue(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.civ_siren_yelp")));
        assertTrue(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.civ_siren_hilo")));
        assertTrue(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.checkpoint_alarm")));
        assertTrue(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.civ_horn_heavy")));

        // Routine traffic engine loops, skids, car horns, checkpoint_clear, and foreign namespaces never duck music.
        assertFalse(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.civ_engine_sedan")));
        assertFalse(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.civ_engine_police")));
        assertFalse(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.civ_engine_heavy")));
        assertFalse(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.civ_tire_skid")));
        assertFalse(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.civ_horn_car")));
        assertFalse(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.civ_water_cannon")));
        assertFalse(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("blacklight", "vehicle.checkpoint_clear")));
        assertFalse(BlacklightMusicDirector.isDuckingAlertSound(ResourceLocation.fromNamespaceAndPath("minecraft", "vehicle.civ_siren_wail")));

        float gain = 1.0F;
        for (int i = 0; i < 40; i++) {
            gain = MusicDirectorState.stepDuckingFactor(gain, true);
            assertTrue(gain >= MusicDirectorState.SIREN_DUCK_FLOOR && gain <= 1.0F);
        }
        assertEquals(MusicDirectorState.SIREN_DUCK_FLOOR, gain, 1e-4F);

        for (int i = 0; i < 80; i++) {
            gain = MusicDirectorState.stepDuckingFactor(gain, false);
            assertTrue(gain >= MusicDirectorState.SIREN_DUCK_FLOOR && gain <= 1.0F);
        }
        assertEquals(1.0F, gain, 1e-4F);
        assertEquals(1.0F, MusicDirectorState.stepDuckingFactor(Float.NaN, false), 1e-4F);
    }

    @Test
    void rtsToDronePodToDirectorAndFirstPersonRecoversWithoutStuckCues() {
        MusicDirectorState state = new MusicDirectorState();
        var calmCity = worldCtx(false, true, false, true, true, true, false, false, false, false, false, false, null);
        var rtsOverhead = worldCtx(false, true, false, true, true, true, false, true, false, false, false, false, null);
        var dronePod = worldCtx(false, true, false, true, true, true, false, false, true, false, false, false, null);

        // Start in calm first-person city exploration.
        for (int i = 0; i < 35; i++) {
            state.tick(calmCity, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.CITY_EXPLORE, state.primaryCue());

        // Enter Military/Swarm RTS overhead -> escalates to HORDE_WAR.
        for (int i = 0; i < 35; i++) {
            state.tick(rtsOverhead, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.HORDE_WAR, state.primaryCue());
        assertNull(state.outgoingCue());

        // Switch RTS -> Armed Military Drone Pod -> steps down cleanly to ALERT_CHASE after hold+delay.
        for (int i = 0; i < 240; i++) {
            state.tick(dronePod, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.ALERT_CHASE, state.primaryCue());
        assertNull(state.outgoingCue());

        // Exit Drone Pod / Director Drone back to peaceful first-person -> cleanly restores CITY_EXPLORE.
        for (int i = 0; i < 240; i++) {
            state.tick(calmCity, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.CITY_EXPLORE, state.primaryCue());
        assertNull(state.outgoingCue());
        assertEquals(1.0F, state.primaryGain(), 1e-4F);
    }

    @Test
    void fortressMegaSiegeAndStage5To6FrontlineHotspotsDriveHordeWar() {
        var siege = new com.codex.blacklight.network.TheaterSkylinePayload.Hotspot(
                500, 65, 900, com.codex.blacklight.network.TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE, 90, 0, 0);
        var artillery = new com.codex.blacklight.network.TheaterSkylinePayload.Hotspot(
                200, 80, 200, com.codex.blacklight.network.TheaterSkylinePayload.HOTSPOT_ARTILLERY, 80, 0, 0);

        // Fortress mega-siege triggers HORDE_WAR within 180m regardless of stage, silent when far away.
        assertTrue(io.blacklight.music.MusicZoneBridge.evaluateHotspotWarSignal(4, java.util.List.of(siege), 550, 950));
        assertFalse(io.blacklight.music.MusicZoneBridge.evaluateHotspotWarSignal(4, java.util.List.of(siege), 100, 100));

        // Active artillery hotspot triggers HORDE_WAR only in Stage 5-6 (army / full outbreak), not Stage 1-4.
        assertFalse(io.blacklight.music.MusicZoneBridge.evaluateHotspotWarSignal(3, java.util.List.of(artillery), 220, 220));
        assertFalse(io.blacklight.music.MusicZoneBridge.evaluateHotspotWarSignal(4, java.util.List.of(artillery), 220, 220));
        assertTrue(io.blacklight.music.MusicZoneBridge.evaluateHotspotWarSignal(5, java.util.List.of(artillery), 220, 220));
        assertTrue(io.blacklight.music.MusicZoneBridge.evaluateHotspotWarSignal(6, java.util.List.of(artillery), 220, 220));
        assertFalse(io.blacklight.music.MusicZoneBridge.evaluateHotspotWarSignal(6, java.util.List.of(artillery), 600, 600));
    }

    @Test
    void muteAndUnmuteCycleCleanlyFadesAndRecovers() {
        MusicDirectorState state = new MusicDirectorState();
        var active = worldCtx(false, true, false, true, true, true, false, false, false, false, false, false, null);
        var muted = worldCtx(false, false, false, true, true, true, false, false, false, false, false, false, null);

        for (int i = 0; i < 40; i++) {
            state.tick(active, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.CITY_EXPLORE, state.primaryCue());

        for (int i = 0; i < 40; i++) {
            state.tick(muted, ALL_CUES::contains, 20);
        }
        assertNull(state.primaryCue());
        assertNull(state.outgoingCue());
        assertFalse(state.isSuppressingVanilla());

        for (int i = 0; i < 40; i++) {
            state.tick(active, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.CITY_EXPLORE, state.primaryCue());
        assertEquals(1.0F, state.primaryGain(), 1e-4F);
    }

    @Test
    void settingsScreenLayoutFitsAllStandardViewportsAndNeverPausesOrBlurs() throws Exception {
        // Verify P0-1 & P0-2 overrides explicitly declared on BlacklightMusicSettingsScreen.
        var pauseMethod = BlacklightMusicSettingsScreen.class.getDeclaredMethod("isPauseScreen");
        assertEquals(boolean.class, pauseMethod.getReturnType());
        var bgMethod = BlacklightMusicSettingsScreen.class.getDeclaredMethod(
                "renderBackground", GuiGraphics.class, int.class, int.class, float.class);
        assertNotNull(bgMethod);
        var tickMethod = BlacklightMusicSettingsScreen.class.getDeclaredMethod("tick");
        assertNotNull(tickMethod);

        // Verify P0-3 responsive bounds across tightest MC resolutions (854x480@2, 1280x720@3, 1080p@4, 1080p@3, 1080p@2).
        int[][] viewports = {{427, 240}, {426, 240}, {480, 270}, {640, 360}, {960, 540}};
        for (int[] vp : viewports) {
            int w = vp[0], h = vp[1];
            var lay = BlacklightMusicSettingsScreen.Layout.compute(w, h);
            assertTrue(lay.panelLeft() >= 0 && lay.panelRight() <= w, "Horizontal bounds failed for " + w + "x" + h);
            assertTrue(lay.panelTop() >= 0 && lay.panelBottom() <= h,
                    "Vertical bounds overflowed for " + w + "x" + h + ": bottom=" + lay.panelBottom());
            int row5Bottom = lay.rowsTopY() + 4 * lay.rowStep() + lay.btnHeight();
            assertTrue(lay.auditionHeaderY() >= row5Bottom, "Audition header overlaps row 5 for " + w + "x" + h);
            assertTrue(lay.auditionTopY() >= lay.auditionHeaderY() + 9, "Audition buttons overlap header for " + w + "x" + h);
            int audBottom = lay.auditionTopY() + 2 * lay.auditionStep() + lay.btnHeight();
            assertTrue(lay.bottomBarY() >= audBottom + 3, "Bottom bar overlaps audition grid for " + w + "x" + h);
            assertTrue(lay.bottomBarY() + lay.btnHeight() <= lay.panelBottom(), "Bottom bar spills past panel for " + w + "x" + h);
        }
    }

    @Test
    void prototypeOnlyScopeYieldsToVanillaOutsideBlacklightContext() {
        var plainOverworld = worldCtx(false, true, false, false, false, false, false, false, false, false, false, false, null);
        assertNull(MusicDirectorState.evaluateDesired(plainOverworld, ALL_CUES::contains));

        var infectedPlayer = worldCtx(false, true, false, false, true, false, false, false, false, false, false, false, null);
        assertEquals(MusicCue.CITY_EXPLORE, MusicDirectorState.evaluateDesired(infectedPlayer, ALL_CUES::contains));

        var inCity = worldCtx(false, true, false, false, false, true, false, false, false, false, false, false, null);
        assertEquals(MusicCue.CITY_EXPLORE, MusicDirectorState.evaluateDesired(inCity, ALL_CUES::contains));
    }

    @Test
    void emptyResourcePackStaysSilentAndNeverSuppressesVanilla() {
        MusicDirectorState state = new MusicDirectorState();
        var bossCtx = worldCtx(false, true, false, true, true, true, true, false, false, false, false, false, null);
        for (int i = 0; i < 60; i++) {
            var snap = state.tick(bossCtx, c -> false, 30);
            assertNull(snap.primaryCue());
            assertFalse(snap.startPrimary());
            assertEquals(0.0F, snap.primaryGain(), 1e-5F);
        }
        assertFalse(state.isSuppressingVanilla());
    }

    @Test
    void partialResourcePackFallsBackGracefullyAcrossChain() {
        Set<MusicCue> minimalPack = EnumSet.of(MusicCue.CITY_EXPLORE, MusicCue.ALERT_CHASE);
        var bossCtx = worldCtx(false, true, false, true, true, true, true, false, false, false, false, false, null);
        assertEquals(MusicCue.ALERT_CHASE, MusicDirectorState.evaluateDesired(bossCtx, minimalPack::contains));

        var stealthCtx = worldCtx(false, true, false, true, true, true, false, false, false, false, true, false, null);
        assertEquals(MusicCue.CITY_EXPLORE, MusicDirectorState.evaluateDesired(stealthCtx, minimalPack::contains));
    }

    @Test
    void fastEscalationSmoothCrossfadeAndHysteresisDeescalation() {
        MusicDirectorState state = new MusicDirectorState();
        var cityCtx = worldCtx(false, true, false, true, true, true, false, false, false, false, false, false, null);
        var bossCtx = worldCtx(false, true, false, true, true, true, true, false, false, false, false, false, null);

        for (int i = 0; i < 60; i++) {
            state.tick(cityCtx, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.CITY_EXPLORE, state.primaryCue());
        assertEquals(1.0F, state.primaryGain(), 1e-4F);
        assertTrue(state.isSuppressingVanilla());

        MusicDirectorState.Snapshot switchSnap = null;
        for (int i = 0; i < MusicCue.BOSS.escalateDebounceTicks(); i++) {
            switchSnap = state.tick(bossCtx, ALL_CUES::contains, 20);
        }
        assertNotNull(switchSnap);
        assertTrue(switchSnap.startPrimary());
        assertTrue(switchSnap.changedMood());
        assertEquals(MusicCue.BOSS, switchSnap.primaryCue());
        assertEquals(MusicCue.CITY_EXPLORE, switchSnap.outgoingCue());

        for (int i = 0; i < 9; i++) {
            state.tick(bossCtx, ALL_CUES::contains, 20);
        }
        assertTrue(state.primaryGain() > 0.2F && state.primaryGain() < 0.8F);
        assertTrue(state.outgoingGain() > 0.2F && state.outgoingGain() < 0.8F);

        for (int i = 0; i < 20; i++) {
            state.tick(bossCtx, ALL_CUES::contains, 20);
        }
        assertNull(state.outgoingCue());
        assertEquals(1.0F, state.primaryGain(), 1e-4F);

        for (int i = 0; i < 50; i++) {
            state.tick(cityCtx, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.BOSS, state.primaryCue(), "Hysteresis must hold boss cue through brief calm windows");

        for (int i = 0; i < 220; i++) {
            state.tick(cityCtx, ALL_CUES::contains, 20);
        }
        assertEquals(MusicCue.CITY_EXPLORE, state.primaryCue());
    }

    @Test
    void forcedCueSwitchesImmediatelyPauseFreezesAndCalmAmbientFlagAccurate() {
        assertTrue(MusicCue.TITLE_MENU.calmAmbient());
        assertTrue(MusicCue.CITY_EXPLORE.calmAmbient());
        assertTrue(MusicCue.RED_ZONE.calmAmbient());
        assertTrue(MusicCue.STEALTH.calmAmbient());
        assertTrue(MusicCue.HIVE.calmAmbient());
        assertFalse(MusicCue.ALERT_CHASE.calmAmbient());
        assertFalse(MusicCue.HORDE_WAR.calmAmbient());
        assertFalse(MusicCue.BOSS.calmAmbient());

        MusicDirectorState state = new MusicDirectorState();
        var cityCtx = worldCtx(false, true, false, true, true, true, false, false, false, false, false, false, null);
        for (int i = 0; i < 40; i++) {
            state.tick(cityCtx, ALL_CUES::contains, 20);
        }
        var forceStealth = worldCtx(false, true, false, true, true, true, false, false, false, false, false, false, MusicCue.STEALTH);
        var snap = state.tick(forceStealth, ALL_CUES::contains, 20);
        assertTrue(snap.startPrimary());
        assertEquals(MusicCue.STEALTH, snap.primaryCue());

        float gainBeforePause = snap.primaryGain();
        var pausedCtx = worldCtx(true, true, false, true, true, true, false, false, false, false, false, false, MusicCue.STEALTH);
        for (int i = 0; i < 30; i++) {
            var pSnap = state.tick(pausedCtx, ALL_CUES::contains, 20);
            assertEquals(gainBeforePause, pSnap.primaryGain(), 1e-5F);
            assertFalse(pSnap.startPrimary());
        }

        var leaveSnap = state.tick(MusicDirectorState.Context.idle(), ALL_CUES::contains, 20);
        assertNull(leaveSnap.primaryCue());
        assertNull(leaveSnap.outgoingCue());
        assertTrue(leaveSnap.stopOutgoing());
        assertFalse(state.isSuppressingVanilla());
    }

    @Test
    void commandNameParsingLangKeysAndEmptySoundsJsonStubsStayComplete() throws Exception {
        assertEquals(8, MusicCue.values().length);
        for (MusicCue cue : MusicCue.values()) {
            assertEquals(cue, MusicCue.fromCommandName(cue.commandName()));
            assertEquals(cue, MusicCue.fromCommandName(cue.eventPath()));
            assertEquals(cue, MusicCue.fromCommandName(cue.name()));
        }
        assertNull(MusicCue.fromCommandName("invalid_cue"));

        JsonObject en = loadJson("/assets/blacklight_music/lang/en_us.json");
        JsonObject zh = loadJson("/assets/blacklight_music/lang/zh_cn.json");
        assertEquals(en.keySet(), zh.keySet(), "en_us.json and zh_cn.json must stay 100% key-synchronized");
        for (MusicCue cue : MusicCue.values()) {
            assertTrue(en.has(cue.translationKey()), "Missing EN key: " + cue.translationKey());
            assertTrue(zh.has(cue.translationKey()), "Missing ZH key: " + cue.translationKey());
        }
        for (String key : new String[]{
                "music.blacklight.now_playing",
                "music.blacklight.cmd.status",
                "music.blacklight.cmd.ui_hint",
                "music.blacklight.cmd.next_single",
                "music.blacklight.cmd.next_none",
                "screen.blacklight.music.title",
                "screen.blacklight.music.status_bar",
                "screen.blacklight.music.mc_muted_warning",
                "screen.blacklight.music.audition_auto"
        }) {
            assertTrue(en.has(key), "Missing EN key: " + key);
            assertTrue(zh.has(key), "Missing ZH key: " + key);
        }

        JsonObject sounds = loadJson("/assets/blacklight/sounds.json");
        for (MusicCue cue : MusicCue.values()) {
            assertTrue(sounds.has(cue.eventPath()), "Missing empty sounds.json stub: " + cue.eventPath());
            assertEquals(0, sounds.getAsJsonObject(cue.eventPath()).getAsJsonArray("sounds").size(),
                    "Built-in sounds.json stub must stay empty until a resource pack is mounted");
        }
    }

    private static JsonObject loadJson(String path) throws Exception {
        try (var stream = BlacklightMusicDirectorTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, "Missing resource: " + path);
            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
    }

    @Test
    void blacklight80ReflectiveBindingsAndSoundNamespaceResolveCleanly() {
        assertTrue(MusicZoneBridge.reflectiveBindingsResolved(),
                "MusicZoneBridge reflective bindings to DistrictZoneHud.currentZone() and ClientSwarmCommands.lastState() must resolve against Blacklight 8.0");
        for (MusicCue cue : MusicCue.values()) {
            assertEquals("blacklight", cue.location().getNamespace(),
                    "SoundEvent namespace must remain blacklight so existing resource packs work unchanged");
        }
    }
}
