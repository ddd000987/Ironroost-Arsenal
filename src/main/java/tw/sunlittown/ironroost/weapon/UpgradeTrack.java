package tw.sunlittown.ironroost.weapon;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One thing about a drone that is upgraded on its own. A type whose file has {@code levels:} instead of
 * {@code upgrades:} is upgraded as a whole; it has {@link #LEVEL} only.
 */
public enum UpgradeTrack {
    POWER("power"), FIRE_RATE("fire-rate"), RANGE("range"), SPEED("speed"), DURABILITY("durability"), AMMO("ammo"),
    LEVEL("level");

    private static final Map<String, UpgradeTrack> BY_ID =
            Stream.of(values()).collect(Collectors.toMap(UpgradeTrack::id, Function.identity()));

    private final String id;

    UpgradeTrack(String id) {
        this.id = id;
    }

    /** Its name in files, commands and saved data. */
    public String id() {
        return id;
    }

    /** The track with this id, or null. */
    public static UpgradeTrack of(String id) {
        return id == null ? null : BY_ID.get(id);
    }

    /** The ids that may stand under {@code upgrades:}. */
    public static List<String> ids() {
        return Stream.of(values()).filter(t -> t != LEVEL).map(UpgradeTrack::id).toList();
    }
}
