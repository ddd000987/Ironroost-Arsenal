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
 * The hum of the rotors around the pilot of a drone (config.yml {@code sounds.rotors}). Nobody else hears it. A pack has it
 * in short pieces that fade in and out: the next one starts while the last one fades, higher and louder the faster the drone
 * flies, so that it follows what the pilot does at once. Or it has one long sound that stays the same, as the hum of a beacon
 * that players without the pack hear. The server can't tell which pack a player has, so it plays both, and each style leaves
 * one of them silent. Main thread only.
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
    /** The long sound, and ticks from one start to the next: a beacon's 5.8 seconds, 1.35 times as high, fade into each other. */
    static final String LONG = "ironroost:rotor.hum", PLAIN = "minecraft:block.beacon.ambient";
    static final int LONG_TICKS = 50;
    private static final float PLAIN_VOLUME = 0.55f, PLAIN_PITCH = 1.35f;

    private static final class Heard {
        double speed;
        long next, nextLong;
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
        if (router == null || !enabled || volume <= 0) {
            return;
        }
        boolean pack = router.hasPack(p);
        if (now >= h.nextLong) {
            h.nextLong = now + LONG_TICKS;
            p.playSound(p, pack ? LONG : PLAIN, SoundCategory.NEUTRAL, pack ? volume : volume * PLAIN_VOLUME, pack ? 1 : PLAIN_PITCH);
        }
        if (now < h.next || !pack) {
            return;
        }
        double fast = h.speed / FASTEST, pitch = 1 + HIGHER * fast;
        h.next = now + Math.round(PIECE_TICKS / pitch);
        p.playSound(p, SOUND, SoundCategory.NEUTRAL, (float) (volume * (HOVERING + (1 - HOVERING) * fast)), (float) pitch);
    }

    /** The player is no longer at their drone. */
    void left(Player p) {
        pilots.remove(p.getUniqueId());
        for (String sound : new String[] {SOUND, LONG, PLAIN}) { // a beacon nearby plays in another category
            p.stopSound(sound, SoundCategory.NEUTRAL);
        }
    }

    /** Drops whoever left the server while they flew. */
    void forget(UUID player) {
        pilots.remove(player);
    }
}
