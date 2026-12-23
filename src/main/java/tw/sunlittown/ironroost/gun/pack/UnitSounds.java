package tw.sunlittown.ironroost.gun.pack;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.ironroost.weapon.WeaponDef;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.type.TurretType;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Bundled resource-pack sound mappings for the 13 built-in turret and drone weapons: shoot cues, hit cues, and
 * explosion/blast cues, all paired with rare vanilla fallbacks from {@link PackBuilder#RARE_FALLBACKS} so that
 * {@link PackSettings.SoundMode#BOTH} routes them without requiring any player command while preserving custom admin
 * sound overrides untouched.
 */
public final class UnitSounds {

    /** Bundled default {@code effects.shoot-sound} for each of the 13 built-in {@code weapons/*.yml} ids. */
    public static final Map<String, String> BUNDLED_SHOOT = Map.ofEntries(
            Map.entry("rapid", "minecraft:entity.dragon_fireball.explode"),
            Map.entry("faf_missile", "minecraft:entity.wither.shoot"),
            Map.entry("flamethrower", "minecraft:entity.wither.shoot"),
            Map.entry("healing", "minecraft:entity.illusioner.prepare_mirror"),
            Map.entry("laser", "minecraft:entity.illusioner.cast_spell"),
            Map.entry("lightning", "minecraft:entity.illusioner.prepare_blindness"),
            Map.entry("machine_gun", "minecraft:entity.zombie.attack_iron_door"),
            Map.entry("mortar", "minecraft:entity.dragon_fireball.explode"),
            Map.entry("rocket", "minecraft:entity.wither.shoot"),
            Map.entry("shield_generator", "minecraft:entity.illusioner.cast_spell"),
            Map.entry("siege", "minecraft:entity.dragon_fireball.explode"),
            Map.entry("slowness", "minecraft:entity.witch.throw"),
            Map.entry("teleport", "minecraft:entity.illusioner.mirror_move")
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
            "lightning", "minecraft:entity.dragon_fireball.explode",
            "mortar", "minecraft:entity.dragon_fireball.explode",
            "rapid", "minecraft:entity.dragon_fireball.explode",
            "rocket", "minecraft:entity.dragon_fireball.explode",
            "siege", "minecraft:entity.dragon_fireball.explode"
    );

    private UnitSounds() {
    }

    /**
     * Returns {@code ironroost:unit.<weapon>.shoot} when {@code weaponId} is a bundled weapon and
     * {@code e.shootSound()} still matches its bundled rare fallback, or {@code null} to leave custom sounds untouched.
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
     * and {@code e.hitSound()} still matches its bundled rare fallback, or {@code null} to leave custom sounds untouched.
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
     * {@code style.sound()} still matches its bundled rare fallback, or {@code null} to leave custom sounds untouched.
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

    /**
     * Collects every bundled vanilla fallback sound actively used by the loaded weapons, turrets and drones in
     * {@code catalog}, so {@link GunPackService} silences them in {@code assets/minecraft/sounds.json} under
     * {@link PackSettings.SoundMode#BOTH}. Custom sound overrides are never collected.
     */
    public static Set<String> fallbackSounds(UnitCatalog catalog) {
        Set<String> out = new TreeSet<>();
        if (catalog == null) {
            return out;
        }
        for (WeaponDef w : catalog.weapons().values()) {
            collectFromSection(w.id(), w.behavior(), w.section(), out);
        }
        for (UnitKind kind : UnitKind.values()) {
            for (UnitTypeDef u : catalog.types(kind)) {
                if (u.weapon() != null) {
                    collectFromSection(u.weapon().id(), u.weapon().behavior(), u.settings(), out);
                }
            }
        }
        return out;
    }

    private static void collectFromSection(String weaponId, String behavior, ConfigurationSection section, Set<String> out) {
        if (weaponId == null || section == null) {
            return;
        }
        ConfigurationSection fxSec = section.getConfigurationSection("effects");
        if (fxSec != null) {
            TurretType.Effects fx = TurretType.Effects.read(fxSec);
            if (shootCue(weaponId, fx) != null) {
                out.add(normalize(fx.shootSound()));
            }
            if (hitCue(weaponId, fx) != null) {
                out.add(normalize(fx.hitSound()));
            }
        }
        if (behavior != null && !behavior.isBlank()) {
            ConfigurationSection beh = section.getConfigurationSection(behavior);
            ConfigurationSection blast = beh == null ? null : beh.getConfigurationSection("blast");
            if (blast != null) {
                String blastSound = blast.getString("sound", "");
                if (blastCue(weaponId, blastSound, 1.0f) != null) {
                    out.add(normalize(blastSound));
                }
            }
        }
    }

    /** Normalises a sound key to lowercase with explicit {@code minecraft:} namespace when omitted. */
    public static String normalize(String sound) {
        String s = sound.trim().toLowerCase(Locale.ROOT);
        return s.indexOf(':') >= 0 ? s : "minecraft:" + s;
    }
}
