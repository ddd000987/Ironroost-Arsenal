package tw.sunlittown.ironroost.gun;

import java.util.ArrayList;
import java.util.List;

/** Plays the guns' sounds: the resource pack's to players who have it, the vanilla ones to everyone else. */
public final class GunSounds {

    /** Bundled firearm ids eligible for subtle pack mechanism cues (equip and action fallbacks). */
    public static final java.util.Set<String> BUNDLED_FIREARM_IDS = java.util.Set.of(
            "rifle",
            "pistol",
            "smg",
            "shotgun",
            "sniper",
            "lmg",
            "rocket-launcher",
            "guided-launcher",
            "revolver",
            "marksman-rifle",
            "rivet-gun"
    );

    /** Subtle equip cue only the player hears, if they have the pack. */
    public static final tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue EQUIP_CUE =
            new tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue("ironroost:mechanism.equip", 0.35f, 1.0f);
    /** Packed action-open cue, played when a bundled gun configures vanilla action-open without explicit pack-sounds. */
    public static final tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue ACTION_OPEN_CUE =
            new tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue("ironroost:mechanism.open", 0.5f, 1.0f);
    /** Packed action-close cue, played when a bundled gun configures vanilla action-close without explicit pack-sounds. */
    public static final tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue ACTION_CLOSE_CUE =
            new tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue("ironroost:mechanism.close", 0.5f, 1.0f);

    private final GunsCore core;

    GunSounds(GunsCore core) {
        this.core = core;
    }

    /**
     * Plays a gun's {@code effect} sounds at {@code at}: players who loaded Ironroost-Arsenal's resource pack hear the
     * effect's {@code pack-sounds}, everyone else its vanilla {@code sounds}. While nobody has the pack (or the effect
     * has no pack sounds) the vanilla sounds play the usual way, as one sound in the world.
     */
    public void sound(GunType type, String effect, org.bukkit.Location at, List<ShotEffects.Sound> vanilla) {
        PackSounds ps = type == null ? null : type.part(PackSounds.class);
        List<ShotEffects.Sound> packed = ps == null ? null : ps.of(effect);
        if (packed == null && type != null) {
            tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue mechanism = defaultActionPackSound(type, effect, vanilla);
            if (mechanism != null) {
                core.soundRouter().play(at, toCues(vanilla), List.of(mechanism));
                return;
            }
        }
        core.soundRouter().play(at, toCues(vanilla), toCues(packed));
    }

    /** Plays one of a guided launcher's own sounds ({@link GuidedSpec#EFFECTS}) to this player alone. */
    void toOne(org.bukkit.entity.Player listener, GunType type, String effect, GuidedSpec spec) {
        List<ShotEffects.Sound> packed = type.part(PackSounds.class).of(effect);
        for (var s : core.soundRouter().select(listener.getUniqueId(), toCues(spec.sounds().get(effect)), toCues(packed))) {
            listener.playSound(listener.getLocation(), s.name(), s.volume(), s.pitch());
        }
    }

    /** True for bundled firearm types (not melee, injection, or consumed throwables). */
    static boolean isBundledFirearm(GunType type) {
        return type != null
                && BUNDLED_FIREARM_IDS.contains(type.id())
                && !GunsCore.consumed(type)
                && !MeleeSpec.of(type).enabled()
                && !InjectionSpec.of(type).enabled();
    }

    /**
     * Default packed action cue for bundled firearms that configure vanilla {@code effects.action-open.sounds} or
     * {@code effects.action-close.sounds} without an explicit {@code pack-sounds} key (including explicit empty lists).
     */
    static tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue defaultActionPackSound(
            GunType type, String effect, List<ShotEffects.Sound> vanilla) {
        if (vanilla == null || vanilla.isEmpty() || !isBundledFirearm(type)) {
            return null;
        }
        tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue cue;
        if ("action-open".equals(effect)) {
            cue = ACTION_OPEN_CUE;
        } else if ("action-close".equals(effect)) {
            cue = ACTION_CLOSE_CUE;
        } else {
            return null;
        }
        org.bukkit.configuration.ConfigurationSection cfg = type.settings();
        String base = "effects." + effect;
        if (cfg == null || !cfg.contains(base + ".sounds", true) || cfg.contains(base + ".pack-sounds", true)) {
            return null;
        }
        return cue;
    }

    private static List<tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue> toCues(List<ShotEffects.Sound> sounds) {
        if (sounds == null || sounds.isEmpty()) {
            return List.of();
        }
        List<tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue> out = new ArrayList<>(sounds.size());
        for (ShotEffects.Sound s : sounds) {
            out.add(new tw.sunlittown.ironroost.gun.pack.PackSoundRouter.Cue(s.name(), s.volume(), s.pitch()));
        }
        return out;
    }
}
