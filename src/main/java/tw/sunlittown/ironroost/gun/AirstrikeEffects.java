package tw.sunlittown.ironroost.gun;

import java.util.List;

/**
 * The sound of an airstrike being called in when its marker goes off ({@code effects.airstrike.sounds}, and its
 * {@code pack-sounds}; G07). By default a goat horn, which every game has and which nothing else of Ironroost-Arsenal plays.
 */
public record AirstrikeEffects(List<ShotEffects.Sound> sounds) {

    public static final AirstrikeEffects DEFAULTS = new AirstrikeEffects(
            List.of(new ShotEffects.Sound("minecraft:item.goat_horn.sound.0", 4f, 1f)));

    public AirstrikeEffects {
        sounds = List.copyOf(sounds);
    }

    public static final GunPart<AirstrikeEffects> PART = new GunPart<>() {
        public Class<AirstrikeEffects> type() {
            return AirstrikeEffects.class;
        }

        public AirstrikeEffects read(GunReader in) {
            return in.has("effects.airstrike.sounds") ? new AirstrikeEffects(ShotEffects.sounds(in, "effects.airstrike.sounds"))
                    : DEFAULTS;
        }
    };
}
