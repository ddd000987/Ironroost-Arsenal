package tw.sunlittown.ironroost.gun.projectile;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Every gun bullet in flight on the server, moved once a tick on the plugin's one clock (plan 3.1, point 4). At most
 * {@code max} fly at once (config.yml {@code guns.max-projectiles-in-air}, plan V11); more wait their turn, up to as
 * many again, and the rest are not fired. Main thread only.
 *
 * @param <S> what the shots know (see {@link Bullet})
 */
public final class BulletFlights<S> {

    /** What happens to the bullets, for the gun code to act on. */
    public interface Events<S> {
        /** A bullet starts flying (show it). */
        default void launched(Bullet<S> bullet) {
        }

        /** A bullet moved this tick (draw its trail, move what shows it). */
        default void moved(Bullet<S> bullet, Bullet.Step step) {
        }

        /** A bullet hit something; {@code distance} is the blocks it flew in all. */
        void hit(Bullet<S> bullet, BulletHit hit, double distance);

        /**
         * A bullet hit something with only {@code damageScale} of its damage left (it went through other entities
         * first; G07). The same as {@link #hit(Bullet, BulletHit, double)} unless overridden.
         */
        default void hit(Bullet<S> bullet, BulletHit hit, double distance, double damageScale) {
            hit(bullet, hit, distance);
        }

        /** A bullet is gone, hit or not (remove what shows it). */
        default void gone(Bullet<S> bullet) {
        }
    }

    private final List<Bullet<S>> flying = new ArrayList<>();
    private final Deque<Bullet<S>> waiting = new ArrayDeque<>();
    private int max;
    private long nextId = 1;

    public BulletFlights(int max) {
        this.max = Math.max(1, max);
    }

    public void setMax(int max) {
        this.max = Math.max(1, max);
    }

    public int max() {
        return max;
    }

    /** A new id for a bullet. */
    public long nextId() {
        return nextId++;
    }

    public int flying() {
        return flying.size();
    }

    public int waiting() {
        return waiting.size();
    }

    /** True when one more bullet would be taken (it flies or waits); false when as many wait as may fly. */
    public boolean hasRoom() {
        return flying.size() < max || waiting.size() < max;
    }

    /**
     * Adds a bullet: it flies from the next tick if there is room, otherwise it waits. Returns false (and the bullet is
     * not fired) when as many wait as may fly.
     */
    public boolean launch(Bullet<S> bullet, Events<S> events) {
        if (flying.size() < max) {
            flying.add(bullet);
            events.launched(bullet);
            return true;
        }
        if (waiting.size() < max) {
            waiting.add(bullet);
            return true;
        }
        return false;
    }

    /** Moves every bullet one tick, then lets waiting bullets fly where there is room. */
    public void tick(BulletWorld world, Events<S> events) {
        List<Bullet<S>> done = new ArrayList<>();
        // a copy: a hit may get its shooter kicked (or make someone fire), which changes the list while it is walked
        for (Bullet<S> b : List.copyOf(flying)) {
            if (!flying.contains(b)) {
                continue; // removed meanwhile
            }
            Bullet.Step step;
            try {
                step = b.tick(world);
            } catch (RuntimeException e) {
                flying.remove(b);
                done.add(b);
                continue;
            }
            events.moved(b, step);
            for (Bullet.Passed passed : step.passed()) {
                events.hit(b, passed.hit(), passed.distance(), passed.damageScale()); // went through it (G07)
                if (!flying.contains(b)) {
                    break;
                }
            }
            if (step.over() && flying.remove(b)) {
                done.add(b);
                if (step.hit() != null) {
                    events.hit(b, step.hit(), b.travelled(), b.damageScale());
                }
            }
        }
        for (Bullet<S> b : done) {
            events.gone(b);
        }
        while (flying.size() < max && !waiting.isEmpty()) {
            Bullet<S> b = waiting.poll();
            flying.add(b);
            events.launched(b);
        }
    }

    /** Removes every bullet (the plugin stops or reloads its guns); each is reported gone. */
    public void clear(Events<S> events) {
        for (Bullet<S> b : flying) {
            events.gone(b);
        }
        flying.clear();
        waiting.clear();
    }

    /** Removes the bullets in a world that is being unloaded (R5); each is reported gone. */
    public void removeWorld(org.bukkit.World world, Events<S> events) {
        flying.removeIf(b -> {
            if (world.equals(b.world())) {
                events.gone(b);
                return true;
            }
            return false;
        });
        waiting.removeIf(b -> world.equals(b.world()));
    }

    /** Removes the bullets a shooter fired (they left). */
    public void removeShooter(java.util.UUID shooter, Events<S> events) {
        flying.removeIf(b -> {
            if (b.shooter().equals(shooter)) {
                events.gone(b);
                return true;
            }
            return false;
        });
        waiting.removeIf(b -> b.shooter().equals(shooter));
    }
}
