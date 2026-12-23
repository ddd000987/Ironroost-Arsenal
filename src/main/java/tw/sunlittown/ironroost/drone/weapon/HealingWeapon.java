package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.drone.Worlds;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.target.Purpose;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The drone side of the {@code healing} behavior (the healing turret's): heals hurt friends within range, the most hurt
 * first. It reads the same {@code healing:} section as the turret.
 */
public final class HealingWeapon implements DroneWeapon {

    public static final String ID = "healing";

    /** A hurt friend and the share of its health it has left. */
    private record Hurt(LivingEntity friend, double share) {
        /** The most hurt first; equally hurt ones always in the same order. */
        static final Comparator<Hurt> ORDER = Comparator.comparingDouble(Hurt::share).thenComparing(h -> h.friend().getUniqueId());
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
        Friends.Who who = who(s);
        boolean healCreative = s.getBoolean("heal-creative", false);
        double minMissing = Math.max(0.01, shot.number(ID, "min-missing-health", 1));
        Location muzzle = shot.muzzle();
        double range = shot.values().range();
        List<Hurt> hurt = new ArrayList<>();
        for (LivingEntity e : shot.nearby(muzzle, range)) {
            double most = shot.actions().maxHealth(e), now = e.getHealth();
            if (!(most - now >= minMissing) || now <= 0) {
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
            hurt.add(new Hurt(e, now / most));
        }
        hurt.sort(Hurt.ORDER);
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
        if (!shot.friend(candidate, who(s))) {
            return "not-friend";
        }
        return s.getBoolean("line-of-sight", true) && !shot.sees(candidate) ? "line-of-sight" : null;
    }

    private static Friends.Who who(ConfigurationSection healing) {
        return Friends.Who.read(healing.getConfigurationSection("heal"), Friends.Who.DEFAULT);
    }

    @Override
    public int fire(DroneShot shot) {
        int healed = 0;
        for (LivingEntity friend : shot.targets()) {
            Double heal = shot.values().extra().get("heal");
            if (!(shot.heal(friend, heal != null ? heal : shot.values().rollDamage(shot.random())) > 0)) {
                continue;
            }
            shot.fired();
            if (healed++ == 0) {
                shot.shootEffect();
            }
            shot.beam(friend, true);
        }
        return healed;
    }
}
