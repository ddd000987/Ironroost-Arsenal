package tw.sunlittown.ironroost.gun.pack;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.platform.Platform;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Plays each player the sounds they can hear: the pack's to those who have it ({@link GunPackService#usesPackSounds}),
 * the vanilla ones to everyone else. A sound without a pack version, or while nobody online has the pack, plays once in
 * the world, as any vanilla sound.
 */
public final class PackSoundRouter {

    /** One positional sound cue ({@code name}, {@code volume}, {@code pitch}). */
    public record Cue(String name, float volume, float pitch) {
    }

    private final Platform platform;
    private final GunPackService pack;

    public PackSoundRouter(Platform platform, GunPackService pack) {
        this.platform = Objects.requireNonNull(platform, "platform");
        this.pack = Objects.requireNonNull(pack, "pack");
    }

    /** True when {@code packed} contains at least one cue. */
    public static boolean hasPacked(List<Cue> packed) {
        return packed != null && !packed.isEmpty();
    }

    /** True for a player who has the pack, and so sees what only its models show. */
    public boolean hasPack(Player player) {
        return pack.usesPackSounds(player.getUniqueId());
    }

    /** The cues this listener should hear; missing or empty {@code packed} falls back to {@code vanilla}. */
    public List<Cue> select(UUID listener, List<Cue> vanilla, List<Cue> packed) {
        List<Cue> fallback = vanilla == null ? List.of() : vanilla;
        return hasPacked(packed) && pack.usesPackSounds(listener) ? packed : fallback;
    }

    /** Plays one vanilla cue and an optional pack cue at {@code at}. */
    public void play(Location at, Cue vanilla, Cue packed) {
        play(at, vanilla == null ? List.of() : List.of(vanilla), packed == null ? List.of() : List.of(packed));
    }

    /** Plays {@code vanilla} at {@code at}, or {@code packed} for the players who have the pack. */
    public void play(Location at, List<Cue> vanilla, List<Cue> packed) {
        if (at == null) {
            return;
        }
        List<Cue> fallback = vanilla == null ? List.of() : vanilla;
        if (!hasPacked(packed) || !pack.anyPackSounds()) {
            playWorld(at, fallback);
            return;
        }
        for (Player p : platform.onlinePlayers()) {
            Location where = p.getLocation();
            if (where == null || where.getWorld() != at.getWorld()) {
                continue;
            }
            double d2 = where.distanceSquared(at);
            for (Cue s : select(p.getUniqueId(), fallback, packed)) {
                double range = hearingRange(s.volume());
                if (d2 <= range * range) {
                    p.playSound(at, s.name(), s.volume(), s.pitch());
                }
            }
        }
    }

    /**
     * Plays a sound only {@code listener} hears, where they are: {@code packed} when they have the pack, else
     * {@code vanilla}. Either may be null for none.
     */
    public void playPrivate(Player listener, Cue vanilla, Cue packed) {
        Location at = listener == null ? null : listener.getLocation();
        if (at == null) {
            return;
        }
        Cue chosen = packed != null && pack.usesPackSounds(listener.getUniqueId()) ? packed : vanilla;
        if (chosen != null) {
            listener.playSound(at, chosen.name(), chosen.volume(), chosen.pitch());
        }
    }

    private void playWorld(Location at, List<Cue> cues) {
        for (Cue s : cues) {
            platform.visuals().sound(at, s.name(), s.volume(), s.pitch());
        }
    }

    /** How far the client hears a sound of this volume (16 blocks at volume <= 1, scaling linearly above 1). */
    static double hearingRange(float volume) {
        return 16.0 * Math.max(1.0, volume);
    }
}
