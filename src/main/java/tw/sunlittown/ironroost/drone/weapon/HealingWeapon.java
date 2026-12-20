package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.target.Purpose;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The drone side of the {@code healing} behavior (the healing turret's): heals hurt friends in range instead of
 * attacking, the most hurt first (by share of health left). Who counts as a friend comes from {@code healing.heal}
 * (the owner, their friends list, their pets, town mates and allies by default); a full-health friend is skipped, and
 * so is anyone the drone can't see when {@code healing.line-of-sight} is on. Each heal is {@code heal} when the level
 * sets one, else a roll of the damage numbers (min to max). Only a friend really healed is paid for.
 *
 * <p>Its behaviour is rewritten from the healing drone of MathiasMC's BattleDrones (GPL-3.0); no file was copied whole.
 */
public final class HealingWeapon implements DroneWeapon {

    public static final String ID = "healing";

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

    private static Friends.Who who(DroneShot shot) {
        return Friends.Who.read(shot.section(ID).getConfigurationSection("heal"), Friends.Who.DEFAULT);
    }

    @Override
    public List<LivingEntity> choose(DroneShot shot, int max) {
        ConfigurationSection s = shot.section(ID);
        double minMissing = Math.max(0.01, s.getDouble("min-missing-health", 1));
        boolean creative = s.getBoolean("heal-creative", false);
        boolean sight = s.getBoolean("line-of-sight", true);
        Friends.Who who = who(shot);
        Location muzzle = shot.muzzle();
        double range = shot.values().range();
        List<LivingEntity> hurt = new ArrayList<>();
        for (LivingEntity e : shot.nearby(muzzle, range)) {
            Location aim = Aim.point(e);
            if (aim.getWorld() != null && muzzle.getWorld() != null && !aim.getWorld().equals(muzzle.getWorld())) {
                continue;
            }
            if (aim.distanceSquared(muzzle) > range * range) {
                continue;
            }
            if (e instanceof Player p && (p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE && !creative)) {
                continue;
            }
            if (shot.actions().maxHealth(e) - e.getHealth() < minMissing || !shot.friend(e, who)) {
                continue;
            }
            hurt.add(e);
        }
        hurt.sort(Comparator.comparingDouble((LivingEntity e) -> e.getHealth() / Math.max(1, shot.actions().maxHealth(e)))
                .thenComparing(e -> e.getUniqueId()));
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : hurt) {
            if (out.size() >= max) {
                break;
            }
            if (!sight || shot.sees(e)) {
                out.add(e);
            }
        }
        return out;
    }

    @Override
    public String refusal(DroneShot shot, LivingEntity candidate) {
        if (!shot.friend(candidate, who(shot))) {
            return "not-friend";
        }
        if (shot.section(ID).getBoolean("line-of-sight", true) && !shot.sees(candidate)) {
            return "line-of-sight";
        }
        return null;
    }

    @Override
    public int fire(DroneShot shot) {
        if (shot.targets().isEmpty()) {
            return 0;
        }
        shot.shootEffect();
        Double fixed = shot.values().extra().get("heal");
        int healed = 0;
        for (LivingEntity target : shot.targets()) {
            double amount = fixed != null ? fixed : shot.values().rollDamage(shot.random());
            shot.beam(target, true);
            if (shot.heal(target, amount) > 0) {
                shot.fired(); // only a friend really healed is paid for (a full one costs nothing)
                healed++;
            }
        }
        return healed;
    }
}
