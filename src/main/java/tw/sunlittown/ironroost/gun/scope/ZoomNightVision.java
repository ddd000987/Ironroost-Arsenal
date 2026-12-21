package tw.sunlittown.ironroost.gun.scope;

import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Night vision for scopes without PacketEvents (plan 6.4): a real effect, hidden (no particles, no icon). A player who
 * already sees in the dark gets nothing, and only the effect added here is taken away. It lasts {@link #DURATION}
 * ticks and is topped up while zoomed ({@link #refresh}), so a crash can leave at most that much behind.
 */
public final class ZoomNightVision {

    /** 30 seconds: long enough to stay clear of the flicker night vision shows in its last 10 seconds. */
    public static final int DURATION = 600;
    /** Topped up when this little is left. */
    static final int REFRESH_BELOW = 400;

    /** A player's night vision effect as far as this class needs it. */
    public record Effect(int amplifier, int duration, boolean ambient, boolean particles, boolean icon) {
    }

    /** The player's night vision effect on the server (tests have no effect registry). */
    public interface Effects {
        /** The night vision effect the player has, or null. */
        Effect get(Player p);

        /** Gives the scope's hidden night vision for {@code duration} ticks. */
        void add(Player p, int duration);

        void remove(Player p);
    }

    private final Set<UUID> added = new HashSet<>();
    private final Effects effects;

    public ZoomNightVision() {
        this(new BukkitEffects());
    }

    public ZoomNightVision(Effects effects) {
        this.effects = effects;
    }

    /** Gives or takes away the scope's night vision. */
    public void set(Player p, boolean on) {
        UUID id = p.getUniqueId();
        if (on) {
            if (added.contains(id) || effects.get(p) != null) {
                return; // already ours, or the player's own
            }
            effects.add(p, DURATION);
            added.add(id);
        } else if (added.remove(id)) {
            Effect now = effects.get(p);
            if (now != null && ours(now)) {
                effects.remove(p);
            }
        }
    }

    /** Every second while zoomed: keeps the scope's night vision from running out. */
    public void refresh(Player p) {
        if (!added.contains(p.getUniqueId())) {
            return;
        }
        Effect now = effects.get(p);
        if (now == null || (ours(now) && now.duration() < REFRESH_BELOW)) {
            effects.add(p, DURATION); // ran low, or milk or a command took it away
        }
    }

    /** The player joined: a scope's night vision left from a crash goes (theirs stays). */
    public void restore(Player p) {
        added.remove(p.getUniqueId());
        Effect now = effects.get(p);
        if (now != null && ours(now)) {
            effects.remove(p);
        }
    }

    public boolean has(UUID player) {
        return added.contains(player);
    }

    /** A night vision effect that looks like the scope's: level I, hidden, ambient, no longer than the scope gives. */
    static boolean ours(Effect e) {
        return e.amplifier() == 0 && !e.particles() && !e.icon() && e.ambient() && e.duration() >= 0 && e.duration() <= DURATION;
    }

    /** The real effect. */
    static final class BukkitEffects implements Effects {
        public Effect get(Player p) {
            PotionEffect e = p.getPotionEffect(PotionEffectType.NIGHT_VISION);
            return e == null ? null : new Effect(e.getAmplifier(), e.getDuration(), e.isAmbient(), e.hasParticles(), e.hasIcon());
        }

        public void add(Player p, int duration) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, duration, 0, true, false, false));
        }

        public void remove(Player p) {
            p.removePotionEffect(PotionEffectType.NIGHT_VISION);
        }
    }
}
