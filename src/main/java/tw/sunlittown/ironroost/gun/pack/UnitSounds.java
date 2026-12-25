package tw.sunlittown.ironroost.gun.pack;

import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.type.TurretType;

import java.util.Locale;
import java.util.Map;

/**
 * Bundled resource-pack sound mappings for the 9 built-in turret and drone weapons: shoot cues, hit cues, and
 * explosion/blast cues. A weapon file that names another sound than the bundled one keeps it, for everyone.
 */
public final class UnitSounds {

    /** Bundled default {@code effects.shoot-sound} for each of the 9 built-in {@code weapons/*.yml} ids. */
    public static final Map<String, String> BUNDLED_SHOOT = Map.ofEntries(
            Map.entry("rapid", "minecraft:entity.dragon_fireball.explode"),
            Map.entry("faf_missile", "minecraft:entity.wither.shoot"),
            Map.entry("healing", "minecraft:entity.illusioner.prepare_mirror"),
            Map.entry("laser", "minecraft:entity.illusioner.cast_spell"),
            Map.entry("machine_gun", "minecraft:entity.zombie.attack_iron_door"),
            Map.entry("mortar", "minecraft:entity.dragon_fireball.explode"),
            Map.entry("shield_generator", "minecraft:block.beacon.power_select"),
            Map.entry("siege", "minecraft:entity.dragon_fireball.explode"),
            Map.entry("freeze", "minecraft:entity.witch.throw"),
            Map.entry("rivet", "minecraft:entity.breeze.shoot"),
            Map.entry("anti_air", "minecraft:entity.zombie.attack_iron_door"),
            Map.entry("anti_air_missile", "minecraft:entity.wither.shoot")
    );

    /** Bundled default {@code effects.hit-sound} for built-in weapons with an audible beam/impact hit sound. */
    public static final Map<String, String> BUNDLED_HIT = Map.of(
            "healing", "minecraft:entity.illusioner.prepare_mirror",
            "laser", "minecraft:entity.illusioner.cast_spell",
            "freeze", "minecraft:entity.ice_ball.break"
    );

    /** Bundled default {@code <behavior>.blast.sound} for built-in explosive weapons. */
    public static final Map<String, String> BUNDLED_BLAST = Map.of(
            "faf_missile", "minecraft:entity.dragon_fireball.explode",
            "mortar", "minecraft:entity.dragon_fireball.explode",
            "rapid", "minecraft:entity.dragon_fireball.explode",
            "anti_air_missile", "minecraft:entity.dragon_fireball.explode",
            "siege", "minecraft:entity.dragon_fireball.explode"
    );

    /** Weapons that sound like another one in the pack. */
    private static final Map<String, String> SOUNDS_LIKE = Map.of("anti_air_missile", "faf_missile");

    /**
     * The anti-air gun fires too fast to hear its shots: each one plays the next piece of one long growl, which starts low
     * and rises ({@link #GROWL_START} pieces, one a tick), then goes on in {@link #GROWL_LOOP} pieces over and over.
     * {@code build-support/gun-assets/sounds.py} puts them into the pack.
     */
    private static final int GROWL_START = 5;
    private static final int GROWL_LOOP = 12;
    /** The clips leave room for each other, so they are played louder than a single shot. */
    private static final float GROWL_VOLUME = 2.2f;

    /** The hum of a healing beam comes in this many pieces, played over and over, one every {@link #HUM_TICKS}. */
    public static final int HUM_PIECES = 4;
    public static final int HUM_TICKS = 20;

    /** As {@link #shootCue(String, TurretType.Effects)}, for a gun that has been firing for this many ticks. */
    public static PackSoundRouter.Cue shootCue(String weaponId, TurretType.Effects e, int firingFor) {
        PackSoundRouter.Cue cue = shootCue(weaponId, e);
        if (cue == null || firingFor < 0 || !cue.name().equals("ironroost:unit.anti_air.shoot")) {
            return cue;
        }
        int piece = firingFor < GROWL_START ? firingFor : GROWL_START + (firingFor - GROWL_START) % GROWL_LOOP;
        return new PackSoundRouter.Cue(cue.name() + "." + (piece + 1), cue.volume() * GROWL_VOLUME, cue.pitch());
    }

    /**
     * A piece (from 0) of what the pack plays all the time while a beam is on, or null for a weapon without it. It takes the
     * place of the hit sound, so it is as loud, and gone when the weapon has another hit sound or none.
     */
    public static PackSoundRouter.Cue humCue(String weaponId, TurretType.Effects e, int piece) {
        PackSoundRouter.Cue cue = hitCue(weaponId, e);
        return cue == null || !cue.name().equals("ironroost:unit.healing.hit") ? null
                : new PackSoundRouter.Cue("ironroost:unit.healing.loop." + (piece % HUM_PIECES + 1), cue.volume(), cue.pitch());
    }

    /** The echo a gun or beam leaves when it stops, or null for one that has none. */
    public static PackSoundRouter.Cue stopCue(String weaponId, TurretType.Effects e) {
        if (humCue(weaponId, e, 0) != null) {
            return new PackSoundRouter.Cue("ironroost:unit.healing.stop", e.shootVolume(), 1.0f);
        }
        PackSoundRouter.Cue cue = shootCue(weaponId, e);
        return cue == null || !cue.name().equals("ironroost:unit.anti_air.shoot") ? null
                : new PackSoundRouter.Cue(cue.name() + ".stop", cue.volume() * GROWL_VOLUME, cue.pitch());
    }

    private UnitSounds() {
    }

    /**
     * Returns {@code ironroost:unit.<weapon>.shoot} when {@code weaponId} is a bundled weapon and
     * {@code e.shootSound()} is still its bundled one, or {@code null} to leave custom sounds untouched.
     */
    public static PackSoundRouter.Cue shootCue(String weaponId, TurretType.Effects e) {
        if (weaponId == null || e == null || e.shootSound() == null || e.shootSound().isBlank()) {
            return null;
        }
        String id = weaponId.trim().toLowerCase(Locale.ROOT);
        String expected = BUNDLED_SHOOT.get(id);
        if (expected == null || !expected.equals(normalize(e.shootSound()))) {
            return null;
        }
        return new PackSoundRouter.Cue("ironroost:unit." + SOUNDS_LIKE.getOrDefault(id, id) + ".shoot", e.shootVolume(), 1.0f);
    }

    /**
     * Returns {@code ironroost:unit.<weapon>.hit} when {@code weaponId} is a bundled weapon with an audible hit sound
     * and {@code e.hitSound()} is still its bundled one, or {@code null} to leave custom sounds untouched.
     */
    public static PackSoundRouter.Cue hitCue(String weaponId, TurretType.Effects e) {
        if (weaponId == null || e == null || e.hitSound() == null || e.hitSound().isBlank()) {
            return null;
        }
        String id = weaponId.trim().toLowerCase(Locale.ROOT);
        String expected = BUNDLED_HIT.get(id);
        if (expected == null || !expected.equals(normalize(e.hitSound()))) {
            return null;
        }
        return new PackSoundRouter.Cue("ironroost:unit." + id + ".hit", e.hitVolume(), 1.0f);
    }

    /**
     * Returns {@code ironroost:unit.<weapon>.hit} when {@code weaponId} is a bundled explosive weapon and
     * {@code style.sound()} is still its bundled one, or {@code null} to leave custom sounds untouched.
     */
    public static PackSoundRouter.Cue blastCue(String weaponId, Visuals.BlastStyle style) {
        if (style == null) {
            return null;
        }
        return blastCue(weaponId, style.sound(), style.volume());
    }

    /** Overload accepting raw blast sound and volume. */
    public static PackSoundRouter.Cue blastCue(String weaponId, String sound, float volume) {
        if (weaponId == null || sound == null || sound.isBlank()) {
            return null;
        }
        String id = weaponId.trim().toLowerCase(Locale.ROOT);
        String expected = BUNDLED_BLAST.get(id);
        if (expected == null || !expected.equals(normalize(sound))) {
            return null;
        }
        return new PackSoundRouter.Cue("ironroost:unit." + SOUNDS_LIKE.getOrDefault(id, id) + ".hit", volume, 1.0f);
    }

    /** Normalises a sound key to lowercase with explicit {@code minecraft:} namespace when omitted. */
    public static String normalize(String sound) {
        String s = sound.trim().toLowerCase(Locale.ROOT);
        return s.indexOf(':') >= 0 ? s : "minecraft:" + s;
    }
}
