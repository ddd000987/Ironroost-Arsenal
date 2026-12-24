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
            Map.entry("shield_generator", "minecraft:entity.illusioner.cast_spell"),
            Map.entry("siege", "minecraft:entity.dragon_fireball.explode"),
            Map.entry("slowness", "minecraft:entity.witch.throw")
    );

    /** Bundled default {@code effects.hit-sound} for built-in weapons with an audible beam/impact hit sound. */
    public static final Map<String, String> BUNDLED_HIT = Map.of(
            "healing", "minecraft:entity.illusioner.prepare_mirror",
            "laser", "minecraft:entity.illusioner.cast_spell",
            "slowness", "minecraft:entity.illusioner.prepare_blindness"
    );

    /** Bundled default {@code <behavior>.blast.sound} for built-in explosive weapons. */
    public static final Map<String, String> BUNDLED_BLAST = Map.of(
            "faf_missile", "minecraft:entity.dragon_fireball.explode",
            "mortar", "minecraft:entity.dragon_fireball.explode",
            "rapid", "minecraft:entity.dragon_fireball.explode",
            "siege", "minecraft:entity.dragon_fireball.explode"
    );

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
        return new PackSoundRouter.Cue("ironroost:unit." + id + ".shoot", e.shootVolume(), 1.0f);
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
        return new PackSoundRouter.Cue("ironroost:unit." + id + ".hit", volume, 1.0f);
    }

    /** Normalises a sound key to lowercase with explicit {@code minecraft:} namespace when omitted. */
    public static String normalize(String sound) {
        String s = sound.trim().toLowerCase(Locale.ROOT);
        return s.indexOf(':') >= 0 ? s : "minecraft:" + s;
    }
}
