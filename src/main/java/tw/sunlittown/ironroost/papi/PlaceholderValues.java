package tw.sunlittown.ironroost.papi;

import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.drone.ActiveDrone;
import tw.sunlittown.ironroost.drone.Drone;
import tw.sunlittown.ironroost.drone.DroneType;
import tw.sunlittown.ironroost.drone.PlayerDrones;
import tw.sunlittown.turrets.config.Lang;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The values behind the PlaceholderAPI placeholders {@code %ironroost_<name>%} (plan 7.3). Kept apart from the
 * expansion class so it needs no PlaceholderAPI classes and can be tested alone. Every value comes from what this
 * server holds in memory (never the database), so it is cheap enough for scoreboards that ask every tick. A drone
 * value is empty while the player has no drone out, and every value is empty for a player whose data isn't loaded.
 */
public final class PlaceholderValues {

    /** The names, for PlaceholderAPI's list and the docs. */
    public static final List<String> NAMES = List.of("drone", "drone_name", "drone_level", "drone_max_level", "drone_group",
            "drone_health", "drone_health_max", "drone_health_percent", "drone_ammo", "drone_ammo_max", "drone_ammo_percent",
            "drone_mode", "drones_unlocked", "turrets");

    private final IronroostCore core;

    public PlaceholderValues(IronroostCore core) {
        this.core = core;
    }

    /** The value of {@code %ironroost_<name>%} for this player, or null for a name that isn't ours. */
    public String value(UUID player, String name) {
        if (player == null || name == null) {
            return null;
        }
        String key = name.toLowerCase(Locale.ROOT);
        if (!NAMES.contains(key)) {
            return null;
        }
        if (key.equals("turrets")) {
            return String.valueOf(core.turrets().turrets().ownedBy(player).size());
        }
        PlayerDrones s = core.drones().player(player);
        if (s == null || !s.ready()) {
            return "";
        }
        if (key.equals("drones_unlocked")) {
            return String.valueOf(s.drones().stream().filter(Drone::unlocked).count());
        }
        if (key.equals("drone_group")) {
            return s.group();
        }
        ActiveDrone a = s.active();
        if (a == null) {
            return "";
        }
        Drone d = a.drone();
        DroneType type = core.drones().type(d.typeId());
        double max = core.drones().maxHealth(s, d);
        double health = Math.max(0, Math.min(max, d.health(max)));
        long capacity = core.drones().capacity(s, d);
        long ammo = d.ammo().total();
        return switch (key) {
            case "drone" -> d.typeId();
            case "drone_name" -> type == null ? d.typeId() : Lang.plain(core.drones().typeName(type));
            case "drone_level" -> String.valueOf(d.level());
            case "drone_max_level" -> type == null ? String.valueOf(d.level()) : String.valueOf(type.def().maxLevel(s.group()));
            case "drone_health" -> number(health);
            case "drone_health_max" -> number(max);
            case "drone_health_percent" -> String.valueOf(percent(health, max));
            case "drone_ammo" -> String.valueOf(ammo);
            case "drone_ammo_max" -> String.valueOf(capacity);
            case "drone_ammo_percent" -> String.valueOf(percent(ammo, capacity));
            case "drone_mode" -> a.mode().name().toLowerCase(Locale.ROOT);
            default -> null;
        };
    }

    /** Whole numbers without a decimal point; others with one decimal (health can be 12.5). */
    static String number(double v) {
        double r = Math.round(v * 10) / 10.0;
        return r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(r);
    }

    static int percent(double part, double whole) {
        return whole <= 0 ? 0 : (int) Math.round(Math.max(0, Math.min(100, part * 100 / whole)));
    }
}
