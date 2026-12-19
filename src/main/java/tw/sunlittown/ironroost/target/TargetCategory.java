package tw.sunlittown.ironroost.target;

import java.util.Locale;

/** The four target groups a turret can be told to shoot or ignore. */
public enum TargetCategory {
    PLAYERS, MONSTERS, ANIMALS, OTHERS;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static TargetCategory parse(String text) {
        if (text == null) {
            return null;
        }
        try {
            return valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
