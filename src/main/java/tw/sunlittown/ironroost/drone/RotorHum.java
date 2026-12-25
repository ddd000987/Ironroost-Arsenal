package tw.sunlittown.ironroost.drone;

import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.ironroost.sound.MenuSounds;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The hum of the rotors around the pilot of a drone, for players with the resource pack (config.yml {@code sounds.rotors}).
 * Nobody else hears it. The pack has it in short pieces that fade in and out: the next one starts while the last one fades,
 * higher and louder the faster the drone flies, so that it follows what the pilot does at once. Main thread only.
 */
public final class RotorHum {

    /** Ticks from the start of one piece to the next at pitch 1: a piece lasts 0.6 seconds, 0.2 of them fading out. */
    static final int PIECE_TICKS = 8;
    /** The speed (blocks a tick) at which the rotors sound fastest, and how much higher they are then. */
    private static final double FASTEST = 0.6, HIGHER = 0.3;
    /** How loud a drone that hovers is, next to one at full speed. */
    private static final double HOVERING = 0.7;
    /** The share of a tick's speed in the speed that is heard. */
    private static final double BLEND = 0.4;
    static final String SOUND = "ironroost:rotor.pilot";

    private static final class Heard {
        double speed;
        long next;
    }

    private PackSoundRouter router;
    private boolean enabled = true;
    private float volume = 1;
    private final Map<UUID, Heard> pilots = new HashMap<>();

    /** {@code router}: who has the resource pack. */
    public void router(PackSoundRouter router) {
        this.router = router;
    }

    void load(ConfigurationSection sounds, List<String> problems) {
        enabled = sounds == null || sounds.getBoolean("rotors.enabled", true);
        volume = MenuSounds.volume(sounds, "rotors", problems);
    }

    /** One tick of a flight by hand. {@code speed}: how far the drone just flew (blocks). */
    void step(Player p, double speed, long now) {
        Heard h = pilots.computeIfAbsent(p.getUniqueId(), id -> new Heard());
        h.speed += (Math.min(FASTEST, speed) - h.speed) * BLEND;
        if (now < h.next || router == null || !enabled || volume <= 0 || !router.hasPack(p)) {
            return;
        }
        double fast = h.speed / FASTEST, pitch = 1 + HIGHER * fast;
        h.next = now + Math.round(PIECE_TICKS / pitch);
        p.playSound(p, SOUND, SoundCategory.NEUTRAL, (float) (volume * (HOVERING + (1 - HOVERING) * fast)), (float) pitch);
    }

    /** The player is no longer at their drone. */
    void left(Player p) {
        pilots.remove(p.getUniqueId());
        if (router != null && router.hasPack(p)) {
            p.stopSound(SOUND, SoundCategory.NEUTRAL);
        }
    }

    /** Drops whoever left the server while they flew. */
    void forget(UUID player) {
        pilots.remove(player);
    }
}
