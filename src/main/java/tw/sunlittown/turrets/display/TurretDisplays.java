package tw.sunlittown.turrets.display;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Holograms;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Keeps the floating text above each turret up to date (owner, type, level, ammo), and decides who sees
 * it. Runs every few ticks; only turrets in loaded chunks have text. The text is changed only when it
 * differs from what is shown.
 */
public final class TurretDisplays implements Runnable {

    private final Platform platform;
    private final TurretRegistry turrets;
    private final TypeRegistry types;
    private final TurretService service;
    private final AmmoService ammo;
    private final tw.sunlittown.turrets.health.TurretHealth health;
    private final Supplier<Lang> lang;
    private DisplayConfig config;
    /** How much higher the text of the large turrets floats, so it clears the gun (also one aimed up). */
    static final double LARGE_RAISE = 1.2;

    /** How much higher than a small turret's the text of this large one floats: a gun that is higher up raises it too. */
    public static double raise(TurretType type) {
        return LARGE_RAISE + Math.max(0, Math.min(1, type.muzzleHeight() - tw.sunlittown.turrets.platform.Visuals.HeadStyle.LARGE_HEIGHT));
    }

    private java.util.function.Predicate<TurretType> large = type -> false;
    /** What each turret's text says now (kept under the turret's id), to skip unchanged updates. */
    private final Map<UUID, Component> shown = new HashMap<>();
    /** Whether each text was made visible to everyone (otherwise only to {@link #viewers}). */
    private final Map<UUID, Boolean> forAll = new HashMap<>();
    /** Who each text is shown to, when it isn't shown to everyone. */
    private final Map<UUID, Set<UUID>> viewers = new HashMap<>();
    /** What each text was built from, so an unchanged turret's text isn't built again every run. */
    private final Map<UUID, Inputs> builtFrom = new HashMap<>();

    /** Everything a turret's text depends on. Equal inputs give the same text. */
    private record Inputs(Lang lang, TurretType type, String owner, int level, boolean needsAmmo,
                          boolean infinite, long ammo, long capacity, long roundsPerShot, boolean healthOn,
                          double health, double maxHealth, boolean enabled, int noPower) {
    }

    public TurretDisplays(Platform platform, TurretRegistry turrets, TypeRegistry types, TurretService service,
                          AmmoService ammo, tw.sunlittown.turrets.health.TurretHealth health, Supplier<Lang> lang) {
        this.platform = platform;
        this.turrets = turrets;
        this.types = types;
        this.service = service;
        this.ammo = ammo;
        this.health = health;
        this.lang = lang;
        service.forgetListeners.add(t -> {
            remove(t.id());
            // also when no text is shown: leftovers around the turret go with it
            platform.holograms().forget(t.id(), t.pos());
        });
    }

    public DisplayConfig config() { return config; }

    /** Which types are shown with the large models; their text floats higher, see {@link #raise}. */
    public void large(java.util.function.Predicate<TurretType> large) {
        this.large = large;
    }

    public void load(YamlConfiguration configFile, List<String> problems) {
        config = DisplayConfig.read(configFile, problems);
        // the style or the rules may have changed: start over
        clear();
    }

    /** Takes every text away (when stopping or reloading). */
    public void clear() {
        platform.holograms().removeAll();
        shown.clear();
        forAll.clear();
        viewers.clear();
        builtFrom.clear();
    }

    /** Takes away the text of one turret. */
    private void remove(UUID text) {
        if (shown.remove(text) != null) {
            platform.holograms().remove(text);
        }
        forAll.remove(text);
        viewers.remove(text);
        builtFrom.remove(text);
    }

    private boolean perPlayer() {
        return config.showWhen() != DisplayConfig.ShowWhen.ALWAYS || config.who() != DisplayConfig.Who.EVERYONE;
    }

    @Override
    public void run() {
        if (config == null || !config.enabled()) {
            if (!shown.isEmpty()) {
                clear();
            }
            return;
        }
        Set<UUID> seen = new HashSet<>();
        Map<UUID, BlockPos> looking = new HashMap<>();
        List<? extends Player> online = new ArrayList<>(platform.onlinePlayers());
        Lang l = lang.get();
        if (config.showWhen() == DisplayConfig.ShowWhen.LOOKING) {
            for (Player p : online) {
                Turret upper = tw.sunlittown.turrets.LookedAt.upperHalf(platform, turrets, p, config.distance());
                BlockPos at = upper != null ? upper.pos() : platform.holograms().lookingAt(p, config.distance());
                if (at != null) {
                    looking.put(p.getUniqueId(), at);
                }
            }
        }
        for (Turret t : new ArrayList<>(turrets.all())) {
            TurretType type = types.get(t.typeId());
            if (type == null || !platform.worlds().isLoaded(t.pos()) || (config.hideWhenOff() && !t.settings().enabled())) {
                remove(t.id());
                continue;
            }
            seen.add(t.id());
            try {
                show(t, type, online, looking, l);
            } catch (RuntimeException e) {
                platform.logger().warning("Floating text of turret " + t.shortId() + " failed: " + e);
            }
        }
        for (UUID id : new ArrayList<>(shown.keySet())) {
            if (!seen.contains(id)) {
                remove(id);
            }
        }
    }

    private void show(Turret t, TurretType type, List<? extends Player> online, Map<UUID, BlockPos> looking,
                      Lang l) {
        UUID id = t.id();
        if (!perPlayer()) {
            // one text that everyone sees, also players who join later
            put(id, t, type, l, true);
            return;
        }
        // shown only to the players who may see it now
        put(id, t, type, l, false);
        Set<UUID> now = viewers.computeIfAbsent(id, k -> new HashSet<>());
        for (Player p : online) {
            boolean see = canSee(p, t, looking.get(p.getUniqueId()));
            boolean had = now.contains(p.getUniqueId());
            if (see != had) {
                platform.holograms().show(id, p, see);
                if (see) {
                    now.add(p.getUniqueId());
                } else {
                    now.remove(p.getUniqueId());
                }
            }
        }
        now.removeIf(pid -> platform.player(pid) == null);
    }

    /** Shows or changes one text; a text that changes between "everyone" and "some players" is made anew. */
    private void put(UUID id, Turret t, TurretType type, Lang l, boolean visibleToAll) {
        Boolean was = forAll.get(id);
        if (was != null && was != visibleToAll) {
            remove(id);
        }
        Inputs inputs = inputs(t, type, l);
        if (shown.containsKey(id) && inputs.equals(builtFrom.get(id))) {
            return; // nothing it shows has changed
        }
        Component text = text(t, type, l);
        builtFrom.put(id, inputs);
        if (!text.equals(shown.get(id))) {
            boolean created = platform.holograms().update(id, t.pos(), text,
                    large.test(type) ? config.style().raised(raise(type)) : config.style(), visibleToAll);
            shown.put(id, text);
            forAll.put(id, visibleToAll);
            if (created) {
                viewers.remove(id);
            }
        }
    }

    private Inputs inputs(Turret t, TurretType type, Lang l) {
        boolean needs = ammo.needsAmmo(type);
        boolean infinite = needs && ammo.isInfinite(t);
        boolean counted = needs && !infinite;
        boolean healthOn = health.enabled(type);
        return new Inputs(l, type, t.ownerName(), t.level(), needs, infinite,
                counted ? t.ammo() : 0, counted ? ammo.capacity(t, type) : 0,
                counted ? ammo.rules(type).roundsPerShot() : 0, healthOn,
                healthOn ? health.current(t, type) : 0, healthOn ? health.max(t, type) : 0,
                t.settings().enabled(), service.secondsWithoutPower.applyAsInt(t));
    }

    boolean canSee(Player p, Turret t, BlockPos lookingAt) {
        boolean admin = config.adminsAlwaysSee() && service.isAdmin(p);
        boolean allowed = switch (config.who()) {
            case EVERYONE -> true;
            case OWNER -> admin || t.owner().equals(p.getUniqueId());
            case MANAGERS -> admin || t.owner().equals(p.getUniqueId()) || service.mayManage(p, t);
        };
        if (!allowed) {
            return false;
        }
        return switch (config.showWhen()) {
            case ALWAYS -> true;
            case NEAR -> near(p, t.pos());
            case LOOKING -> t.pos().equals(lookingAt);
        };
    }

    private boolean near(Player p, BlockPos pos) {
        Location l = p.getLocation();
        if (l.getWorld() == null || !l.getWorld().getName().equals(pos.world())) {
            return false;
        }
        double dx = l.getX() - (pos.x() + 0.5), dy = l.getY() - (pos.y() + 0.5), dz = l.getZ() - (pos.z() + 0.5);
        return dx * dx + dy * dy + dz * dz <= config.distance() * config.distance();
    }

    /** The text for one turret. */
    public Component text(Turret t, TurretType type) {
        return text(t, type, lang.get());
    }

    /** The text for one turret in a given language. */
    public Component text(Turret t, TurretType type, Lang l) {
        boolean needs = ammo.needsAmmo(type);
        Component ammoText;
        if (!needs) {
            ammoText = l.get("display.ammo-none");
        } else if (ammo.isInfinite(t)) {
            ammoText = l.get("display.ammo-infinite");
        } else if (ammo.usable(t, type) < ammo.rules(type).roundsPerShot()) {
            ammoText = l.get("display.ammo-empty", "ammo", t.ammo(), "max_ammo", ammo.capacity(t, type));
        } else {
            ammoText = l.get("display.ammo", "ammo", t.ammo(), "max_ammo", ammo.capacity(t, type));
        }
        Component healthText;
        if (!health.enabled(type)) {
            healthText = l.get("display.health-none");
        } else {
            double now = health.current(t, type);
            double max = health.max(t, type);
            String key = now >= max ? "display.health-full" : now <= max * 0.3 ? "display.health-low" : "display.health";
            healthText = l.get(key, "health", tw.sunlittown.turrets.health.TurretHealth.fmt(Math.ceil(now * 10) / 10),
                    "max_health", tw.sunlittown.turrets.health.TurretHealth.fmt(max));
        }
        Object[] ph = {"type", l.typeName(type), "owner", t.ownerName(), "level", t.level(),
                "max_level", type.maxLevel(), "ammo", ammoText, "health", healthText,
                "state", l.get(t.settings().enabled() ? "state.on" : "state.off"), "id", t.shortId()};
        Component out = Component.empty();
        boolean first = true;
        for (String line : l.rawList(needs ? "display.lines" : "display.lines-no-ammo")) {
            Component c = l.line(line, ph);
            if (Lang.plain(c).isBlank()) {
                continue; // e.g. the health line when health is switched off
            }
            if (!first) {
                out = out.append(Component.newline());
            }
            out = out.append(c);
            first = false;
        }
        int noPower = service.secondsWithoutPower.applyAsInt(t);
        if (noPower > 0) {
            out = out.append(Component.newline()).append(l.get("display.no-power", "seconds", noPower));
        }
        return out;
    }

    /** For tests: who a turret's text is shown to (when it isn't shown to everyone). */
    public Set<UUID> viewers(UUID turret) {
        return new HashSet<>(viewers.getOrDefault(turret, Set.of()));
    }

    public boolean isShown(UUID turret) {
        return shown.containsKey(turret);
    }
}
