package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.drone.weapon.HomingMissileWeapon;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.ironroost.target.FilterChain;
import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.target.TargetContext;
import tw.sunlittown.ironroost.target.TargetFilter;
import tw.sunlittown.ironroost.weapon.ResolvedStats;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Players who fly their drone by hand, looking out from it ({@link DroneSeats}). Their body stays behind and can be hurt,
 * which brings them back; so does anything that happens to the drone. Main thread only.
 */
public final class DronePilots {

    /** The share of the way to the speed the keys ask for that the drone gains or loses in a tick: it stops in a third of a second. */
    private static final double EASE = 0.3;
    private static final int SHOW_TICKS = 5, WARN_TICKS = 20, TOLD_TICKS = 50;
    /** How far ahead the drone's gun points (blocks). */
    private static final double AHEAD = 32;

    private static final class Flown {
        final UUID player;
        final ActiveDrone drone;
        final DroneSeats.Seat seat;
        Vector speed = new Vector();
        /** Where the player's game shows them their eyes: a little behind the drone. */
        final Vector eyes;
        /** Keys still held from before they took off do nothing until they are let go. */
        boolean mayRise, maySink;
        final PilotGun gun;
        /** Until this tick the line above the hotbar says how to fly. */
        final long told;
        DroneItems.Frame frame = DroneItems.Frame.NONE;

        Flown(UUID player, ActiveDrone drone, DroneSeats.Seat seat, PilotGun gun, long told) {
            this.gun = gun;
            this.told = told;
            this.player = player;
            this.drone = drone;
            this.seat = seat;
            this.eyes = drone.body().middle().toVector();
        }
    }

    /** The share of its health below which a drone is about to break down. */
    private static final double LOW_HEALTH = 0.25;

    private final DronesCore core;
    private PackSoundRouter sounds;
    private final Map<UUID, Flown> flown = new HashMap<>();
    /** When each player was last hurt. */
    private final Map<UUID, Long> hurt = new HashMap<>();

    DronePilots(DronesCore core, FilterChain rules) {
        this.core = core;
        rules.register(new TargetFilter() {
            public String id() { return "piloting"; }
            public int order() { return 5; }
            public boolean safety() { return true; }
            public boolean appliesTo(Purpose purpose) { return true; }
            public boolean allows(TargetContext c) {
                // the figure a pilot left behind is a player, whom none of the rules for players would know
                return !flies(c.candidate()) && seats().standsFor(c.candidate()) == null;
            }
        });
    }

    private DroneSettings.Pilot settings() {
        return core.settings().pilot();
    }

    private DroneSeats seats() {
        return core.platform().droneSeats();
    }

    /** True for a player who is at their drone: whatever would be done to them there is done to the drone. */
    public boolean flies(Entity e) {
        return e instanceof Player && flown.containsKey(e.getUniqueId());
    }

    /** Where this player's body is: what they left behind while they fly a drone. */
    Location bodyOf(Player p) {
        Flown f = flown.get(p.getUniqueId());
        return f == null ? p.getLocation() : f.seat.home();
    }

    /** The mark of the drone a player flies, or null. */
    DroneBodies.Tag tagOf(Player p) {
        Flown f = flown.get(p.getUniqueId());
        return f == null ? null : new DroneBodies.Tag(f.drone.drone().id(), f.drone.generation(), p.getUniqueId());
    }

    /** A player was hurt: they can't get away into their drone for a while. */
    public void hurt(Player p) {
        if (settings().hurtTicks() > 0) {
            hurt.put(p.getUniqueId(), core.clock().now());
        }
    }

    // ------------------------------------------------------------------ getting on

    /** Why this player can't take the controls now, or null. */
    private DronesCore.Answer refusal(Player p) {
        if (!settings().enabled()) {
            return DronesCore.Answer.no("pilot.off");
        }
        if (!p.hasPermission(DronesCore.PERM_USE)) {
            return DronesCore.Answer.no("no-permission", "type", "");
        }
        if (!p.hasPermission(DronesCore.PERM_PILOT)) {
            return DronesCore.Answer.no("pilot.no-permission");
        }
        if (!core.control().holds(p, false)) {
            return DronesCore.Answer.no("pilot.no-controller");
        }
        ActiveDrone a = core.activeOf(p);
        if (a == null || a.dying()) {
            return DronesCore.Answer.no("controller.no-drone");
        }
        DronesCore.Answer noPower = core.outages().refusal(a);
        if (noPower != null) {
            return noPower;
        }
        DroneType type = core.type(a.drone().typeId());
        if (type == null || type.stationary()) {
            return DronesCore.Answer.no("controller.stationary");
        }
        if (!byHand(type)) {
            return DronesCore.Answer.no("pilot.not-this");
        }
        Location at = p.getLocation(), drone = a.body().location();
        double most = settings().maxDistance();
        if (!a.body().valid() || !Worlds.same(at, drone) || at.distanceSquared(drone) > most * most) {
            return DronesCore.Answer.no("pilot.too-far");
        }
        if (p.isDead() || p.isInsideVehicle() || p.isGliding() || p.isSleeping() || !((Entity) p).isOnGround()
                || p.getGameMode() == GameMode.SPECTATOR) {
            return DronesCore.Answer.no("pilot.stand");
        }
        Long when = hurt.get(p.getUniqueId());
        long left = when == null ? 0 : when + settings().hurtTicks() - core.clock().now();
        return left > 0 ? DronesCore.Answer.no("pilot.hurt", "seconds", (left + 19) / 20) : null;
    }

    /** False for a type whose file says that nobody flies it by hand. */
    private static boolean byHand(DroneType type) {
        return type.def().settings().getBoolean("pilot.enabled", true);
    }

    /** True if the menu offers the player to fly the drone that is out. */
    boolean offered(Player p, ActiveDrone a) {
        DroneType type = core.type(a.drone().typeId());
        return settings().enabled() && type != null && !type.stationary() && byHand(type) && p.hasPermission(DronesCore.PERM_PILOT)
                && core.control().holds(p, false);
    }

    /** The player takes the controls of the drone they have out. */
    public DronesCore.Answer start(Player p) {
        if (flown.containsKey(p.getUniqueId())) {
            return DronesCore.Answer.no("none");
        }
        DronesCore.Answer no = refusal(p);
        if (no != null) {
            return no;
        }
        ActiveDrone a = core.activeOf(p);
        core.release(a);
        core.runtimes().get(a.drone().id(), core.clock().now()).lock().clear();
        a.setFacing(null, false);
        a.setMode(ActiveDrone.Mode.MANUAL);
        DroneSeats.Seat seat = seats().board(p, a.body().middle(), a.body());
        if (seat == null) {
            a.setMode(ActiveDrone.Mode.RETURN);
            return DronesCore.Answer.no("pilot.cant");
        }
        Flown f = new Flown(p.getUniqueId(), a, seat, new PilotGun(core),
                core.clock().now() + TOLD_TICKS);
        flown.put(p.getUniqueId(), f);
        frame(p, f, false);
        return DronesCore.Answer.ok(core.weapon(core.stats(core.player(p.getUniqueId()), a.drone())) instanceof HomingMissileWeapon
                ? "pilot.started-missile" : "pilot.started");
    }

    // ------------------------------------------------------------------ getting off

    /** Puts a player back into their body, if they fly a drone. {@code why}: a language key under drone.pilot, or null. */
    public void stop(Player p, String why) {
        Flown f = flown.remove(p.getUniqueId());
        if (f == null) {
            return;
        }
        if (f.drone.mode() == ActiveDrone.Mode.MANUAL) {
            core.release(f.drone); // it flies back on its own
        }
        f.seat.leave();
        core.rotors().left(p);
        setFrame(p, f, DroneItems.Frame.NONE);
        if (why != null) {
            core.control().tell(p, DronesCore.Answer.ok("pilot." + why));
        }
    }

    /** Everybody goes back (the plugin stops). */
    void stopAll() {
        for (UUID id : new ArrayList<>(flown.keySet())) {
            Player p = core.platform().player(id);
            if (p != null) {
                stop(p, null);
            } else {
                flown.remove(id).seat.leave();
                core.rotors().forget(id);
            }
        }
        hurt.clear();
    }

    void forget(UUID player) {
        hurt.remove(player);
    }

    /** Before the drones' turn: whoever has no drone to fly any more goes back. */
    void tick() {
        if (flown.isEmpty()) {
            return;
        }
        for (Flown f : new ArrayList<>(flown.values())) {
            Player p = core.platform().player(f.player);
            if (p == null) {
                flown.remove(f.player);
                f.seat.leave();
                core.rotors().forget(f.player);
            } else if (core.activeOf(p) != f.drone) {
                stop(p, "drone-gone");
            } else if (f.drone.mode() != ActiveDrone.Mode.MANUAL) {
                stop(p, f.drone.down() ? "no-power" : "ended");
            } else if (!f.seat.taken()) {
                stop(p, "ended");
            } else if (!core.control().holds(p, false)) {
                stop(p, "no-controller");
            } else if (!settings().enabled()) {
                stop(p, "off");
            } else if (core.type(f.drone.drone().typeId()) instanceof DroneType type && !byHand(type)) {
                stop(p, "not-this");
            }
        }
    }

    // ------------------------------------------------------------------ flying

    /** One tick of a drone flown by hand: it goes where the keys say and looks where its pilot does. */
    void step(PlayerDrones s, ActiveDrone a, DroneType type, ResolvedStats stats, Player p, long now) {
        Flown f = flown.get(s.player());
        if (f == null || f.drone != a) {
            core.release(a);
            return;
        }
        DroneSeats.Keys keys = f.seat.keys();
        f.mayRise |= !keys.up();
        f.maySink |= !keys.down();
        Location view = p.getLocation();
        Vector wanted = wanted(keys, view.getYaw(), f.mayRise, f.maySink).multiply(type.speed(stats) / 20);
        f.speed.add(wanted.subtract(f.speed).multiply(EASE));
        if (f.speed.lengthSquared() < 1e-5) {
            f.speed.zero();
        }
        Location from = a.body().location();
        Location to = core.platform().droneBodies().glide(from, f.speed);
        if (!sameBlock(from, to) && !mayEnter(p, from, to)) {
            to = from;
        }
        if (flown.get(s.player()) != f) {
            return; // another plugin moved them away meanwhile
        }
        f.speed = to.toVector().subtract(from.toVector()); // what a wall stopped is gone
        double gone = to.distance(f.seat.home()), most = settings().maxDistance();
        if (gone > most) {
            stop(p, "far");
            return;
        }
        to.setYaw(view.getYaw());
        to.setPitch(view.getPitch());
        a.body().move(to);
        a.body().lookAt(a.body().eye().add(view.getDirection().multiply(AHEAD)));
        Location middle = a.body().middle();
        f.seat.move(middle);
        core.rotors().step(p, f.speed.length(), now);
        f.eyes.add(middle.toVector().subtract(f.eyes).multiply(1.0 / DroneSeats.GLIDE_TICKS));
        f.gun.step(s, a, type, stats, p, eyes(f, view), now);
        if (flown.get(s.player()) != f) {
            return; // the shot brought them back
        }
        core.control().mark(a, p, core.weapon(stats), now);
        double max = core.maxHealth(s, a.drone());
        boolean far = gone > most - settings().warnWithin(), alert = far || a.drone().health(max) <= max * LOW_HEALTH;
        frame(p, f, alert);
        if (alert && now % WARN_TICKS == 0) {
            sound(p, "alert");
        }
        if (now >= f.told) {
            show(p, a, core.capacity(s, a.drone()), max, gone, far, now, () -> f.gun.status(s, a, type, stats, eyes(f, view), now));
        }
    }

    /** Shots go where the player sees their crosshair, also while they fly sideways. */
    private static Location eyes(Flown f, Location view) {
        Location eyes = f.eyes.toLocation(view.getWorld());
        eyes.setYaw(view.getYaw());
        eyes.setPitch(view.getPitch());
        return eyes;
    }

    /** A player at their drone pressed the use key, or still holds it. */
    void use(Player p) {
        Flown f = flown.get(p.getUniqueId());
        if (f != null) {
            f.gun.press();
        }
    }

    /** A player at their drone pressed the attack key. */
    void attack(Player p) {
        Flown f = flown.get(p.getUniqueId());
        if (f != null) {
            f.gun.attack();
        }
    }

    /** Shows a pilot the fire of their drone. */
    void flash(Player p, UUID unit, Location seen, double size) {
        Flown f = p == null ? null : flown.get(p.getUniqueId());
        if (f != null) {
            f.seat.flash(unit, seen, size);
        }
    }

    /** Shows a pilot their healing beam in this tick. False if they don't see it. */
    boolean healBeam(Player p, Location seen, double far) {
        Flown f = p == null ? null : flown.get(p.getUniqueId());
        return f != null && f.seat.healBeam(seen.getPitch(), far);
    }

    /** The way the keys ask for, at most one block long. */
    static Vector wanted(DroneSeats.Keys k, float yaw, boolean mayRise, boolean maySink) {
        double ahead = (k.forward() ? 1 : 0) - (k.backward() ? 1 : 0), right = (k.right() ? 1 : 0) - (k.left() ? 1 : 0);
        double up = (k.up() && mayRise ? 1 : 0) - (k.down() && maySink ? 1 : 0);
        double turn = Math.toRadians(yaw), sin = Math.sin(turn), cos = Math.cos(turn);
        Vector way = new Vector(-sin * ahead - cos * right, up, cos * ahead - sin * right);
        return way.lengthSquared() > 1 ? way.normalize() : way;
    }

    /** Asks other plugins as if the player walked there: one that keeps players out of a region keeps the drone out. */
    private boolean mayEnter(Player p, Location from, Location to) {
        PlayerMoveEvent e = new PlayerMoveEvent(p, from.clone(), to.clone());
        core.platform().callEvent(e);
        return !e.isCancelled() && to.equals(e.getTo());
    }

    private static boolean sameBlock(Location a, Location b) {
        return a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ();
    }

    private String nameOf(LivingEntity e) {
        DroneBodies.Tag drone = core.platform().droneBodies().tagOf(e);
        PlayerDrones other = drone == null ? null : core.ownerOfActive(drone.unitId());
        return other != null ? other.name() : e.getName() == null ? "?" : e.getName();
    }

    /** Health, ammo, distance and target above the hotbar. */
    private void show(Player p, ActiveDrone a, long capacity, double max, double gone, boolean far, long now,
                      Supplier<Component> weapon) {
        if (now % SHOW_TICKS == 0) {
            Drone d = a.drone();
            p.sendActionBar(core.lang().message(far ? "drone.pilot.view-far" : "drone.pilot.view",
                    "health", DronesCore.fmt(d.health(max)), "max", DronesCore.fmt(max), "ammo", core.ammo().ammoShown(d),
                    "capacity", capacity, "distance", Math.round(gone), "most", Math.round(settings().maxDistance()), "weapon", weapon.get(),
                    "lock", a.chosen() == null ? Component.empty() : core.lang().get("drone.pilot.lock", "target", nameOf(a.chosen()))));
        }
    }

    // ------------------------------------------------------------------ what only the pilot sees and hears

    /** Live snapshot for a companion client HUD while piloting a drone. */
    public record PilotTelemetry(double health, double maxHealth, int ammo, int capacity,
                                 double distance, double maxDistance, boolean alert, String lockedTarget) {
    }

    /** Returns live pilot telemetry for {@code player}, or null when they are not piloting a drone. */
    public PilotTelemetry telemetry(UUID player) {
        Flown f = player == null ? null : flown.get(player);
        if (f == null) {
            return null;
        }
        PlayerDrones s = core.player(player);
        if (s == null) {
            return null;
        }
        ActiveDrone a = f.drone;
        Drone d = a.drone();
        double max = core.maxHealth(s, d);
        double health = d.health(max);
        long cap = core.capacity(s, d);
        boolean inf = d.ammo().hasBox() || !core.ammo().takesAmmo(d);
        int ammo = inf ? -1 : (int) Math.min(Integer.MAX_VALUE, d.ammo().total());
        int capacity = inf ? -1 : (int) Math.min(Integer.MAX_VALUE, cap);
        double dist = a.body().location().distance(f.seat.home());
        double maxDist = settings().maxDistance();
        boolean alert = dist > maxDist - settings().warnWithin() || health <= max * LOW_HEALTH;
        String lock = a.chosen() == null ? "" : nameOf(a.chosen());
        return new PilotTelemetry(health, max, ammo, capacity, dist, maxDist, alert, lock);
    }

    /** {@code sounds}: who hears the resource pack's sounds, and so sees its frame. */
    public void sounds(PackSoundRouter sounds) {
        this.sounds = sounds;
    }

    private void frame(Player p, Flown f, boolean alert) {
        boolean shown = settings().frame() && sounds != null && sounds.hasPack(p);
        setFrame(p, f, !shown ? DroneItems.Frame.NONE : alert ? DroneItems.Frame.ALERT : DroneItems.Frame.CALM);
    }

    private void setFrame(Player p, Flown f, DroneItems.Frame frame) {
        if (f.frame != frame) {
            f.frame = frame;
            DroneItems items = core.platform().droneItems();
            items.frame(items.held(p, false), frame);
        }
    }

    /** Plays the pilot one of the pack's {@code pilot.} sounds; without the pack, the controller's sound that is most like it. */
    void sound(Player p, String event) {
        DroneSettings.Sound plain = core.settings().controller().sound(switch (event) {
            case "start" -> "send";
            case "lock" -> "lock";
            case "alert", "empty" -> "refused";
            default -> "recall";
        });
        if (plain != null) {
            play(p, plain, "pilot." + event);
        }
    }

    /** Plays one player the pack's sound {@code packed}; without the pack, {@code plain}. */
    void play(Player p, DroneSettings.Sound plain, String packed) {
        if (sounds != null) {
            sounds.playPrivate(p, new PackSoundRouter.Cue(plain.name(), plain.volume(), plain.pitch()),
                    new PackSoundRouter.Cue("ironroost:" + packed, 1, 1));
        } else {
            p.playSound(p.getLocation(), plain.name(), plain.volume(), plain.pitch());
        }
    }
}
