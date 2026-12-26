package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.gun.explode.Guidance;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.turrets.platform.OrderMark;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Locking on with a guided launcher ({@link GuidedSpec}): the shoot key raises it and is held on somebody or on a place
 * until the lock is there; the scope key then fires. Letting go, zooming out or losing sight of the target ends the lock
 * without a shot. Main thread only.
 */
public final class GunLocks {

    /** One player's lock, on its way or there. */
    private static final class Lock {
        final UUID gun;
        final LivingEntity target;      // or null for a place
        final Vector place;             // just off the face of its block
        final Location mark;            // where the arrow points over a place
        int held;
        int lost;
        int nextBeep;

        Lock(UUID gun, LivingEntity target, Vector place, Location mark) {
            this.gun = gun;
            this.target = target;
            this.place = place;
            this.mark = mark;
        }

        Vector aim() {
            return target == null ? place : Aim.point(target).toVector();
        }
    }

    /** How wide the look is that picks somebody (blocks). */
    private static final double PICKS = 0.8;
    /** How far off its block a place is, so that nothing is in between. */
    private static final double OFF = 0.1;
    private static final double OVER_HEAD = 0.62, OVER_PLACE = 0.45;
    /** Ticks between two beeps at the start of a lock and at its end. */
    private static final double FIRST_BEEPS = 6.5, LAST_BEEPS = 1.6;
    private static final int WARN_EVERY = 8, TELL_EVERY = 10, DOT_EVERY = 3, BAR = 20;

    private final GunsCore core;
    private final Map<UUID, Lock> locks = new HashMap<>();
    /** Whose launcher the shoot key raised, and which: it is lowered again when they let go. */
    private final Map<UUID, UUID> raised = new HashMap<>();
    /** Who fired and still holds the shoot key: nothing starts again until they let go. */
    private final Set<UUID> spent = new HashSet<>();

    private java.util.function.Predicate<UUID> firesOnRelease = id -> false;

    GunLocks(GunsCore core) {
        this.core = core;
    }

    /** Players whose companion mod fires when the button that locks on is let go; they are told so. */
    public void firesOnRelease(java.util.function.Predicate<UUID> who) {
        this.firesOnRelease = who;
    }

    /** The shoot key, pressed or still held, with a gun that can fire. */
    void hold(Player p, GunHolder h, GunType type, long now) {
        UUID id = p.getUniqueId();
        if (locks.containsKey(id) || core.hands().dualWielding(p)) {
            return;
        }
        ScopeSpec scope = type.scope();
        if (scope.hasScope() && !h.zooming()) {
            if (scope.circumstances().blockedBy(h.situations(p, h.current())) == null) {
                core.scoping().zoomIn(p, h, type, now);
                raised.put(id, h.gunId());
            }
            return; // the lock starts with a later press, once scope.shoot-delay-after-ticks is over
        }
        GuidedSpec spec = GuidedSpec.of(type);
        Location eye = core.port().eye(p);
        if (eye == null || eye.getWorld() == null) {
            return;
        }
        BulletHit hit = core.bulletWorld().trace(eye.getWorld(), eye.toVector(), eye.getDirection(), spec.range(), PICKS,
                p.getUniqueId());
        if (hit == null) {
            tell(p, "nothing");
            return;
        }
        if (hit.along() < spec.minRange()) {
            tell(p, "too-close");
            return;
        }
        LivingEntity target = hit.entity();
        if (target != null && !mayLock(p, target, eye)) {
            tell(p, "refused");
            return;
        }
        Vector out = hit.face() == null ? eye.getDirection().multiply(-1) : hit.face();
        locks.put(id, new Lock(h.gunId(), target, hit.point().clone().add(out.clone().multiply(OFF)),
                hit.point().clone().add(out.clone().multiply(0.4)).add(new Vector(0, OVER_PLACE, 0)).toLocation(eye.getWorld())));
    }

    private boolean mayLock(Player p, LivingEntity target, Location eye) {
        if (target instanceof Player other && !p.canSee(other)) {
            return false;
        }
        var drone = core.droneTag(target);
        return (drone != null ? core.firing().droneRefusal(p, drone, target, eye, target.getLocation())
                : core.firing().refusal(p, target, eye, target.getLocation())) == null;
    }

    /** The scope key: fires once the lock is there. Before that, and without the shoot key held, it does nothing. */
    void launch(GunUse use) {
        Player p = use.player();
        GunHolder h = use.holder();
        GunType type = use.type();
        UUID id = p.getUniqueId();
        Lock l = locks.get(id);
        if (l == null || !l.gun.equals(h.gunId()) || l.held < GuidedSpec.of(type).lockTicks()
                || GunInput.circumstances(type, GunAction.SHOOT).blockedBy(h.situations(p, h.current())) != null) {
            return;
        }
        if (core.firing().fireShot(p, h, type, use.tick())) { // takes the lock along; another plugin may stop the shot
            locks.remove(id);
            spent.add(id);
        }
    }

    /** True while the shoot key is still held from before the last shot: it does nothing until it is let go. */
    boolean spent(UUID player) {
        return spent.contains(player);
    }

    /** The companion mod says that the shoot key was let go. */
    public void letGo(Player p) {
        spent.remove(p.getUniqueId());
        GunHolder h = core.holderIfAny(p.getUniqueId());
        if (h != null) {
            h.setLastShootPress(Long.MIN_VALUE);
        }
    }

    /** True while the shoot key counts as held. */
    private static boolean holding(Player p, GunHolder h, long now) {
        return h.lastShootPress() != Long.MIN_VALUE && now - h.lastShootPress() <= GunFiring.holdTicks(p);
    }

    /** Takes the player's lock for the shot they fire: how its missile finds the way. */
    Guidance take(Player p, GunType type, FireMode mode) {
        Lock l = locks.remove(p.getUniqueId());
        return l == null ? null : new Guidance(GuidedSpec.of(type).flight(), type.shoot().fire().projectile().speedPerTick(),
                l.target, l.aim(), mode == FireMode.TOP);
    }

    /** True while this player locks on, or has. */
    public boolean locking(UUID player) {
        return locks.containsKey(player);
    }

    /** Lock progress in {@code [0, 1]} ({@code >= 1} when locked), or {@code -1} if not currently locking. */
    public float lockProgress(UUID player, GunType type) {
        Lock l = locks.get(player);
        if (l == null || type == null) {
            return -1f;
        }
        GuidedSpec spec = GuidedSpec.of(type);
        if (spec == null || spec.lockTicks() <= 0) {
            return -1f;
        }
        return Math.min(1f, (float) l.held / (float) spec.lockTicks());
    }

    void forget(UUID player) {
        locks.remove(player);
        raised.remove(player);
        spent.remove(player);
    }

    void clear() {
        locks.clear();
        raised.clear();
        spent.clear();
    }

    void tick(long now) {
        for (UUID id : List.copyOf(locks.keySet())) {
            Lock l = locks.get(id);
            Player p = core.platform().player(id);
            GunHolder h = core.holderIfAny(id);
            GunType type = h == null || !h.holding() ? null : core.registry().get(h.typeId());
            GuidedSpec spec = type == null ? null : GuidedSpec.of(type);
            if (p == null || spec == null || !l.gun.equals(h.gunId())) {
                locks.remove(id);
                continue;
            }
            l.lost = sees(p, l, spec) ? 0 : l.lost + 1;
            boolean ended = type.scope().hasScope() && !h.zooming() || h.reloading() || GunFiring.out(p) || l.lost > spec.graceTicks();
            boolean letGo = !holding(p, h, now);
            if (ended || letGo) {
                locks.remove(id);
                core.sounds().toOne(p, type, "lock-lost", spec);
                tell(p, letGo ? "cancelled" : "lost");
                continue;
            }
            step(p, l, type, spec);
        }
        raised.entrySet().removeIf(e -> {
            Player p = core.platform().player(e.getKey());
            GunHolder h = core.holderIfAny(e.getKey());
            if (p == null || h == null || !h.holding() || !h.zooming() || !e.getValue().equals(h.gunId())) {
                return true;
            }
            if (holding(p, h, now)) {
                return false;
            }
            core.scoping().zoomOut(p, h);
            return true;
        });
        spent.removeIf(id -> {
            Player p = core.platform().player(id);
            GunHolder h = core.holderIfAny(id);
            return p == null || h == null || !holding(p, h, now);
        });
    }

    private void step(Player p, Lock l, GunType type, GuidedSpec spec) {
        int whole = spec.lockTicks();
        if (l.lost == 0 || l.held >= whole) {
            l.held++;
        }
        if (l.held < whole) {
            if (l.held >= l.nextBeep) {
                l.nextBeep = l.held + (int) Math.round(FIRST_BEEPS + (LAST_BEEPS - FIRST_BEEPS) * l.held / whole);
                core.sounds().toOne(p, type, "lock-tick", spec);
            }
            int full = BAR * l.held / whole;
            p.sendActionBar(core.lang().message("gun.lock.locking", "done", "|".repeat(full), "left", "|".repeat(BAR - full)));
        } else {
            if (l.held == whole) {
                core.sounds().toOne(p, type, "locked", spec);
            }
            if ((l.held - whole) % TELL_EVERY == 0) {
                tell(p, firesOnRelease.test(p.getUniqueId()) ? "locked-release" : "locked");
            }
            mark(p, l);
        }
        if (spec.warn() && l.target instanceof Player victim && l.held % WARN_EVERY == 1) {
            core.sounds().toOne(victim, type, "lock-warning", spec);
            tell(victim, "warning");
        }
    }

    /** True if the target is there, in range, near the middle of the view and with nothing in between. */
    private boolean sees(Player p, Lock l, GuidedSpec spec) {
        Location eye = core.port().eye(p);
        if (eye == null || eye.getWorld() != l.mark.getWorld()
                || l.target != null && (l.target.isDead() || !l.target.isValid() || l.target.getLocation().getWorld() != eye.getWorld())) {
            return false;
        }
        Vector way = l.aim().clone().subtract(eye.toVector());
        double far = way.length();
        if (far < spec.minRange() || far > spec.range() + 1) {
            return false;
        }
        double size = l.target == null ? 0 : Math.atan(l.target.getHeight() / 2 / far);
        if (way.angle(eye.getDirection()) > spec.angle() + size) {
            return false;
        }
        return core.bulletWorld().traceBlocks(eye.getWorld(), eye.toVector(), way.multiply(1 / far), far) == null;
    }

    private void mark(Player p, Lock l) {
        Location over = l.target == null ? l.mark
                : l.target.getLocation().clone().add(0, l.target.getHeight() + OVER_HEAD, 0);
        if (!core.platform().visuals().orderMark(p, over, OrderMark.LOCK) && l.held % DOT_EVERY == 0) {
            core.platform().visuals().particle(List.of(p), over, "SMALL_FLAME", 1, 0);
        }
    }

    private void tell(Player p, String key) {
        p.sendActionBar(core.lang().message("gun.lock." + key));
    }
}
