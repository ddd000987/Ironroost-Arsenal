package tw.sunlittown.ironroost.companion.fabric;

import net.minecraft.client.player.LocalPlayer;
import tw.sunlittown.ironroost.companion.CompanionProtocol;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Live client-side state for the Ironroost-Arsenal companion: synced server config, HUD snapshots, smooth per-frame
 * zoom & recoil interpolation, and hitmarker decay timers.
 */
public final class CompanionState {

    private static final CompanionState INSTANCE = new CompanionState();

    private volatile boolean connected;
    private volatile CompanionProtocol.ServerConfig serverConfig;
    private volatile Map<String, CompanionProtocol.GunMeta> gunMetas = Map.of();
    private volatile CompanionProtocol.HudState hudState = CompanionProtocol.HudState.EMPTY;
    private volatile CompanionProtocol.DroneHud droneHud = CompanionProtocol.DroneHud.EMPTY;

    // Smooth zoom state (updated per render frame)
    private float currentZoom = 1.0f;
    private float targetZoom = 1.0f;

    // Smooth high-FPS recoil state (updated per render frame)
    private float recoilYawLeft;
    private float recoilPitchLeft;
    private float recoilSmoothing = 0.4f;
    private float shotBloom;
    private long lastFrameNanos = System.nanoTime();

    // Hitmarker feedback state
    private int hitmarkerKind = -1;
    private long hitmarkerUntilMs;

    private CompanionState() {
    }

    public static CompanionState get() {
        return INSTANCE;
    }

    public boolean connected() {
        return connected;
    }

    public CompanionProtocol.ServerConfig serverConfig() {
        return serverConfig;
    }

    public CompanionProtocol.GunMeta gunMeta(String typeId) {
        return typeId == null ? null : gunMetas.get(typeId);
    }

    public CompanionProtocol.HudState hudState() {
        return hudState;
    }

    public CompanionProtocol.DroneHud droneHud() {
        return droneHud;
    }

    public float currentZoom() {
        return currentZoom;
    }

    public float targetZoom() {
        return targetZoom;
    }

    public float shotBloom() {
        return shotBloom;
    }

    public int hitmarkerKind() {
        return hitmarkerKind;
    }

    /** Returns {@code [0, 1]} hitmarker opacity (0 when inactive). */
    public float hitmarkerAlpha() {
        long now = System.currentTimeMillis();
        if (hitmarkerKind < 0 || now >= hitmarkerUntilMs) {
            return 0f;
        }
        float duration = hitmarkerKind == CompanionProtocol.HIT_KILL ? 320f : 220f;
        return Math.clamp((hitmarkerUntilMs - now) / duration, 0f, 1f);
    }

    public void onServerConfig(CompanionProtocol.ServerConfig cfg) {
        this.connected = true;
        this.serverConfig = cfg;
        Map<String, CompanionProtocol.GunMeta> map = new HashMap<>();
        for (CompanionProtocol.GunMeta g : cfg.guns()) {
            map.put(g.id(), g);
        }
        this.gunMetas = Collections.unmodifiableMap(map);
    }

    public void onHudState(CompanionProtocol.HudState state) {
        this.hudState = state == null ? CompanionProtocol.HudState.EMPTY : state;
        if (this.hudState.holdingGun() && this.hudState.zoomLevel() > 1.01f) {
            this.targetZoom = this.hudState.zoomLevel();
        } else {
            this.targetZoom = 1.0f;
        }
        if (!this.hudState.holdingGun()) {
            this.recoilYawLeft = 0f;
            this.recoilPitchLeft = 0f;
        }
    }

    public void onRecoil(CompanionProtocol.Recoil recoil) {
        if (recoil == null) {
            return;
        }
        // the server leaves the whole kick to this client: without smoothing it comes at once, never not at all
        this.recoilSmoothing = CompanionConfig.get().smoothRecoil ? Math.clamp(recoil.smoothing(), 0.05f, 1.0f) : 1.0f;
        this.recoilYawLeft += recoil.yaw();
        this.recoilPitchLeft += recoil.pitchUp();
        this.shotBloom = Math.min(1.5f, this.shotBloom + 0.45f);
    }

    public void onHitmarker(int kind) {
        this.hitmarkerKind = kind;
        long duration = kind == CompanionProtocol.HIT_KILL ? 320L : 220L;
        this.hitmarkerUntilMs = System.currentTimeMillis() + duration;
    }

    public void onDroneHud(CompanionProtocol.DroneHud hud) {
        this.droneHud = hud == null ? CompanionProtocol.DroneHud.EMPTY : hud;
    }

    /** Called every render frame to interpolate zoom, recoil, and crosshair bloom smoothly at full display FPS. */
    public void onRenderFrame(LocalPlayer player) {
        long now = System.nanoTime();
        float dt = Math.min(0.1f, Math.max(0f, (now - lastFrameNanos) / 1_000_000_000f));
        lastFrameNanos = now;

        // FOV zoom; the server leaves it to this client, so without smoothing it jumps there
        float desiredZoom = connected ? targetZoom : 1.0f;
        float zoomAlpha = CompanionConfig.get().smoothZoom ? 1.0f - (float) Math.exp(-16.0 * dt) : 1.0f;
        currentZoom += (desiredZoom - currentZoom) * zoomAlpha;
        if (Math.abs(currentZoom - desiredZoom) < 0.002f) {
            currentZoom = desiredZoom;
        }

        // Crosshair bloom decay
        if (shotBloom > 0f) {
            shotBloom = Math.max(0f, shotBloom - dt * 3.8f);
        }

        // High-FPS smooth recoil (matches server's 20ms exponential rate smoothly across arbitrary frame rates)
        if (player != null && !player.isDeadOrDying() && (Math.abs(recoilYawLeft) > 0.001f || Math.abs(recoilPitchLeft) > 0.001f)) {
            float steps = dt / 0.020f; // equivalent 20ms WeaponMechanics steps elapsed this frame
            float fraction = recoilSmoothing >= 0.999f ? 1.0f
                    : (float) (1.0 - Math.pow(1.0 - recoilSmoothing, steps));
            float dyaw = Math.abs(recoilYawLeft) < 0.02f ? recoilYawLeft : recoilYawLeft * fraction;
            float dpitch = Math.abs(recoilPitchLeft) < 0.02f ? recoilPitchLeft : recoilPitchLeft * fraction;
            recoilYawLeft -= dyaw;
            recoilPitchLeft -= dpitch;
            // Entity#turn multiplies by 0.15; positive pitch in Entity#turn tilts downward, so negate pitchUp
            player.turn(dyaw / 0.15, -dpitch / 0.15);
        }
    }

    public void reset() {
        connected = false;
        serverConfig = null;
        gunMetas = Map.of();
        hudState = CompanionProtocol.HudState.EMPTY;
        droneHud = CompanionProtocol.DroneHud.EMPTY;
        currentZoom = 1.0f;
        targetZoom = 1.0f;
        recoilYawLeft = 0f;
        recoilPitchLeft = 0f;
        shotBloom = 0f;
        hitmarkerKind = -1;
        hitmarkerUntilMs = 0L;
    }
}
