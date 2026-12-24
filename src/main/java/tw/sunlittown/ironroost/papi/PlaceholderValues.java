package tw.sunlittown.ironroost.papi;

import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.drone.ActiveDrone;
import tw.sunlittown.ironroost.drone.Drone;
import tw.sunlittown.ironroost.drone.DroneType;
import tw.sunlittown.ironroost.drone.PlayerDrones;
import tw.sunlittown.ironroost.gun.GunStack;
import tw.sunlittown.ironroost.gun.GunType;
import tw.sunlittown.ironroost.gun.GunsCore;
import tw.sunlittown.turrets.config.Lang;

import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.store.StorageService;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The values behind the PlaceholderAPI placeholders {@code %ironroostarsenal_<name>%} (plan 7.3). Kept apart from the
 * expansion class so it needs no PlaceholderAPI classes and can be tested alone. Every value comes from what this
 * server holds in memory (never the database on the asking thread), so it is cheap enough for scoreboards that ask
 * every tick. {@code turrets_total} (the player's turrets on every server sharing the database) is counted in the
 * background at most every {@link #TOTAL_REFRESH_MILLIS} and answered from that count. A drone value is empty while the
 * player has no drone out, and every value is empty for a player whose data isn't loaded. The plan's names (plan 7.3:
 * active, group, health …, parked, stationary, turrets, turrets_total) and the longer drone_ names both work. The gun_
 * values (G06) are about the gun in the player's main hand, empty while they hold none.
 */
public final class PlaceholderValues {

    /** The names, for PlaceholderAPI's list and the docs. */
    public static final List<String> NAMES = List.of("active", "group", "health", "health_max", "health_percent", "ammo",
            "ammo_max", "ammo_percent", "parked", "stationary", "turrets", "turrets_total",
            "drone", "drone_name", "drone_level", "drone_max_level", "drone_group",
            "drone_health", "drone_health_max", "drone_health_percent", "drone_ammo", "drone_ammo_max", "drone_ammo_percent",
            "drone_mode", "drones_unlocked",
            "gun", "gun_name", "gun_ammo_left", "gun_magazine", "gun_ammo_type", "gun_ammo_available", "gun_reloading",
            "gun_mode", "gun_durability", "gun_durability_max", "gun_durability_percent");

    /** The plan's short names and the long names they stand for. */
    private static final Map<String, String> SHORT = Map.of("active", "drone", "group", "drone_group", "health", "drone_health",
            "health_max", "drone_health_max", "health_percent", "drone_health_percent", "ammo", "drone_ammo",
            "ammo_max", "drone_ammo_max", "ammo_percent", "drone_ammo_percent");

    /** How old the background count behind {@code turrets_total} may get before it is counted again. */
    public static final long TOTAL_REFRESH_MILLIS = 30_000;

    private record Total(long at, int count) {
    }

    /**
     * How long a formatted name ({@code gun_name}, {@code gun_mode}, {@code gun_ammo_type}, {@code drone_name}) is kept
     * before it is made again (R5): turning the language file's text into plain text is the expensive part, and a
     * scoreboard asks for it every few ticks for every player.
     */
    static final long TEXT_MILLIS = 5_000;

    /** How long {@code gun_ammo_available} (which looks through the inventory or asks the economy) is kept (R5). */
    static final long AVAILABLE_MILLIS = 500;

    private record Cached(long at, String value) {
    }

    private final IronroostCore core;
    private final Map<UUID, Total> totals = new ConcurrentHashMap<>();
    private final Set<UUID> counting = ConcurrentHashMap.newKeySet();
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();
    /** Values another thread asked for that the main thread hasn't made yet. */
    private final Set<String> asked = ConcurrentHashMap.newKeySet();

    public PlaceholderValues(IronroostCore core) {
        this.core = core;
    }

    /** The value of {@code %ironroostarsenal_<name>%} for this player, or null for a name that isn't ours. */
    public String value(UUID player, String name) {
        if (player == null || name == null) {
            return null;
        }
        String key = name.toLowerCase(Locale.ROOT);
        if (!NAMES.contains(key)) {
            return null;
        }
        key = SHORT.getOrDefault(key, key);
        if (key.equals("turrets")) {
            return String.valueOf(core.turrets().turrets().ownedBy(player).size());
        }
        if (key.equals("turrets_total")) {
            return String.valueOf(total(player));
        }
        if (key.startsWith("gun")) {
            return gun(player, key);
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
            return key.equals("parked") || key.equals("stationary") ? "false" : "";
        }
        Drone d = a.drone();
        DroneType type = core.drones().type(d.typeId());
        double max = core.drones().maxHealth(s, d);
        double health = Math.max(0, Math.min(max, d.health(max)));
        long capacity = core.drones().capacity(s, d);
        long ammo = d.ammo().total();
        return switch (key) {
            case "drone" -> d.typeId();
            case "drone_name" -> type == null ? d.typeId()
                    : cached("drone_name|" + d.typeId(), TEXT_MILLIS, () -> Lang.plain(core.drones().typeName(type)));
            case "drone_level" -> String.valueOf(d.level());
            case "drone_max_level" -> type == null ? String.valueOf(d.level()) : String.valueOf(type.def().maxLevel(s.group()));
            case "drone_upgrades" -> String.valueOf(core.drones().upgrades(s, d)[0]);
            case "drone_max_upgrades" -> String.valueOf(core.drones().upgrades(s, d)[1]);
            case "drone_health" -> number(health);
            case "drone_health_max" -> number(max);
            case "drone_health_percent" -> String.valueOf(percent(health, max));
            case "drone_ammo" -> String.valueOf(ammo);
            case "drone_ammo_max" -> String.valueOf(capacity);
            case "drone_ammo_percent" -> String.valueOf(percent(ammo, capacity));
            case "drone_mode" -> a.mode().name().toLowerCase(Locale.ROOT);
            case "parked" -> String.valueOf(a.mode() == ActiveDrone.Mode.PARK);
            case "stationary" -> String.valueOf(type != null && type.stationary());
            default -> null;
        };
    }

    /**
     * A value about the gun in the player's main hand (G06; WeaponMechanics' weapon placeholders), empty while they hold
     * none. Read from what the plugin holds in memory, never by looking through the inventory, except
     * {@code gun_ammo_available} (the ammo items the gun can load, which the player carries) and {@code gun_ammo_left} of
     * a gun used up when thrown (the items in the stack in hand).
     */
    private String gun(UUID player, String key) {
        GunsCore guns = core.guns();
        var held = guns.lastHeld(player).orElse(null);
        if (held == null || !guns.settings().enabled()) {
            return "";
        }
        GunType type = held.type();
        GunStack stack = held.stack();
        boolean thrown = GunsCore.consumed(type);
        int maxDur = guns.maxDurability(type);
        org.bukkit.entity.Player online = core.platform().player(player);
        return switch (key) {
            case "gun" -> type.id();
            case "gun_name" -> cached("gun_name|" + type.id(), TEXT_MILLIS, () -> Lang.plain(guns.name(type)));
            case "gun_ammo_left" -> thrown
                    ? fromMainThread("gun_ammo_left|" + player + "|" + type.id() + "|" + held.slot(), 0,
                            () -> String.valueOf(online == null ? 0 : guns.port().amountAt(online, held.slot())))
                    : String.valueOf(stack.magazine());
            case "gun_magazine" -> String.valueOf(thrown ? 1 : type.reload().magazine());
            case "gun_ammo_type" -> stack.ammoId().isEmpty() ? "" : cached("gun_ammo_type|" + stack.ammoId(), TEXT_MILLIS, () -> {
                var kind = core.turrets().ammo().catalog().get(stack.ammoId());
                return kind == null ? "" : Lang.plain(guns.shop().ammoName(kind));
            });
            case "gun_ammo_available" -> fromMainThread("gun_ammo_available|" + player + "|" + type.id() + "|" + stack.ammoId() + "|"
                    + (stack.magazine() > 0), AVAILABLE_MILLIS, () -> available(guns, type, stack, online));
            case "gun_reloading" -> String.valueOf(held.holder().reloading());
            case "gun_mode" -> cached("gun_mode|" + stack.mode().key(), TEXT_MILLIS,
                    () -> Lang.plain(core.turrets().lang().get("gun.mode." + stack.mode().key())));
            case "gun_durability" -> maxDur > 0 ? String.valueOf(Math.min(maxDur, stack.durability())) : "";
            case "gun_durability_max" -> maxDur > 0 ? String.valueOf(maxDur) : "";
            case "gun_durability_percent" -> maxDur > 0 ? String.valueOf(percent(Math.min(maxDur, stack.durability()), maxDur)) : "";
            default -> null;
        };
    }

    /**
     * The rounds the player could still load into the gun in hand: the items of the loaded kind (or, with an empty
     * magazine, of every kind the gun takes) times their rounds; a gun loading with money, the rounds their money pays
     * for; a gun that needs no ammo, empty.
     */
    private String available(GunsCore guns, GunType type, GunStack stack, org.bukkit.entity.Player p) {
        if (p == null) {
            return "";
        }
        var reload = type.reload();
        var pouch = guns.reloading().pouch();
        if (reload.needsAmmo()) {
            if (pouch.infiniteBox(p)) {
                return Lang.plain(core.turrets().lang().get("ammo.infinite"));
            }
            var catalog = core.turrets().ammo().catalog();
            long rounds = 0;
            for (String id : reload.ammo()) {
                if (!stack.ammoId().isEmpty() && stack.magazine() > 0 && !id.equals(stack.ammoId())) {
                    continue; // kinds can't be mixed: only the loaded one counts while it holds rounds
                }
                var kind = catalog.get(id);
                if (kind != null) {
                    var lot = tw.sunlittown.ironroost.gun.AmmoLot.of(reload, kind);
                    rounds += pouch.count(p, kind) / lot.items() * lot.rounds();
                }
            }
            return String.valueOf(rounds);
        }
        if (reload.money()) {
            return !pouch.economy() || reload.moneyPerRound() <= 0 ? "0"
                    : String.valueOf((long) Math.floor(pouch.balance(p) / reload.moneyPerRound() + 1e-9));
        }
        return "";
    }

    /**
     * The player's turrets on every server: the last background count (this server's own number until there is one),
     * counted again in the background when it is older than {@link #TOTAL_REFRESH_MILLIS}.
     */
    private int total(UUID player) {
        int local = core.turrets().turrets().ownedBy(player).size();
        StorageService storage = core.turrets().storage();
        if (storage == null || storage.closed()) {
            return local;
        }
        var platform = core.platform();
        Total known = totals.get(player);
        if ((known == null || platform.nowMillis() - known.at() >= TOTAL_REFRESH_MILLIS) && counting.add(player)) {
            platform.async(() -> {
                try {
                    long at = platform.nowMillis();
                    if (totals.size() > 1024) {
                        totals.values().removeIf(t -> at - t.at() >= TOTAL_REFRESH_MILLIS); // players long gone (R5)
                    }
                    totals.put(player, new Total(at, storage.units().countOwned(player, UnitKind.TURRET)));
                } catch (java.sql.SQLException | RuntimeException e) {
                    // keep the last count; asked again next time
                } finally {
                    counting.remove(player);
                }
            });
            known = totals.get(player);
        }
        return known == null ? local : known.count();
    }

    /** A value made at most once per {@code millis} for the same key (R5). */
    private String cached(String key, long millis, java.util.function.Supplier<String> make) {
        long now = core.platform().nowMillis();
        Cached c = cache.get(key);
        if (c != null && now - c.at() < millis && now >= c.at()) {
            return c.value();
        }
        String value = make.get();
        if (cache.size() > 1024) {
            cache.clear(); // players who left and guns that are gone never pile up
        }
        cache.put(key, new Cached(now, value));
        return value;
    }

    /**
     * A value that looks into the player's inventory or asks the economy, which only the main thread may do. Asked
     * there, it is made at most once per {@code millis}. Another thread gets the last one made (empty before the first)
     * and, when that is old, has the main thread make a new one.
     */
    private String fromMainThread(String key, long millis, java.util.function.Supplier<String> make) {
        if (core.platform().isMainThread()) {
            return cached(key, millis, make);
        }
        Cached c = cache.get(key);
        if ((c == null || core.platform().nowMillis() - c.at() >= AVAILABLE_MILLIS) && asked.add(key)) {
            core.platform().sync(() -> {
                try {
                    cached(key, millis, make);
                } finally {
                    asked.remove(key);
                }
            });
            c = cache.get(key);
        }
        return c == null ? "" : c.value();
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
