package tw.sunlittown.ironroost.gun.pack;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.platform.Platform;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Routes positional sound cues between Ironroost-Arsenal's resource pack and vanilla fallbacks.
 * <ul>
 * <li>When {@code packed} is missing or empty, plays {@code vanilla} as a world sound for everyone (including listeners
 * who loaded the pack).</li>
 * <li>In {@link PackSettings.SoundMode#BOTH} mode with non-empty {@code packed}, plays both {@code vanilla} and
 * {@code packed} to the world (the pack silences rare vanilla fallbacks).</li>
 * <li>In {@link PackSettings.SoundMode#PER_PLAYER} mode, plays {@code vanilla} to the world while no online listener
 * uses pack sounds; otherwise selects per listener and delivers within each cue's volume-based hearing range.</li>
 * </ul>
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

    /** Selects the cues this listener should hear in per-player mode; missing or empty {@code packed} falls back to {@code vanilla}. */
    public List<Cue> select(UUID listener, List<Cue> vanilla, List<Cue> packed) {
        List<Cue> fallback = vanilla == null ? List.of() : vanilla;
        if (!hasPacked(packed)) {
            return fallback;
        }
        return listener != null && pack.usesPackSounds(listener) ? packed : fallback;
    }

    /**
     * Selects the cues this listener should hear when {@code vanilla} is not globally silenced by the resource pack.
     * In {@link PackSettings.SoundMode#BOTH} mode, only listeners confirmed via {@link GunPackService#hasConfirmedPack(UUID)}
     * receive {@code packed}; everyone else receives {@code vanilla}.
     */
    public List<Cue> selectUnmuted(UUID listener, List<Cue> vanilla, List<Cue> packed) {
        List<Cue> fallback = vanilla == null ? List.of() : vanilla;
        if (!hasPacked(packed)) {
            return fallback;
        }
        return usesUnmutedPackSound(listener) ? packed : fallback;
    }

    /** Plays one vanilla cue and an optional pack cue at {@code at}. */
    public void play(Location at, Cue vanilla, Cue packed) {
        play(at, vanilla == null ? List.of() : List.of(vanilla), packed == null ? List.of() : List.of(packed));
    }

    /** Plays {@code vanilla} and optional {@code packed} cues at {@code at} according to the active pack sound mode. */
    public void play(Location at, List<Cue> vanilla, List<Cue> packed) {
        if (at == null) {
            return;
        }
        List<Cue> fallback = vanilla == null ? List.of() : vanilla;
        boolean hasPacked = hasPacked(packed);
        if (hasPacked && pack.bothSounds()) {
            // both to everyone: a game without the pack doesn't know the pack sound, and the pack silences the vanilla
            // one, so each player hears exactly one of them (plan 6.6; guns.resource-pack.sounds: both)
            playWorld(at, fallback);
            playWorld(at, packed);
            return;
        }
        if (!hasPacked || !pack.anyPackSounds()) {
            playWorld(at, fallback);
            return;
        }
        deliverPerListener(at, fallback, packed, false);
    }

    /**
     * Plays one vanilla cue and an optional pack cue at {@code at} when the vanilla event cannot be silenced globally.
     * In {@link PackSettings.SoundMode#BOTH} mode, only confirmed listeners ({@link GunPackService#hasConfirmedPack(UUID)})
     * hear {@code packed} and everyone else hears {@code vanilla}.
     */
    public void playUnmuted(Location at, Cue vanilla, Cue packed) {
        playUnmuted(at, vanilla == null ? List.of() : List.of(vanilla), packed == null ? List.of() : List.of(packed));
    }

    /**
     * Plays {@code vanilla} and optional {@code packed} cues at {@code at} without playing both to the same listener.
     * Used for sounds whose vanilla fallbacks are common events that the pack must not mute globally.
     */
    public void playUnmuted(Location at, List<Cue> vanilla, List<Cue> packed) {
        if (at == null) {
            return;
        }
        List<Cue> fallback = vanilla == null ? List.of() : vanilla;
        if (!hasPacked(packed) || !anyUnmutedPackSound()) {
            playWorld(at, fallback);
            return;
        }
        deliverPerListener(at, fallback, packed, true);
    }

    /**
     * Plays a private sound cue to a single listener at their current location, choosing {@code packed} only when the
     * listener qualifies under unmuted routing ({@link GunPackService#hasConfirmedPack(UUID)} in
     * {@link PackSettings.SoundMode#BOTH}, or {@link GunPackService#usesPackSounds(UUID)} in
     * {@link PackSettings.SoundMode#PER_PLAYER}).
     */
    public void playPrivate(Player listener, Cue vanilla, Cue packed) {
        if (listener == null) {
            return;
        }
        Location at = listener.getLocation();
        if (at == null) {
            return;
        }
        Cue chosen = packed != null && usesUnmutedPackSound(listener.getUniqueId()) ? packed : vanilla;
        if (chosen != null) {
            listener.playSound(at, chosen.name(), chosen.volume(), chosen.pitch());
        }
    }

    /**
     * Plays a private pack-only sound cue to a single listener at their current location only when the listener has a
     * confirmed resource pack ({@link GunPackService#hasConfirmedPack(UUID)}). Unconfirmed listeners hear nothing.
     */
    public void playPrivateConfirmed(Player listener, Cue packed) {
        if (listener == null || packed == null || !pack.hasConfirmedPack(listener.getUniqueId())) {
            return;
        }
        Location at = listener.getLocation();
        if (at != null) {
            listener.playSound(at, packed.name(), packed.volume(), packed.pitch());
        }
    }

    private boolean usesUnmutedPackSound(UUID listener) {
        if (listener == null) {
            return false;
        }
        return pack.bothSounds() ? pack.hasConfirmedPack(listener) : pack.usesPackSounds(listener);
    }

    private boolean anyUnmutedPackSound() {
        return pack.bothSounds() ? pack.anyConfirmedPack() : pack.anyPackSounds();
    }

    private void deliverPerListener(Location at, List<Cue> fallback, List<Cue> packed, boolean unmuted) {
        for (Player p : platform.onlinePlayers()) {
            Location where = p.getLocation();
            if (where == null || where.getWorld() != at.getWorld()) {
                continue;
            }
            List<Cue> chosen = unmuted ? selectUnmuted(p.getUniqueId(), fallback, packed)
                    : select(p.getUniqueId(), fallback, packed);
            double d2 = where.distanceSquared(at);
            for (Cue s : chosen) {
                double range = hearingRange(s.volume());
                if (d2 <= range * range) {
                    p.playSound(at, s.name(), s.volume(), s.pitch());
                }
            }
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
