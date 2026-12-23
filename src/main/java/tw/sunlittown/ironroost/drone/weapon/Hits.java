package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.combat.Impact;
import tw.sunlittown.turrets.combat.SiegeAttack;
import tw.sunlittown.turrets.combat.TurretExplosion;
import tw.sunlittown.turrets.platform.Visuals;

import java.util.Locale;

/**
 * What drone weapons share once a hit lands: setting the target alight, the extra effects some weapons give the
 * players they hit (the mortar's shell shock), and blasts. Every one of them follows a hit the server really dealt:
 * a hit another plugin cancelled lights nothing and gives no effect (plan R07).
 */
final class Hits {

    private Hits() {
    }

    /** With {@code <behavior>.ignite-chance}, sets a target that was really hit alight for {@code burn-ticks}. */
    static void ignite(DroneShot shot, String behavior, LivingEntity e, DamageResult hit) {
        if (!hit.effective()) {
            return;
        }
        double chance = shot.number(behavior, "ignite-chance", 0);
        int ticks = (int) shot.number(behavior, "burn-ticks", 60);
        if (chance > 0 && ticks > 0 && (chance >= 1 || shot.random().nextDouble() < chance)) {
            shot.actions().setFire(e, ticks);
        }
    }

    /**
     * {@code <behavior>.on-hit}: with {@code chance}, the potion effects in {@code effects} go to a target that was
     * really hit (only players when {@code players-only}).
     */
    static void onHit(DroneShot shot, String behavior, LivingEntity e, DamageResult hit) {
        if (!hit.effective()) {
            return;
        }
        ConfigurationSection s = shot.section(behavior).getConfigurationSection("on-hit");
        if (s == null || s.getMapList("effects").isEmpty()) {
            return;
        }
        if (s.getBoolean("players-only", true) && !(e instanceof Player)) {
            return;
        }
        double chance = s.getDouble("chance", 0);
        if (chance <= 0 || chance < 1 && shot.random().nextDouble() >= chance) {
            return;
        }
        for (var m : s.getMapList("effects")) {
            Object type = m.get("effect");
            if (type == null) {
                continue;
            }
            int ticks = (int) Math.round(number(m.get("seconds"), 5) * 20);
            int amplifier = (int) number(m.get("amplifier"), 0);
            shot.actions().potion(e, type.toString().toUpperCase(Locale.ROOT), ticks, Math.max(0, amplifier), true, true);
        }
    }

    private static double number(Object o, double fallback) {
        return o instanceof Number n ? n.doubleValue() : fallback;
    }

    /** Who a blast may hurt, from {@code <behavior>.splash-hits}. */
    static SiegeAttack.Splash splash(DroneShot shot, String behavior) {
        String v = shot.section(behavior).getString("splash-hits", "VALID_TARGETS");
        try {
            return SiegeAttack.Splash.valueOf(v.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return SiegeAttack.Splash.VALID_TARGETS;
        }
    }

    /** The look and sound of a blast, from {@code <behavior>.blast}. */
    static Visuals.BlastStyle blastStyle(DroneShot shot, String behavior) {
        ConfigurationSection b = shot.section(behavior).getConfigurationSection("blast");
        if (b == null) {
            b = new MemoryConfiguration();
        }
        return new Visuals.BlastStyle(b.getString("particle", "EXPLOSION"), Math.max(0, b.getInt("particle-count", 3)),
                b.getString("sound", "minecraft:entity.generic.explode"), (float) b.getDouble("volume", 1.0),
                (float) b.getDouble("pitch", 1.0));
    }

    /**
     * A blast at {@code at} (plan 5.3): its look and sound, then, when {@code hurts}, everyone within
     * {@code splash-radius} that the rules still allow there is hit once, each with its own damage roll, in the owner's
     * name. The server's own explosion is never used for damage; only {@code break-blocks} or {@code set-fire} make
     * one, and its damage to entities is cancelled by the listeners. Returns how many were really hit.
     */
    static int blast(DroneShot shot, String behavior, Location at, LivingEntity aimedAt, Impact impact, boolean hurts) {
        double radius = Math.max(0.5, shot.number(behavior, "splash-radius", 3));
        String weaponId = shot.weaponId() != null ? shot.weaponId() : behavior;
        shot.visuals().blast(weaponId, at, radius, blastStyle(shot, behavior));
        int hits = 0;
        if (hurts) {
            SiegeAttack.Splash mode = splash(shot, behavior);
            for (LivingEntity e : shot.nearby(at, radius)) {
                if (!near(e, at, radius) || !impact.first(e.getUniqueId()) || !shot.mayHit(e, at, mode, aimedAt)) {
                    continue;
                }
                DamageResult r = shot.strike(e, shot.values().rollDamage(shot.random()), at);
                if (r.effective()) {
                    hits++;
                    onHit(shot, behavior, e, r);
                }
            }
        }
        ConfigurationSection s = shot.section(behavior);
        boolean breakBlocks = s.getBoolean("break-blocks", false);
        boolean fire = s.getBoolean("set-fire", false);
        if ((breakBlocks || fire) && shot.current()) {
            float power = (float) Math.max(0.1, Math.min(8, s.getDouble("block-power", 1)));
            TurretExplosion.run(false, () -> shot.visuals().breakBlocks(at, power, breakBlocks, fire));
        }
        return hits;
    }

    /** True if the entity's feet or the middle of its body is within the radius of the point (same world). */
    static boolean near(LivingEntity e, Location at, double radius) {
        Location feet = e.getLocation();
        if (feet.getWorld() != null && at.getWorld() != null && !feet.getWorld().equals(at.getWorld())) {
            return false;
        }
        double r2 = radius * radius;
        return feet.distanceSquared(at) <= r2 || tw.sunlittown.ironroost.target.Aim.point(e).distanceSquared(at) <= r2;
    }
}
