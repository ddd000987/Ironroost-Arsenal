package tw.sunlittown.ironroost.gun;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The {@code pack-sounds:} of a gun's {@code effects:} section: what players who loaded Ironroost-Arsenal's resource
 * pack hear instead of the vanilla {@code sounds:} of the same effect, written the same way
 * ({@code "<sound> [volume] [pitch]"}, usually {@code ironroost:gun.<gun>.<effect>}). An effect without
 * {@code pack-sounds} plays its vanilla sounds to everyone.
 */
public record PackSounds(Map<String, List<ShotEffects.Sound>> byEffect) {

    /** The effects that can have pack sounds. */
    public static final List<String> EFFECTS = java.util.stream.Stream.concat(java.util.stream.Stream.of("shoot", "empty",
            "reload-start", "reload-finish", "action-open", "action-close", "ammo-switch", "explode", "airstrike"),
            GuidedSpec.EFFECTS.stream()).toList();

    public static final PackSounds NONE = new PackSounds(Map.of());

    public PackSounds {
        byEffect = Map.copyOf(byEffect);
    }

    /** The pack sounds of {@code effect}, or null when it has none (then its vanilla sounds play to everyone). */
    public List<ShotEffects.Sound> of(String effect) {
        return byEffect.get(effect);
    }

    public static final GunPart<PackSounds> PART = new GunPart<>() {
        public Class<PackSounds> type() {
            return PackSounds.class;
        }

        public PackSounds read(GunReader in) {
            Map<String, List<ShotEffects.Sound>> out = new TreeMap<>();
            for (String effect : EFFECTS) {
                String path = "effects." + effect + ".pack-sounds";
                if (in.has(path)) {
                    List<ShotEffects.Sound> sounds = ShotEffects.sounds(in, path);
                    if (!sounds.isEmpty()) {
                        out.put(effect, List.copyOf(sounds));
                    }
                }
            }
            return out.isEmpty() ? NONE : new PackSounds(out);
        }
    };
}
