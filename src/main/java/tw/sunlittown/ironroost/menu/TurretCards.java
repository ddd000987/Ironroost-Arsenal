package tw.sunlittown.ironroost.menu;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.UnitRepository.TurretSummary;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.menu.ButtonSpec;
import tw.sunlittown.turrets.menu.MenuSession;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.TurretType;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A turret in a list: its icon with its state and where it is, seen from the player who looks (how far, which way).
 * Also knows the turrets on the other servers sharing the database, which are read in the background.
 */
final class TurretCards {

    /** The other servers' turrets are read again when a list is drawn and the last reading is older than this. */
    static final long REFRESH_MILLIS = 15_000;
    private static final String[] DIRECTIONS = {"n", "ne", "e", "se", "s", "sw", "w", "nw"};

    private final TurretsCore core;
    private List<TurretSummary> elsewhere = List.of();
    private long readAt = Long.MIN_VALUE;
    private boolean reading;
    /** Who waits for the reading, and on which page. */
    private final Map<UUID, String> waiting = new HashMap<>();

    /** Reads the turrets of the other servers, off the main thread. */
    @FunctionalInterface
    interface Reader {
        List<TurretSummary> read() throws SQLException;
    }

    /** How to read them now; it gives null while no database is shared. */
    java.util.function.Supplier<Reader> reader = this::fromDatabase;

    TurretCards(TurretsCore core) {
        this.core = core;
    }

    private Reader fromDatabase() {
        StorageService storage = core.storage();
        if (storage == null || storage.closed() || !storage.shared()) {
            return null;
        }
        String here = storage.serverId();
        return () -> storage.units().listTurrets().stream().filter(t -> !t.serverId().equals(here)).toList();
    }

    /** The viewer's own world first, nearest first; then the other worlds by name. */
    static List<Turret> sorted(Collection<Turret> turrets, Player viewer) {
        Location at = viewer.getLocation();
        String world = world(at);
        List<Turret> out = new ArrayList<>(turrets);
        out.sort(Comparator.comparing((Turret t) -> !t.pos().world().equals(world))
                .thenComparing(t -> t.pos().world().equals(world) ? "" : t.pos().world())
                .thenComparingDouble(t -> distance(at, t.pos()))
                .thenComparing(Turret::placedAt));
        return out;
    }

    private static String world(Location at) {
        return at.getWorld() == null ? "" : at.getWorld().getName();
    }

    private static double distance(Location at, BlockPos pos) {
        double dx = pos.x() + 0.5 - at.getX();
        double dy = pos.y() - at.getY();
        double dz = pos.z() + 0.5 - at.getZ();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Which way it is on the map: {@code n}, {@code ne}…, or {@code here} when it is right above, below or beside. */
    static String direction(Location at, BlockPos pos) {
        double dx = pos.x() + 0.5 - at.getX();
        double dz = pos.z() + 0.5 - at.getZ();
        if (dx * dx + dz * dz < 4) {
            return "here";
        }
        double turn = Math.toDegrees(Math.atan2(dx, -dz)); // 0 = north (-z), 90 = east (+x)
        return DIRECTIONS[Math.floorMod(Math.round(turn / 45), 8)];
    }

    /** The placeholders of a turret here. */
    Object[] describe(Player viewer, Turret t) {
        TurretType type = core.types().get(t.typeId());
        Lang l = core.lang();
        Location at = viewer.getLocation();
        Object ammo = type == null || !core.ammo().needsAmmo(type) ? l.get("info.ammo-none")
                : core.ammo().isInfinite(t) ? l.get("ammo.infinite")
                : l.get("info.ammo", "ammo", t.ammo(), "max", core.ammo().capacity(t, type));
        Object health = type == null || !core.health().enabled(type) ? l.get("info.health-none")
                : l.get("info.health", "health", TurretHealth.fmt(Math.ceil(core.health().current(t, type) * 10) / 10),
                        "max", TurretHealth.fmt(core.health().max(t, type)));
        return new Object[] {"type", typeName(type, t.typeId()), "owner", t.ownerName(), "id", t.shortId(),
                "level", t.level(), "max_level", type == null ? t.level() : type.maxLevel(), "health", health, "ammo", ammo,
                "state", l.get(t.settings().enabled() ? "state.on" : "state.off"),
                "world", t.pos().world(), "x", t.pos().x(), "y", t.pos().y(), "z", t.pos().z(),
                "distance", Math.round(distance(at, t.pos())),
                "direction", LocalText.key("direction." + direction(at, t.pos())), "server", ""};
    }

    /** Whether the turret is in the viewer's world, so a distance and a direction mean something. */
    static boolean near(Player viewer, Turret t) {
        return t.pos().world().equals(world(viewer.getLocation()));
    }

    private Object typeName(TurretType type, String id) {
        return type == null ? core.lang().get("unknown-type", "type", id) : Lang.typeLabel(type);
    }

    private static String block(TurretType type) {
        return type == null ? "BARRIER" : type.block();
    }

    /** A turret here ({@code far}: in another world, without distance and direction). */
    ItemStack icon(MenuSession s, ButtonSpec spec, Turret t) {
        return turretIcon(s, spec, near(s.viewer(), t) ? null : "far", core.types().get(t.typeId()), describe(s.viewer(), t));
    }

    /** A turret on another server: only what the database's list says about it. */
    ItemStack icon(MenuSession s, ButtonSpec spec, TurretSummary t) {
        TurretType type = core.types().get(t.typeId());
        return turretIcon(s, spec, "elsewhere", type, describe(t));
    }

    private ItemStack turretIcon(MenuSession s, ButtonSpec spec, String state, TurretType type, Object[] description) {
        ItemStack icon = s.icon(spec, state, block(type), List.of(), description);
        return type != null && "<item>".equalsIgnoreCase(spec.material(state))
                ? s.menus().icons().gear(icon, "turret/" + type.id(), type.itemModel()) : icon;
    }

    Object[] describe(TurretSummary t) {
        TurretType type = core.types().get(t.typeId());
        return new Object[] {"type", typeName(type, t.typeId()), "owner", t.ownerName() == null ? "?" : t.ownerName(),
                "id", t.unitId().toString().substring(0, 8), "level", t.level(), "max_level", type == null ? t.level() : type.maxLevel(),
                "server", t.serverId(), "world", t.world(), "x", t.x(), "y", t.y(), "z", t.z()};
    }

    /**
     * The turrets on the other servers as last read (none without a shared database). When that is old, they are read
     * again off the main thread, and the page is drawn again if the viewer is still on it.
     */
    List<TurretSummary> elsewhere(MenuSession s, String page) {
        Reader source = reader.get();
        if (source == null) {
            return List.of();
        }
        var platform = core.platform();
        if (readAt == Long.MIN_VALUE || platform.nowMillis() - readAt >= REFRESH_MILLIS) {
            waiting.put(s.viewer().getUniqueId(), page);
            if (!reading) {
                reading = true;
                platform.async(() -> {
                    List<TurretSummary> found = null;
                    try {
                        found = source.read();
                    } catch (SQLException | RuntimeException e) {
                        platform.logger().warning("Could not read the other servers' turrets for a menu: " + e.getMessage());
                    }
                    List<TurretSummary> read = found;
                    platform.sync(() -> read(read));
                });
            }
        }
        return elsewhere;
    }

    private void read(List<TurretSummary> found) {
        reading = false;
        readAt = core.platform().nowMillis(); // after a failure too: asked again later, not on every click
        if (found != null) {
            elsewhere = found;
        }
        Map<UUID, String> pages = Map.copyOf(waiting);
        waiting.clear();
        pages.forEach((id, page) -> {
            Player p = core.platform().player(id);
            MenuView open = p == null ? null : core.platform().shownMenu(p);
            if (open != null && open.page().equals(page)) {
                core.menus().redraw(p, open);
            }
        });
    }
}
