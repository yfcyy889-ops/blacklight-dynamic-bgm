package io.blacklight.music;

import com.codex.blacklight.city.FutianDistricts;
import com.codex.blacklight.client.CityMassingData;
import com.codex.blacklight.client.ClientSwarmCommands;
import com.codex.blacklight.client.DistrictZoneHud;
import com.codex.blacklight.client.MindCommandScreen;
import com.codex.blacklight.client.SwarmCommandScreen;
import com.codex.blacklight.client.TacticalCameraController;
import java.lang.reflect.Method;
import com.codex.blacklight.network.SwarmCommandPayload;
import com.codex.blacklight.network.SwarmStatePayload;
import com.codex.blacklight.network.TheaterSkylinePayload;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * Package-private bridge exposing existing client zone, 6-stage crisis skyline, RTS/Drone camera,
 * and synced friendly swarm roster signals to com.codex.blacklight.client.audio without
 * modifying DistrictZoneHud, CrisisAtmosphereSystem, TacticalCameraController, or ClientSwarmCommands.
 */
public final class MusicZoneBridge {
    private static final double FORTRESS_SIEGE_RANGE_SQR = 180.0 * 180.0;
    private static final double FRONTLINE_HOTSPOT_RANGE_SQR = 110.0 * 110.0;

    private static final Method DISTRICT_CURRENT_ZONE = resolveMethod(DistrictZoneHud.class, "currentZone");
    private static final Method SWARM_LAST_STATE = resolveMethod(ClientSwarmCommands.class, "lastState");

    private static Method resolveMethod(Class<?> owner, String name) {
        try {
            Method m = owner.getDeclaredMethod(name);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    static boolean reflectiveBindingsResolved() {
        return DISTRICT_CURRENT_ZONE != null && SWARM_LAST_STATE != null;
    }

    private static SwarmStatePayload readLastSwarmState() {
        if (SWARM_LAST_STATE == null) return null;
        try {
            return (SwarmStatePayload) SWARM_LAST_STATE.invoke(null);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private MusicZoneBridge() {}

    public static int currentZoneLevel() {
        if (DISTRICT_CURRENT_ZONE == null) return -1;
        try {
            return ((Number) DISTRICT_CURRENT_ZONE.invoke(null)).intValue();
        } catch (ReflectiveOperationException ignored) {
            return -1;
        }
    }

    /**
     * Active audio/camera anchor position: follows the tactical/drone/director camera when airborne
     * or panned away in RTS, and snaps cleanly back to player position upon returning to first-person.
     */
    public static Vec3 listenerPosition(Minecraft mc) {
        if (mc == null || mc.player == null) {
            return Vec3.ZERO;
        }
        if (TacticalCameraController.active() || ClientSwarmCommands.tactical()) {
            if (mc.gameRenderer != null && mc.gameRenderer.getMainCamera() != null) {
                Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
                if (cam != null && Double.isFinite(cam.x) && Double.isFinite(cam.y) && Double.isFinite(cam.z)) {
                    return cam;
                }
            }
        }
        return mc.player.position();
    }

    public static boolean isInBlacklightCity(Minecraft mc, Vec3 anchor) {
        if (mc == null || mc.level == null || mc.player == null) {
            return false;
        }
        var dim = mc.level.dimension().location();
        int bx = (int) Math.floor(anchor.x);
        int bz = (int) Math.floor(anchor.z);
        if (CityMassingData.isFutianArea(dim, bx, bz) || CityMassingData.isLosAngelesArea(dim, bx, bz)) {
            return true;
        }
        return currentZoneLevel() >= 0;
    }

    /**
     * Evaluates 6-stage urban crisis (1=calm, 2=police, 3=constabulary, 4=militia/martial-law,
     * 5=army, 6=outbreak) and local district state at the live camera/player anchor.
     */
    public static boolean isRedZoneOrCrisis(Minecraft mc, Vec3 anchor) {
        if (currentZoneLevel() >= 2) {
            return true;
        }
        var skyline = CityMassingData.skyline();
        if (skyline == null || mc == null || mc.level == null || mc.player == null) {
            return false;
        }
        if (!isInBlacklightCity(mc, anchor)) {
            return false;
        }
        if (skyline.crisisStage() >= 4) {
            return true;
        }
        int bx = (int) Math.floor(anchor.x);
        int bz = (int) Math.floor(anchor.z);
        if (CityMassingData.isFutianArea(mc.level.dimension().location(), bx, bz)) {
            var d = FutianDistricts.at(bx, bz);
            if (d != null) {
                int state = skyline.districtState(d.id());
                return state == TheaterSkylinePayload.DISTRICT_RED
                        || state == TheaterSkylinePayload.DISTRICT_CONTESTED
                        || state == TheaterSkylinePayload.DISTRICT_BLACKOUT;
            }
        }
        return false;
    }

    /**
     * True during Fortress Mega-Siege or Stage 5-6 active frontline artillery/battle hotspots near the camera.
     */
    public static boolean isMajorTheaterBattle(Minecraft mc, Vec3 anchor) {
        var skyline = CityMassingData.skyline();
        if (skyline == null || skyline.hotspots().isEmpty()) {
            return false;
        }
        return evaluateHotspotWarSignal(skyline.crisisStage(), skyline.hotspots(), anchor.x, anchor.z);
    }

    /** Pure deterministic hotspot check for offline JUnit verification of Stage 5-6 / Fortress Siege music. */
    public static boolean evaluateHotspotWarSignal(
            int crisisStage, List<TheaterSkylinePayload.Hotspot> hotspots, double anchorX, double anchorZ) {
        if (hotspots == null || hotspots.isEmpty()) {
            return false;
        }
        for (var spot : hotspots) {
            double dx = spot.x() - anchorX;
            double dz = spot.z() - anchorZ;
            double d2 = dx * dx + dz * dz;
            if (spot.kind() == TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE && d2 <= FORTRESS_SIEGE_RANGE_SQR) {
                return true;
            }
            if (crisisStage >= 5
                    && (spot.kind() == TheaterSkylinePayload.HOTSPOT_ARTILLERY
                    || spot.kind() == TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE)
                    && d2 <= FRONTLINE_HOTSPOT_RANGE_SQR) {
                return true;
            }
        }
        return false;
    }

    /**
     * True only while Military RTS screen or Swarm RTS overhead view is actively open;
     * strictly checks TacticalCameraController.active() so closing screens immediately restores first-person mood.
     * Excludes peaceful Director Drone and Flyer Projection (which remain scene-driven from live camera position).
     */
    public static boolean isRtsTacticalViewActive() {
        return (TacticalCameraController.active()
                && TacticalCameraController.mode() == TacticalCameraController.Mode.MILITARY_RTS)
                || ClientSwarmCommands.tactical();
    }

    /** True while operating the armed MQ-9 / RQ-7 Military Drone optical strike pod. */
    public static boolean isMilitaryDronePodActive() {
        return TacticalCameraController.active()
                && TacticalCameraController.mode() == TacticalCameraController.Mode.MILITARY_DRONE;
    }

    /** Silently requests an updated swarm roster snapshot from server so allied squad filtering survives reload/dimension travel. */
    public static void requestSilentSwarmSync(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null || mc.getConnection() == null) {
            return;
        }
        if (mc.screen instanceof SwarmCommandScreen || mc.screen instanceof MindCommandScreen) {
            return;
        }
        SwarmCommandPayload.send("status", 1, -1, null, List.of());
    }

    /** Returns client-synced entity IDs belonging to the player's own friendly swarm squads. */
    public static Set<Integer> recruitedSwarmIds() {
        SwarmStatePayload payload = readLastSwarmState();
        if (payload == null || !payload.active() || payload.members().isEmpty()) {
            return Set.of();
        }
        Set<Integer> ids = new HashSet<>(payload.members().size() * 2);
        for (SwarmStatePayload.Member m : payload.members()) {
            ids.add(m.entityId());
        }
        return ids;
    }

    /** Count of player-commanded swarm members actively executing an attack order. */
    public static int activeAttackingSwarmCount() {
        SwarmStatePayload payload = readLastSwarmState();
        if (payload == null || !payload.active() || payload.members().isEmpty()) {
            return 0;
        }
        int attacking = 0;
        for (SwarmStatePayload.Member m : payload.members()) {
            if ("attack".equals(m.order()) && m.targetId() >= 0) {
                attacking++;
            }
        }
        return attacking;
    }
}
