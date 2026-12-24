package tw.sunlittown.ironroost.target;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Flying;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * Tells what is in the air right now by what it does, not by what kind of creature it is: nothing under it, not
 * swimming, not climbing. A flier (gliding, flying, without gravity) counts at once and close to the ground; anything
 * else only once it is high up for a while, so that a jump or a small drop doesn't count. A rider is where its mount is.
 * Main thread only.
 */
public final class Airborne {

    /** Free blocks under a flier, and under anything else. */
    static final double LOW = 1;
    static final double HIGH = 3;
    /** Ticks something has to be that high up, and ticks after which one that stays off the ground is a flier. */
    static final int STEADY_TICKS = 10;
    static final int HOVER_TICKS = 20;
    /** Ticks between two looks at those off the ground, and ticks after which one nobody asks about is forgotten. */
    static final int LOOK_TICKS = 5;
    static final int FORGET_TICKS = 100;

    private static final class Seen {
        final LivingEntity who;
        final long since;
        long asked;

        Seen(LivingEntity who, long since) {
            this.who = who;
            this.since = since;
        }
    }

    /** True if the entity stands above this many blocks of nothing solid. */
    private final BiPredicate<Entity, Double> clearBelow;
    private final Map<UUID, Seen> up = new HashMap<>();

    public Airborne(BiPredicate<Entity, Double> clearBelow) {
        this.clearBelow = clearBelow;
    }

    public boolean is(LivingEntity e, long now) {
        Entity body = body(e);
        if (!offGround(body)) {
            up.remove(e.getUniqueId());
            return false;
        }
        Seen s = up.computeIfAbsent(e.getUniqueId(), id -> new Seen(e, now));
        s.asked = now;
        long ticks = now - s.since;
        return flies(body) || ticks >= HOVER_TICKS || ticks >= STEADY_TICKS && clearBelow.test(body, HIGH);
    }

    /** Every tick: keeps an eye on those off the ground, so that two jumps don't look like one long flight. */
    public void tick(long now) {
        if (now % LOOK_TICKS == 0 && !up.isEmpty()) {
            up.values().removeIf(s -> now - s.asked > FORGET_TICKS || s.who.isDead() || !s.who.isValid()
                    || !offGround(body(s.who)));
        }
    }

    private static Entity body(Entity e) {
        Entity body = e;
        for (int i = 0; i < 16 && body.getVehicle() != null; i++) {
            body = body.getVehicle();
        }
        return body;
    }

    private boolean offGround(Entity body) {
        // a player's own game says whether it stands on something, so for players only the world is asked
        return (body instanceof Player || !body.isOnGround()) && !body.isInWater() && !body.isInLava()
                && !(body instanceof LivingEntity l && l.isClimbing()) && clearBelow.test(body, LOW);
    }

    private static boolean flies(Entity body) {
        return body instanceof Flying || body instanceof LivingEntity l && l.isGliding()
                || body instanceof Player p && p.isFlying() || !body.hasGravity();
    }
}
