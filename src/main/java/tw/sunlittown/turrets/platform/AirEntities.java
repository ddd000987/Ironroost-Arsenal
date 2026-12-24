package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.DragonFireball;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.LargeFireball;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.WitherSkull;
import tw.sunlittown.ironroost.target.AirThreat;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/** The game's own things that fly and explode: TNT in the air, the fireballs of ghasts and dragons, wither skulls. */
final class AirEntities {

    private static final double TNT_GRAVITY = 0.04;
    private static final double TNT_DRAG = 0.98;

    private final BiPredicate<Entity, Double> clearBelow;
    private final Set<Entity> known = new LinkedHashSet<>();

    AirEntities(BiPredicate<Entity, Double> clearBelow) {
        this.clearBelow = clearBelow;
    }

    /** An entity came into the world. */
    void added(Entity e) {
        if (e instanceof TNTPrimed || e instanceof LargeFireball || e instanceof DragonFireball || e instanceof WitherSkull) {
            known.removeIf(k -> !k.isValid());
            known.add(e);
        }
    }

    void each(Consumer<AirThreat> to) {
        if (known.isEmpty()) {
            return;
        }
        known.removeIf(k -> k.isDead() || !k.isValid());
        for (Entity e : known) {
            // TNT lit on the ground is left alone
            if (!(e instanceof TNTPrimed) || !e.isOnGround() && clearBelow.test(e, 1.0)) {
                to.accept(new Threat(e));
            }
        }
    }

    private record Threat(Entity key) implements AirThreat {

        public Kind kind() {
            return key instanceof TNTPrimed ? Kind.TNT : Kind.FIREBALL;
        }

        public UUID owner() {
            Object by = key instanceof TNTPrimed tnt ? tnt.getSource() : ((Fireball) key).getShooter();
            return by instanceof Player p ? p.getUniqueId() : null;
        }

        public Location at() {
            return key.getLocation().add(0, key.getHeight() / 2, 0);
        }

        public boolean comesNear(Location place, double radius) {
            boolean tnt = key instanceof TNTPrimed;
            return AirThreat.passes(at(), key.getVelocity(), tnt ? TNT_GRAVITY : 0, tnt ? TNT_DRAG : 1, place, radius);
        }

        public void shotDown() {
            key.remove();
        }
    }
}
