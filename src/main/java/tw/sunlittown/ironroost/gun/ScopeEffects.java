package tw.sunlittown.ironroost.gun;

import java.util.List;

/**
 * The scope sounds of a gun's {@code effects:} section (G04): zooming in ({@code effects.scope-in}, also each further
 * zoom level) and out ({@code effects.scope-out}). Only the player who scopes hears them (WeaponMechanics plays its
 * scope sounds to the shooter alone). A section left out gets the spyglass sounds; an empty list plays nothing.
 */
public record ScopeEffects(List<ShotEffects.Sound> in, List<ShotEffects.Sound> out) {

    public static final ScopeEffects NONE = new ScopeEffects(List.of(), List.of());

    public ScopeEffects {
        in = List.copyOf(in);
        out = List.copyOf(out);
    }

    public static final GunPart<ScopeEffects> PART = new GunPart<>() {
        public Class<ScopeEffects> type() {
            return ScopeEffects.class;
        }

        public ScopeEffects read(GunReader in) {
            return new ScopeEffects(
                    sounds(in, "effects.scope-in.sounds", "minecraft:item.spyglass.use", 0.5f, 1.0f),
                    sounds(in, "effects.scope-out.sounds", "minecraft:item.spyglass.stop_using", 0.5f, 1.0f));
        }
    };

    private static List<ShotEffects.Sound> sounds(GunReader in, String path, String sound, float volume, float pitch) {
        return in.has(path) ? ShotEffects.sounds(in, path) : List.of(new ShotEffects.Sound(sound, volume, pitch));
    }
}
