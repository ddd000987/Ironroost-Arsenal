package tw.sunlittown.ironroost.gun;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.gun.scope.ZoomMethod;
import tw.sunlittown.ironroost.gun.scope.ZoomSettings;

import java.util.ArrayList;
import java.util.List;

/**
 * Scopes: the scope key, zoom levels, night vision, the shoot delay after zooming in and zooming out
 * after a shot. Rewritten from WeaponMechanics' {@code ScopeHandler} and {@code ZoomData} (MIT, see NOTICE).
 * <p>
 * What the player's view shows is kept apart from what the gun is doing ({@link GunHolder#zoomStep}):
 * {@link #sync} makes the view follow, so every way a zoom can end (another slot, the gun leaving the hand, a reload,
 * death, leaving the server, the plugin stopping, {@code deny-when} becoming true) puts the view back the same way.
 */
public final class GunScoping {

    private final GunsCore core;
    private ZoomSettings settings = ZoomSettings.DEFAULTS;
    private ZoomMethod method = ZoomMethod.ATTRIBUTE;
    private java.util.function.Predicate<java.util.UUID> clientZoom = id -> false;

    GunScoping(GunsCore core) {
        this.core = core;
    }

    /** Players whose companion mod renders scope FOV zoom natively on the client (no slowdown or PacketEvents needed). */
    public void clientZoom(java.util.function.Predicate<java.util.UUID> clientZoom) {
        this.clientZoom = clientZoom == null ? id -> false : clientZoom;
    }

    /** The zoom method really used (after falling back when PacketEvents is missing). */
    public ZoomMethod method() {
        return method;
    }

    public ZoomSettings settings() {
        return settings;
    }

    /**
     * New settings after a start or reload, or PacketEvents came or went: every zoom ends, then the port picks the method.
     * Returns what to tell the console.
     */
    List<String> apply(ZoomSettings next) {
        endAll();
        settings = next;
        List<String> notes = new ArrayList<>();
        method = core.port().selectZoom(next.method(), notes);
        List<String> log = new ArrayList<>();
        String reason = notes.isEmpty() ? "" : " (" + String.join("; ", notes) + ")";
        log.add("Scopes zoom " + switch (method) {
            case PACKETEVENTS -> "through PacketEvents (no slowdown, up to 10x)";
            case WALKSPEED -> "with the walk speed (no slowdown; 1 to 1.67x and 2.5 to 10x)";
            default -> "by slowing the player down (at most about " + String.format(java.util.Locale.ROOT, "%.1f",
                    ZoomMath.maxAttributeZoom()) + "x)";
        } + reason);
        return log;
    }

    /** PacketEvents was switched on or off while the server runs: zooms end and the method is chosen again. */
    public List<String> backendChanged() {
        return apply(settings);
    }

    // ------------------------------------------------------------------ the scope key

    /** The scope key with this gun in hand ({@link GunAction#SCOPE}): the next zoom level, or out after the last. */
    void scope(GunUse use) {
        GunHolder h = use.holder();
        ScopeSpec s = use.type().scope();
        if (!s.hasScope() || core.locks().cancel(use)) {
            return;
        }
        if (h.zooming()) {
            if (h.zoomStep() < s.zoom().size()) {
                h.setZoomStep(h.zoomStep() + 1);
                sync(use.player(), h);
                play(use.player(), use.type(), true);
            } else {
                zoomOut(use.player(), h);
            }
            return;
        }
        if (h.reloading() || h.job() != null) {
            return; // a reload zooms out (WeaponMechanics), so it can't be started either
        }
        long now = use.tick();
        if (s.unscopeAfterShot() && !h.ready(GunFiring.delay(use.type().shoot().fire(), use.stack().mode()), now)) {
            return; // the shot just zoomed out; wait for the gun to be ready again
        }
        zoomIn(use.player(), h, use.type(), now);
    }

    /** Aims the gun in hand at its first zoom level. */
    void zoomIn(Player p, GunHolder h, GunType type, long now) {
        h.setZoomStep(1);
        h.setLastScopeTick(now);
        sync(p, h);
        play(p, type, true);
    }

    /** Ends the zoom of the gun in hand, if any (a reload, a shot with unscope-after-shot, deny-when). */
    public void zoomOut(Player p, GunHolder h) {
        if (!h.zooming()) {
            return;
        }
        h.setZoomStep(0);
        sync(p, h);
        GunType type = h.holding() ? core.registry().get(h.typeId()) : null;
        if (type != null) {
            play(p, type, false);
        }
    }

    /** True while the gun may not fire yet after zooming in ({@code scope.shoot-delay-after-ticks}). */
    boolean holdsFire(GunHolder h, GunType type, long now) {
        int delay = type.scope().shootDelayAfterTicks();
        return delay > 0 && h.zooming() && h.lastScopeTick() != Long.MIN_VALUE && now - h.lastScopeTick() < delay;
    }

    /** A shot was fired: guns with {@code scope.unscope-after-shot} zoom out (after the shot, so its spread was the scoped one). */
    void afterShot(Player p, GunHolder h, GunType type) {
        if (type.scope().unscopeAfterShot()) {
            zoomOut(p, h);
        }
    }

    // ------------------------------------------------------------------ the view

    /** Direct scope command from a companion client: {@code 0} unscope, {@code 1..N} jump to step, {@code -1} cycle. */
    public void companionScope(Player p, int targetStep) {
        if (!core.running() || !core.settings().enabled() || p.isDead() || p.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        GunsCore.Held held = core.hands().inHand(p);
        if (held == null || core.hands().dualWielding(p)) {
            return;
        }
        GunHolder h = held.holder();
        GunType type = held.type();
        ScopeSpec s = type.scope();
        if (!s.hasScope()) {
            return;
        }
        long now = core.clock().now();
        boolean refused = !core.hands().mayUse(p, type) || core.hands().placeRefusal(p) != null
                || s.circumstances().blockedBy(h.situations(p, held.stack())) != null;
        if (refused && targetStep != 0) {
            if (targetStep < 0) {
                zoomOut(p, h); // the scope key only ends a zoom there
            }
            return;
        }
        if (targetStep < 0) {
            scope(new GunUse(p, h, type, held.stack(), held.slot(), GunAction.SCOPE, GunTrigger.Key.LEFT_CLICK, now));
            return;
        }
        if (targetStep == 0) {
            if (!core.locks().cancel(new GunUse(p, h, type, held.stack(), held.slot(), GunAction.SCOPE,
                    GunTrigger.Key.LEFT_CLICK, now))) { // like the scope key while a lock is under way
                zoomOut(p, h);
            }
            return;
        }
        if (h.reloading() || h.job() != null) {
            return;
        }
        if (!h.zooming() && s.unscopeAfterShot()
                && !h.ready(GunFiring.delay(type.shoot().fire(), held.stack().mode()), now)) {
            return;
        }
        int clamped = Math.clamp(targetStep, 1, s.zoom().size());
        if (clamped == h.zoomStep()) {
            return;
        }
        boolean entering = !h.zooming();
        h.setZoomStep(clamped);
        if (entering) {
            h.setLastScopeTick(now);
        }
        sync(p, h);
        play(p, type, true);
    }

    /** Current wanted zoom magnification for {@code h} (0 when not scoped). */
    public double wantedLevel(Player p, GunHolder h) {
        return wanted(p, h);
    }

    /** The zoom level the view should show for this holder now (0 = none). */
    double wanted(Player p, GunHolder h) {
        if (!h.zooming() || !h.holding() || !core.running() || !core.settings().enabled()) {
            return 0;
        }
        GunType type = core.registry().get(h.typeId());
        if (type == null || !type.scope().hasScope() || p.isDead() || p.getGameMode() == GameMode.SPECTATOR) {
            return 0;
        }
        List<Double> levels = type.scope().zoom();
        return levels.get(Math.min(levels.size(), h.zoomStep()) - 1);
    }

    /** Makes the player's view show what the gun is doing: zooms, changes the level, zooms out, night vision. */
    public void sync(Player p, GunHolder h) {
        double level = wanted(p, h);
        if (level == 0 && h.zooming()) {
            h.setZoomStep(0); // the gun can't be zoomed now (gone, unknown, switched off)
        }
        GunType type = level > 0 ? core.registry().get(h.typeId()) : null;
        boolean night = level > 0 && settings.nightVision() && type != null && type.scope().nightVision();
        GunPort port = core.port();
        if (Double.compare(level, h.shownZoom()) != 0) {
            if (clientZoom.test(p.getUniqueId())) {
                if (h.shownZoom() != 0) {
                    port.setZoom(p, 0); // clear any prior server zoom when companion takes over
                }
            } else {
                port.setZoom(p, level);
            }
        }
        if (night != h.shownNight()) {
            port.nightVision(p, night);
        }
        boolean pose = level > 0 && core.settings().aimPose();
        if (pose != h.shownPose()) {
            port.aimPose(p, pose);
        }
        h.shown(level, night, pose);
    }

    /** Every tick: a zoom whose {@code deny-when} became true ends; zoomed players keep their night vision topped up. */
    void tick(Iterable<? extends Player> online, long now) {
        for (Player p : online) {
            GunHolder h = core.holderIfAny(p.getUniqueId());
            if (h == null || (!h.zooming() && h.shownZoom() == 0 && !h.shownNight() && !h.shownPose())) {
                continue;
            }
            if (h.zooming() && h.holding()) {
                GunType type = core.registry().get(h.typeId());
                if (type != null && type.scope().circumstances().blockedBy(h.situations(p, h.current())) != null) {
                    zoomOut(p, h);
                    continue;
                }
            }
            sync(p, h);
            if (h.shownNight() && now % 20 == 0) {
                core.port().keepZoom(p);
            }
            if (h.shownPose()) {
                core.port().keepAimPose(p, now % 10 == 0);
            }
        }
    }

    /** Ends every zoom (the plugin stops, the zoom method changes). */
    void endAll() {
        for (Player p : core.platform().onlinePlayers()) {
            GunHolder h = core.holderIfAny(p.getUniqueId());
            if (h != null) {
                end(p, h);
            }
        }
    }

    /** Ends this holder's zoom and puts the view back, whatever the gun is doing now. */
    void end(Player p, GunHolder h) {
        h.setZoomStep(0);
        GunPort port = core.port();
        if (h.shownZoom() != 0) {
            port.setZoom(p, 0);
        }
        if (h.shownNight()) {
            port.nightVision(p, false);
        }
        if (h.shownPose()) {
            port.aimPose(p, false);
        }
        h.shown(0, false, false);
    }

    /** The guns whose zoom levels this zoom method can't reach (for /ars status), with what they really get. */
    public List<String> cappedGuns() {
        List<String> out = new ArrayList<>();
        for (GunType t : core.registry().types()) {
            List<String> levels = new ArrayList<>();
            boolean capped = false;
            for (double level : t.scope().zoom()) {
                double reach = method.reach(level);
                capped |= Math.abs(reach - level) > 1e-6;
                levels.add(trim(level) + (Math.abs(reach - level) > 1e-6 ? "→" + trim(reach) : ""));
            }
            if (capped) {
                out.add(t.id() + " (" + String.join(", ", levels) + ")");
            }
        }
        return out;
    }

    private static String trim(double d) {
        return String.format(java.util.Locale.ROOT, "%.2f", d).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private void play(Player p, GunType type, boolean in) {
        ScopeEffects fx = type.part(ScopeEffects.class);
        if (fx == null) {
            return;
        }
        for (ShotEffects.Sound s : in ? fx.in() : fx.out()) {
            p.playSound(p.getLocation(), s.name(), s.volume(), s.pitch());
        }
    }
}
