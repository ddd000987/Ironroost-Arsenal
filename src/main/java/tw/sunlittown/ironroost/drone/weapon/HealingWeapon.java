package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.drone.Worlds;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.target.HealTargets;
import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.turrets.combat.HealBeams;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * The drone side of the {@code healing} behavior (the healing turret's): its beam stays on a hurt friend
 * within range until they are well, the most hurt first unless the owner chose otherwise, and heals others in a circle
 * around them too ({@link HealBeams}). It reads the same {@code healing:} section as the turret.
 */
public final class HealingWeapon implements DroneWeapon {

    public static final String ID = "healing";

    /** A hurt friend, the share of its health it has left, and whether the beam is on it already. */
    private record Hurt(LivingEntity friend, double share, boolean held) {
        /** The one in the beam, then the most hurt first; equally hurt ones always in the same order. */
        static final Comparator<Hurt> ORDER = Comparator.<Hurt, Boolean>comparing(h -> !h.held())
                .thenComparingDouble(Hurt::share).thenComparing(h -> h.friend().getUniqueId());
    }

    private final HealBeams beams;

    public HealingWeapon(HealBeams beams) {
        this.beams = beams;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Purpose purpose() {
        return Purpose.HEAL;
    }

    @Override
    public Aiming aiming() {
        return Aiming.FRIENDS;
    }

    @Override
    public List<LivingEntity> choose(DroneShot shot, int max) {
        ConfigurationSection s = shot.section(ID);
        HealTargets targets = HealTargets.read(s);
        Friends.Who who = targets.who(shot.choices());
        boolean healCreative = s.getBoolean("heal-creative", false);
        double minMissing = Math.max(0.01, shot.number(ID, "min-missing-health", 1));
        Location muzzle = shot.muzzle();
        double range = shot.values().range();
        List<LivingEntity> held = shot.held();
        List<Hurt> hurt = new ArrayList<>();
        for (LivingEntity e : shot.nearby(muzzle, range)) {
            double most = shot.actions().maxHealth(e), now = e.getHealth();
            if (!(most - now >= (held.contains(e) ? 0.01 : minMissing)) || now <= 0) {
                continue;
            }
            if (e instanceof Player p && (p.getGameMode() == GameMode.SPECTATOR
                    || p.getGameMode() == GameMode.CREATIVE && !healCreative)) {
                continue;
            }
            Location middle = Aim.point(e);
            if (!Worlds.same(middle, muzzle) || middle.distanceSquared(muzzle) > range * range || !shot.friend(e, who)) {
                continue;
            }
            hurt.add(new Hurt(e, now / most, held.contains(e)));
        }
        Player owner = targets.on(HealTargets.Option.OWNER_FIRST, shot.choices()) ? shot.owner() : null;
        hurt.sort(owner == null ? Hurt.ORDER : Comparator.<Hurt, Boolean>comparing(h -> !h.friend().getUniqueId()
                .equals(owner.getUniqueId())).thenComparing(Hurt.ORDER));
        boolean lineOfSight = s.getBoolean("line-of-sight", true);
        List<LivingEntity> out = new ArrayList<>();
        for (Hurt h : hurt) {
            if (out.size() >= max) {
                break;
            }
            if (!lineOfSight || shot.sees(h.friend())) {
                out.add(h.friend());
            }
        }
        return out;
    }

    @Override
    public String refusal(DroneShot shot, LivingEntity candidate) {
        ConfigurationSection s = shot.section(ID);
        if (!candidate.equals(shot.chosen()) && !shot.friend(candidate, HealTargets.read(s).who(shot.choices()))) {
            return "not-friend";
        }
        return s.getBoolean("line-of-sight", true) && !shot.sees(candidate) ? "line-of-sight" : null;
    }

    @Override
    public int actionTicks(int cooldown) {
        return HealBeams.pulse(cooldown);
    }

    @Override
    public int fire(DroneShot shot) {
        ConfigurationSection s = shot.section(ID);
        Double heal = shot.values().extra().get("heal");
        HealBeams.Pulse pulse = beams.pulse(new Emitter(shot, HealTargets.read(s).who(shot.choices())), shot.targets(),
                new HealBeams.Beam(heal != null ? heal : shot.values().rollDamage(shot.random()), shot.values().cooldownTicks(),
                        Math.clamp(shot.number(ID, "heal-radius", 2), 0, 16), Math.clamp(shot.number(ID, "circle-share", 0.5), 0, 1),
                        s.getBoolean("line-of-sight", true), s.getBoolean("heal-creative", false), shot.particle(),
                        s.getBoolean("hearts", true)));
        if (pulse.due()) {
            shot.targets().forEach(e -> shot.fired());
        }
        return pulse.healed();
    }

    /** The drone as the source of its beam. */
    private record Emitter(DroneShot shot, Friends.Who who) implements HealBeams.Source {
        public UUID unit() { return shot.unitId(); }
        public boolean there() { return shot.current(); }
        public Location front() { return shot.front(); }
        public Collection<LivingEntity> nearby(Location at, double radius) { return shot.nearby(at, radius); }
        public boolean friend(LivingEntity e) { return shot.friend(e, who); }
        public boolean clear(LivingEntity from, LivingEntity to) { return shot.clear(Aim.point(from), Aim.point(to)); }
        public double heal(LivingEntity friend, double amount) { return shot.heal(friend, amount); }
        public void startSound() { shot.shootEffect(); }
        public void chime(LivingEntity friend) { shot.struckEffect(friend); }
        public void hum(int piece) { shot.humEffect(piece); }
        public void stopSound() { shot.stoppedEffect(); }
    }
}
