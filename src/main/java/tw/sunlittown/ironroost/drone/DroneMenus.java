package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.ButtonSpec;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuSession;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.money.RepairService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The drone menus (plan 7.2 point 1), built by the same menu system as the turret menus and laid out in menus.yml:
 * {@value #LIST} (a player's drones), {@value #DRONE} (one drone: status, ammo, targets, peacekeeping, upgrade,
 * repair), {@value #SHOP} (the types for sale) and {@value #FRIENDS} (the player's friends list). BattleDrones' one GUI
 * file per drone is not carried over: every type gets the same pages. Every click goes through {@link DronesCore},
 * which checks everything again, so a button can never do what the command wouldn't, and the page is drawn again
 * after it.
 */
public final class DroneMenus {

    public static final String LIST = "drones";
    public static final String DRONE = "drone";
    public static final String SHOP = "drone-shop";
    public static final String FRIENDS = "drone-friends";
    /** The first page of /ir with no subcommand: turrets, drones and the shop. */
    public static final String HOME = "home";

    private final DronesCore core;
    private boolean registered;

    DroneMenus(DronesCore core) {
        this.core = core;
    }

    private Menus menus() {
        return core.turrets().menus();
    }

    private Lang lang() {
        return core.lang();
    }

    /** Puts the drone buttons into the menu system (once). */
    void register() {
        if (registered) {
            return;
        }
        registered = true;
        Menus m = menus();
        m.contextName = id -> {
            DroneType t = core.type(id);
            return t == null ? (id == null ? "" : id) : core.typeName(t);
        };
        m.register(HOME, "drones", (s, spec) -> link(s, spec, LIST));
        m.register(HOME, "shop", (s, spec) -> link(s, spec, SHOP));
        m.register(HOME, "turrets", this::turretList);
        m.register(HOME, "close", this::close);

        m.registerList(LIST, "entries", this::droneEntries);
        m.register(LIST, "shop", (s, spec) -> link(s, spec, SHOP));
        m.register(LIST, "friends", (s, spec) -> link(s, spec, FRIENDS));
        m.register(LIST, "close", this::close);
        m.register(LIST, "prev", (s, spec) -> page(s, spec, -1));
        m.register(LIST, "next", (s, spec) -> page(s, spec, 1));

        m.register(DRONE, "info", this::info);
        m.register(DRONE, "activate", this::activate);
        m.register(DRONE, "park", this::park);
        m.register(DRONE, "load", (s, spec) -> action(s, spec, p -> core.load(p, s.context()), true));
        m.register(DRONE, "unload", (s, spec) -> action(s, spec, p -> core.unload(p, s.context()), true));
        for (TargetCategory c : TargetCategory.values()) {
            m.register(DRONE, "target-" + c.key(), (s, spec) -> target(s, spec, c));
        }
        m.register(DRONE, "peacekeeping", this::peacekeeping);
        m.register(DRONE, "upgrade", this::upgrade);
        m.register(DRONE, "repair", this::repair);
        m.register(DRONE, "back", (s, spec) -> link(s, spec, LIST));

        m.registerList(SHOP, "entries", this::shopEntries);
        m.register(SHOP, "back", (s, spec) -> link(s, spec, LIST));
        m.register(SHOP, "prev", (s, spec) -> page(s, spec, -1));
        m.register(SHOP, "next", (s, spec) -> page(s, spec, 1));

        m.registerList(FRIENDS, "entries", this::friendEntries);
        m.register(FRIENDS, "info", (s, spec) -> Button.display(s.icon(spec, null)));
        m.register(FRIENDS, "back", (s, spec) -> link(s, spec, LIST));
        m.register(FRIENDS, "prev", (s, spec) -> page(s, spec, -1));
        m.register(FRIENDS, "next", (s, spec) -> page(s, spec, 1));
    }

    // ------------------------------------------------------------------ opening

    /** /ir with no subcommand: the first page. */
    public void openHome(Player p) {
        register();
        menus().open(p, null, HOME, 0, null);
    }

    /** /ir drone menu: the player's drones. */
    public void openMain(Player p) {
        register();
        menus().open(p, null, LIST, 0, null);
    }

    public void openShop(Player p) {
        register();
        menus().open(p, null, SHOP, 0, null);
    }

    /** One drone's page (shift + right click on the drone, or a click on the list). */
    public void openDrone(Player p, String typeId) {
        register();
        menus().open(p, null, DRONE, 0, typeId);
    }

    // ------------------------------------------------------------------ shared buttons

    private static Button link(MenuSession s, ButtonSpec spec, String page) {
        ItemStack icon = s.icon(spec, null);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { s.open(page, s.context()); }
        };
    }

    private Button close(MenuSession s, ButtonSpec spec) {
        ItemStack icon = s.icon(spec, null);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { core.platform().closeMenu(c.player()); }
        };
    }

    private static Button page(MenuSession s, ButtonSpec spec, int dir) {
        int to = s.pageIndex() + dir;
        if (to < 0 || to >= s.pages()) {
            return null;
        }
        ItemStack icon = s.icon(spec, null, "page", to + 1, "pages", s.pages());
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { s.open(spec.page(), to); }
        };
    }

    private Button turretList(MenuSession s, ButtonSpec spec) {
        ItemStack icon = s.icon(spec, null);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                core.platform().closeMenu(c.player());
                c.player().performCommand("ironroost turret list");
            }
        };
    }

    /** A button that runs a drone action, tells the player the answer and draws the page again. */
    private Button action(MenuSession s, ButtonSpec spec, java.util.function.Function<Player, DronesCore.Answer> act, boolean always) {
        Drone d = drone(s);
        if (d == null && !always) {
            return null;
        }
        ItemStack icon = s.icon(spec, null, "type", typeName(s.context()));
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                DronesCore.Answer a = act.apply(c.player());
                if (a != null && !"none".equals(a.key())) {
                    core.tell(c.player(), a);
                }
                s.open(spec.page(), s.context());
            }
        };
    }

    private PlayerDrones session(MenuSession s) {
        PlayerDrones p = core.player(s.viewer().getUniqueId());
        return p == null || !p.ready() ? null : p;
    }

    private Drone drone(MenuSession s) {
        PlayerDrones p = session(s);
        return p == null ? null : p.drone(s.context());
    }

    private Object typeName(String id) {
        DroneType t = core.type(id);
        return t == null ? String.valueOf(id) : core.typeName(t);
    }

    private ItemStack head(MenuSession s, ButtonSpec spec, String state, DroneType type, int level, String group,
                           List<Component> extra, Object... ph) {
        String key = spec.langKey() + (state == null ? "" : "." + state);
        String nameKey = lang().has(key + ".name") ? key + ".name" : spec.langKey() + ".name";
        String loreKey = lang().has(key + ".lore") ? key + ".lore" : spec.langKey() + ".lore";
        List<Component> lore = new ArrayList<>(lang().itemList(loreKey, ph));
        lore.addAll(extra);
        DroneType.Look look = type == null ? new DroneType.Look("", "PLAYER_HEAD", "") : type.look(group, level);
        return core.platform().icons().textured(look.headTexture(), look.headMaterial(), lang().item(nameKey, ph), lore,
                spec.glow(state));
    }

    private Object[] stats(PlayerDrones s, Drone d, DroneType type) {
        ResolvedStats st = core.stats(s, d);
        boolean out = s.active() != null && s.active().drone() == d;
        double max = core.maxHealth(s, d);
        return new Object[] {"type", core.typeName(type), "level", d.level(), "max_level", type.def().maxLevel(s.group()),
                "health", DronesCore.fmt(d.health(max)), "max", DronesCore.fmt(max), "ammo", d.ammo().total(),
                "capacity", core.capacity(s, d), "range", st == null ? "?" : DronesCore.fmt(st.range()),
                "damage", st == null ? "?" : DronesCore.fmt(st.values().damage()), "group", s.group(),
                "state", lang().get(out ? "drone.state-out" : d.unlocked() ? "drone.state-ready" : "drone.state-locked"),
                "peace", lang().get(core.peacekeeping(d) ? "drone.info-peace-on" : "drone.info-peace-off")};
    }

    // ------------------------------------------------------------------ the list of the player's drones

    private List<Button> droneEntries(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        List<Button> out = new ArrayList<>();
        if (p == null) {
            out.add(Button.display(s.icon(spec, "syncing")));
            return out;
        }
        for (Drone d : p.drones()) {
            DroneType type = core.type(d.typeId());
            if (type == null) {
                continue;
            }
            boolean isOut = p.active() != null && p.active().drone() == d;
            String state = isOut ? "out" : d.unlocked() ? null : "locked";
            ItemStack icon = head(s, spec, state, type, d.level(), p.group(), List.of(), stats(p, d, type));
            String typeId = d.typeId();
            out.add(new Button() {
                public ItemStack icon() { return icon; }
                public void click(MenuClick c) {
                    if (c.right()) {
                        s.open(DRONE, typeId);
                        return;
                    }
                    PlayerDrones now = core.player(c.player().getUniqueId());
                    boolean stillOut = now != null && now.active() != null && now.active().drone().typeId().equals(typeId);
                    DronesCore.Answer a = stillOut ? core.deactivate(c.player()) : core.summon(c.player(), typeId);
                    core.tell(c.player(), a);
                    s.open(LIST, s.pageIndex());
                }
            });
        }
        if (out.isEmpty()) {
            out.add(Button.display(s.icon(spec, "none")));
        }
        return out;
    }

    // ------------------------------------------------------------------ one drone

    private Button info(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        DroneType type = core.type(s.context());
        if (p == null || d == null || type == null) {
            return Button.display(s.icon(spec, "unknown", "type", typeName(s.context())));
        }
        return Button.display(head(s, spec, null, type, d.level(), p.group(), List.of(), stats(p, d, type)));
    }

    private Button activate(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        if (p == null || d == null) {
            return null;
        }
        boolean out = p.active() != null && p.active().drone() == d;
        ItemStack icon = s.icon(spec, out ? "on" : "off", "type", typeName(s.context()));
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                PlayerDrones now = core.player(c.player().getUniqueId());
                boolean stillOut = now != null && now.active() != null && now.active().drone().typeId().equals(d.typeId());
                core.tell(c.player(), stillOut ? core.deactivate(c.player()) : core.summon(c.player(), d.typeId()));
                s.open(DRONE, s.context());
            }
        };
    }

    private Button park(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        if (p == null || d == null || p.active() == null || p.active().drone() != d) {
            return null;
        }
        boolean parked = p.active().mode() == ActiveDrone.Mode.PARK;
        ItemStack icon = s.icon(spec, parked ? "on" : "off", "price", core.trade().line(s.viewer(),
                core.prices(core.type(d.typeId())).action("park")));
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                core.tell(c.player(), core.park(c.player()));
                s.open(DRONE, s.context());
            }
        };
    }

    private Button target(MenuSession s, ButtonSpec spec, TargetCategory c) {
        Drone d = drone(s);
        if (d == null) {
            return null;
        }
        boolean on = d.targets(c);
        ItemStack icon = s.icon(spec, on ? "on" : "off");
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick click) {
                core.tell(click.player(), core.setTarget(click.player(), d.typeId(), c, !d.targets(c)));
                s.open(DRONE, s.context());
            }
        };
    }

    private Button peacekeeping(MenuSession s, ButtonSpec spec) {
        Drone d = drone(s);
        var pk = core.turrets().rules().config().peacekeeping();
        if (d == null || !pk.enabled()) {
            return null;
        }
        boolean on = core.peacekeeping(d);
        ItemStack icon = s.icon(spec, on ? "on" : "off");
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                core.tell(c.player(), core.setPeacekeeping(c.player(), d.typeId(), null));
                s.open(DRONE, s.context());
            }
        };
    }

    private Button upgrade(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        DroneType type = core.type(s.context());
        if (p == null || d == null || type == null) {
            return null;
        }
        Player viewer = s.viewer();
        int max = type.def().maxLevel(p.group());
        if (d.level() >= max) {
            return Button.display(s.icon(spec, "max", "level", d.level(), "max_level", max));
        }
        DronePrices.LevelPrice next = core.prices(type).level(p.group(), d.level() + 1);
        boolean free = viewer.hasPermission(DroneTrade.PERM_UPGRADE_FREE);
        List<Component> price = free ? List.of(Lang.noItalic(lang().get("drone.price-free"))) : core.trade().describe(viewer, next.cost());
        ResolvedStats now = core.stats(p, d);
        ResolvedStats then = core.turrets().catalog().stats(tw.sunlittown.ironroost.core.UnitKind.DRONE, d.typeId(), p.group(), d.level() + 1);
        DronesCore.Answer denied = core.trade().upgradeDenial(viewer, p, d);
        String state = denied == null ? null : "denied";
        String key = spec.langKey() + (state == null ? "" : "." + state);
        String loreKey = lang().has(key + ".lore") ? key + ".lore" : spec.langKey() + ".lore";
        String nameKey = lang().has(key + ".name") ? key + ".name" : spec.langKey() + ".name";
        Object[] ph = {"level", d.level(), "next", d.level() + 1, "max_level", max,
                "range", now == null ? "?" : DronesCore.fmt(now.range()), "range_next", then == null ? "?" : DronesCore.fmt(then.range()),
                "health", DronesCore.fmt(core.maxHealth(p, d)), "health_next", then == null ? "?" : DronesCore.fmt(then.health(40)),
                "ammo", core.capacity(p, d), "ammo_next", then == null ? "?" : then.maxAmmo(core.capacity(p, d)),
                "damage", now == null ? "?" : DronesCore.fmt(now.values().damage()),
                "damage_next", then == null ? "?" : DronesCore.fmt(then.values().damage())};
        List<Component> lore = new ArrayList<>(lang().itemList(loreKey, ph));
        lore.addAll(price);
        if (denied != null) {
            lore.add(Lang.noItalic(lang().get("drone." + denied.key(), denied.placeholders())));
        }
        ItemStack icon = core.platform().icons().icon(spec.material(state), lang().item(nameKey, ph), lore, spec.glow(state));
        int from = d.level();
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                // only the level this page showed (with its price): one click never buys two levels, and a page left
                // open while the level changed (a double click, an admin's setlevel) buys nothing
                if (drone(s) == d && d.level() == from) {
                    core.tell(c.player(), core.upgrade(c.player(), d.typeId()));
                }
                s.open(DRONE, s.context());
            }
        };
    }

    private Button repair(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        DroneType type = core.type(s.context());
        if (p == null || d == null || type == null || !core.prices(type).repair().enabled()) {
            return null;
        }
        Player viewer = s.viewer();
        if (d.damageTaken() <= 0.0001) {
            return Button.display(s.icon(spec, "full"));
        }
        RepairService.Quote q = core.trade().quote(viewer, p, d);
        DronesCore.Answer denied = core.trade().repairDenial(viewer, p, d);
        Object price = q.free() || q.price() <= 0 ? lang().get("drone.price-free") : core.platform().wallet().format(q.price());
        List<Component> extra = denied == null ? List.of() : List.of(Lang.noItalic(lang().get("drone." + denied.key(), denied.placeholders())));
        String state = denied == null ? null : "denied";
        String key = spec.langKey() + (state == null ? "" : "." + state);
        String loreKey = lang().has(key + ".lore") ? key + ".lore" : spec.langKey() + ".lore";
        String nameKey = lang().has(key + ".name") ? key + ".name" : spec.langKey() + ".name";
        Object[] ph = {"health", DronesCore.fmt(q.health()), "missing", DronesCore.fmt(q.missing()), "price", price};
        List<Component> lore = new ArrayList<>(lang().itemList(loreKey, ph));
        lore.addAll(extra);
        ItemStack icon = core.platform().icons().icon(spec.material(state), lang().item(nameKey, ph), lore, spec.glow(state));
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                core.tell(c.player(), core.repair(c.player(), d.typeId()));
                s.open(DRONE, s.context());
            }
        };
    }

    // ------------------------------------------------------------------ the shop

    private List<Button> shopEntries(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        List<Button> out = new ArrayList<>();
        if (p == null) {
            out.add(Button.display(s.icon(spec, "syncing")));
            return out;
        }
        Player viewer = s.viewer();
        for (DroneType type : core.types().values()) {
            DronePrices prices = core.prices(type);
            if (!prices.shopEnabled() || !DroneTrade.mayBuy(viewer, type)) {
                continue;
            }
            Drone d = p.drone(type.id());
            boolean owned = d != null && d.unlocked();
            DronesCore.Answer denied = owned ? null : core.trade().buyDenial(viewer, p, type);
            String state = owned ? "owned" : denied == null ? null : "denied";
            List<Component> extra = new ArrayList<>(owned ? List.of() : core.trade().describe(viewer, prices.shop()));
            if (prices.shop().isEmpty() && !owned) {
                extra.add(Lang.noItalic(lang().get("drone.price-free")));
            }
            if (denied != null) {
                extra.add(Lang.noItalic(lang().get("drone." + denied.key(), denied.placeholders())));
            }
            ItemStack icon = head(s, spec, state, type, 1, p.group(), extra, "type", core.typeName(type),
                    "max_level", type.def().maxLevel(p.group()));
            String id = type.id();
            out.add(new Button() {
                public ItemStack icon() { return icon; }
                public void click(MenuClick c) {
                    core.tell(c.player(), core.buy(c.player(), id));
                    s.open(SHOP, s.pageIndex());
                }
            });
        }
        if (out.isEmpty()) {
            out.add(Button.display(s.icon(spec, "none")));
        }
        return out;
    }

    // ------------------------------------------------------------------ friends

    private List<Button> friendEntries(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        List<Button> out = new ArrayList<>();
        if (p == null) {
            return out;
        }
        for (Map.Entry<UUID, String> f : p.friends().entrySet()) {
            String name = f.getValue();
            ItemStack icon = s.headIcon(spec, f.getKey(), name, null, "player", name);
            out.add(new Button() {
                public ItemStack icon() { return icon; }
                public void click(MenuClick c) {
                    core.tell(c.player(), core.untrust(c.player(), name));
                    s.open(FRIENDS, s.pageIndex());
                }
            });
        }
        return out;
    }
}
