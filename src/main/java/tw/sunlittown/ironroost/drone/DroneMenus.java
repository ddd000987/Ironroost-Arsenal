package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.ironroost.drone.weapon.ShieldRules;
import tw.sunlittown.ironroost.target.HealTargets;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.upgrade.Cost;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.menu.AmmoGauge;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.ButtonSpec;
import tw.sunlittown.turrets.menu.HealButtons;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuSession;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.menu.Nav;
import tw.sunlittown.turrets.menu.PlayerPicker;
import tw.sunlittown.turrets.money.RepairService;
import tw.sunlittown.turrets.platform.PlayerItems;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The drone menus, built by the same menu system as the turret menus and laid out in menus.yml:
 * {@value #LIST} (a player's drones), {@value #DRONE} (one drone: status, ammo, targets, attack mode, upgrade,
 * repair), {@value #AMMO} (its ammo, which works like the turrets' page), {@value #SHOP} (the types for sale) and {@value #FRIENDS} (the player's friends list).
 * Every type gets the same pages. Every click goes through {@link DronesCore},
 * which checks everything again, so a button can never do what the command wouldn't, and the page is drawn again
 * after it.
 */
public final class DroneMenus {

    public static final String LIST = "drones";
    public static final String DRONE = "drone";
    /** What can be upgraded about one drone. */
    static final String UPGRADES = "drone-upgrade";
    /** One drone's ammo bay. */
    public static final String AMMO = "drone-ammo";
    public static final String SHOP = "drone-shop";
    /** The broken drones a player carries, to repair. */
    public static final String REPAIRS = "drone-repair";
    public static final String FRIENDS = "drone-friends";
    /** The first page of /ars with no subcommand: turrets, drones and the shop. */
    public static final String HOME = Menus.HOME;
    /** Online players to add as friends. */
    public static final String FRIENDS_ADD = "drone-friends-add";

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
        m.register(HOME, "close", Nav::close);
        Nav.register(m, LIST, HOME);
        Nav.register(m, DRONE, LIST);
        Nav.register(m, SHOP, HOME); // every shop tab goes back to where the shop was opened from
        Nav.register(m, FRIENDS, LIST);
        Nav.register(m, FRIENDS_ADD, FRIENDS);
        Nav.register(m, AMMO, LIST);

        m.registerList(LIST, "entries", this::droneEntries);
        m.register(LIST, "shop", (s, spec) -> link(s, spec, SHOP));
        m.register(LIST, "friends", (s, spec) -> link(s, spec, FRIENDS));
        m.register(LIST, "close", Nav::close);

        m.register(DRONE, "info", this::info);
        m.register(DRONE, "activate", this::activate);
        m.register(DRONE, "ammo", this::ammoLink);
        m.register(DRONE, "park", this::park);
        m.register(DRONE, "move", this::move);
        m.register(DRONE, "pilot", this::pilot);
        m.register(DRONE, "load", (s, spec) -> action(s, spec, p -> core.ammo().load(p, s.context()), true));
        m.register(DRONE, "unload", (s, spec) -> action(s, spec, p -> core.ammo().unload(p, s.context()), true));
        for (TargetCategory c : TargetCategory.values()) {
            m.register(DRONE, "target-" + c.key(), c == TargetCategory.PLAYERS ? this::players : (s, spec) -> target(s, spec, c));
        }
        m.register(DRONE, "attack-mode", this::attackMode);
        HealButtons.register(m, DRONE, this::healing, () -> core.turrets().protection().hasTowns());
        HealButtons.registerProtect(m, DRONE, this::protecting, () -> core.turrets().protection().hasTowns());
        m.register(DRONE, "protect-first", this::protectFirst);
        m.register(DRONE, "upgrade", this::upgrades);
        Nav.register(m, UPGRADES, DRONE);
        m.register(UPGRADES, "info", (s, spec) -> info(s, spec));
        for (UpgradeTrack t : UpgradeTrack.values()) {
            m.register(UPGRADES, t.id(), (s, spec) -> upgrade(s, spec, t));
        }
        m.register(DRONE, "repair", this::repair);
        m.register(DRONE, "take-out", this::takeOutOfBay);

        m.register(AMMO, "info", this::bayInfo);
        m.registerList(AMMO, "gauge", (s, spec) -> gauge(s).bar(s, spec));
        m.registerBay(AMMO, "gauge", this::cursorClick);
        m.registerTitleValues(AMMO, s -> gauge(s).placeholders());
        m.registerInventoryClick(AMMO, this::inventoryClick);
        m.register(AMMO, "deposit-all", (s, spec) -> action(s, spec,
                p -> mayUse(p) ? core.ammo().load(p, s.context()) : null, true));
        m.register(AMMO, "withdraw-all", this::takeOut);

        m.registerList(SHOP, "entries", this::shopEntries);
        m.register(SHOP, "controller", this::controllerForSale);
        m.register(SHOP, "repairs", (s, spec) -> link(s, spec, REPAIRS));
        Nav.register(m, REPAIRS, SHOP);
        m.register(REPAIRS, "info", (s, spec) -> Button.display(s.icon(spec, null)));
        m.registerList(REPAIRS, "entries", this::broken);

        m.registerList(FRIENDS, "entries", this::friendEntries);
        m.register(FRIENDS, "add", (s, spec) -> link(s, spec, FRIENDS_ADD));
        PlayerPicker.register(m, core.platform(), FRIENDS_ADD, (s, other) -> {
            PlayerDrones p = session(s);
            return p != null && !other.getUniqueId().equals(s.viewer().getUniqueId()) && !p.isFriend(other.getUniqueId());
        }, (s, name) -> {
            core.tell(s.viewer(), core.orders().trust(s.viewer(), name));
            s.redraw();
        });
        m.register(FRIENDS, "info", (s, spec) -> Button.display(s.icon(spec, null)));
    }

    // ------------------------------------------------------------------ opening

    /** /ars with no subcommand: the first page. */
    public void openHome(Player p) {
        register();
        menus().open(p, null, HOME, 0, null);
    }

    /** /ars drone menu: the player's drones. */
    public void openMain(Player p) {
        register();
        menus().open(p, null, LIST, 0, null);
    }

    public void openShop(Player p) {
        register();
        menus().open(p, null, SHOP, 0, null);
    }

    /**
     * /drone and /ars drone without arguments: the page of the drone in use: the one that is out, else the one used
     * last if it is still the player's, else their first one; with none, the shop.
     */
    public void openInUse(Player p) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            core.tell(p, DronesCore.Answer.no("syncing"));
            return;
        }
        Drone d = s.active() != null ? s.active().drone() : s.drone(s.lastType());
        if (s.active() == null && !usable(d)) {
            d = s.drones().stream().filter(this::usable).findFirst().orElse(null);
        }
        if (d == null) {
            openShop(p);
        } else {
            openDrone(p, d.typeId());
        }
    }

    private boolean usable(Drone d) {
        return d != null && d.unlocked() && core.type(d.typeId()) != null;
    }

    /** One drone's page (a right click on the drone or in the list). */
    public void openDrone(Player p, String typeId) {
        register();
        menus().open(p, null, DRONE, 0, typeId);
    }

    /** The page where a drone is upgraded. */
    void openUpgrades(Player p, String typeId) {
        register();
        menus().open(p, null, UPGRADES, 0, typeId);
    }

    // ------------------------------------------------------------------ shared buttons

    private static Button link(MenuSession s, ButtonSpec spec, String page) {
        ItemStack icon = s.icon(spec, null);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { s.open(page, s.context()); }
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
                if (a == null) {
                    return; // refused and already told (the menu is closing)
                }
                if (!"none".equals(a.key())) {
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
        return head(s, spec, state, type, level, group, List.of(), extra, ph);
    }

    private ItemStack head(MenuSession s, ButtonSpec spec, String state, DroneType type, int level, String group,
                           List<Component> before, List<Component> extra, Object... ph) {
        String key = spec.langKey() + (state == null ? "" : "." + state);
        String nameKey = lang().has(key + ".name") ? key + ".name" : spec.langKey() + ".name";
        String loreKey = lang().has(key + ".lore") ? key + ".lore" : spec.langKey() + ".lore";
        List<Component> lore = new ArrayList<>(before);
        List<Component> buttonLore = lang().itemList(loreKey, ph);
        if (!lore.isEmpty() && (!buttonLore.isEmpty() || !extra.isEmpty())) {
            lore.add(Component.empty());
        }
        lore.addAll(buttonLore);
        lore.addAll(extra);
        DroneType.Look look = type == null ? new DroneType.Look("", "PLAYER_HEAD", "") : type.look(group, level);
        return core.platform().icons().drone(type == null ? "" : type.id(), look.headTexture(), look.headMaterial(),
                lang().item(nameKey, ph), lore, spec.glow(state));
    }

    private Object[] stats(PlayerDrones s, Drone d, DroneType type) {
        ResolvedStats st = core.stats(s, d);
        boolean out = s.active() != null && s.active().drone() == d;
        double max = core.maxHealth(s, d);
        int[] had = core.upgrades(s, d);
        return new Object[] {"type", core.typeName(type), "level", d.level(), "max_level", type.def().maxLevel(s.group()),
                "upgrades", had[0], "max_upgrades", had[1], "speed", DronesCore.fmt(type.speed(st)),
                "health", DronesCore.fmt(d.health(max)), "max", DronesCore.fmt(max), "ammo", core.ammo().ammoShown(d),
                "capacity", core.capacity(s, d), "range", st == null ? "?" : DronesCore.fmt(st.range()),
                "damage", st == null ? "?" : DronesCore.fmt(st.values().damage()), "group", s.group(),
                "radius", extra(st, "shield-radius", 1), "seconds", extra(st, "shield-seconds", 1),
                "state", lang().get(out ? "drone.state-out" : d.unlocked() ? "drone.state-ready" : "drone.state-locked"),
                "mode", lang().get("drone.attack-mode." + core.orders().mode(d).key())};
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
            ItemStack icon = head(s, spec, state, type, d.level(), p.group(),
                    tw.sunlittown.ironroost.text.UnitDescriptions.droneFlavour(type, lang()), List.of(), stats(p, d, type));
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
                    if (a.ok()) {
                        core.platform().closeMenu(c.player());
                    } else {
                        s.redraw();
                    }
                }
            });
        }
        for (LooseDrones.Lying l : core.loose().wrecksOf(s.viewer().getUniqueId())) {
            DroneType type = core.type(l.record.typeId());
            if (type != null) {
                var at = l.spot.block();
                out.add(Button.display(broken(s, spec, "broken", type, List.of(), "type", core.typeName(type), "world", at.world(),
                        "x", at.x(), "y", at.y(), "z", at.z())));
            }
        }
        if (out.isEmpty()) {
            out.add(Button.display(s.icon(spec, "none")));
        }
        return out;
    }

    /** The picture of a broken drone of this type. */
    private ItemStack broken(MenuSession s, ButtonSpec spec, String state, DroneType type, List<Component> extra, Object... ph) {
        String key = spec.langKey() + (state == null ? "" : "." + state);
        List<Component> lore = new ArrayList<>(lang().itemList(key + ".lore", ph));
        lore.addAll(extra);
        DroneType.Look look = type.look(null, 1);
        return core.platform().icons().drone(type.id() + "_broken", look.headTexture(), look.headMaterial(),
                lang().item(key + ".name", ph), lore, spec.glow(state));
    }

    /** The broken drones in the player's inventory. A click pays for the repair and gives them a whole one. */
    private List<Button> broken(MenuSession s, ButtonSpec spec) {
        Player viewer = s.viewer();
        List<Button> out = new ArrayList<>();
        core.loose().carried(viewer).forEach((slot, mark) -> {
            DroneType type = core.type(mark.type());
            if (type == null) {
                return;
            }
            double price = core.loose().mendPrice(viewer, mark);
            DronesCore.Answer denied = core.loose().mendDenial(viewer, mark, price);
            int had = LooseDrones.parse(mark.levels()).values().stream().mapToInt(l -> l - 1).sum();
            ItemStack icon = broken(s, spec, null, type, denied == null ? List.of()
                            : List.of(Lang.noItalic(lang().get("drone." + denied.key(), denied.placeholders()))),
                    "type", core.typeName(type), "upgrades", had,
                    "price", price > 0 ? core.platform().wallet().format(price) : lang().get("drone.price-free"));
            out.add(Button.of(icon, c -> {
                core.tell(c.player(), core.loose().mend(c.player(), slot, mark.unit(), () -> menus().redraw(c.player(), c.view())));
                s.open(REPAIRS, s.pageIndex());
            }));
        });
        if (out.isEmpty()) {
            out.add(Button.display(s.icon(spec, "none")));
        }
        return out;
    }

    // ------------------------------------------------------------------ one drone

    /** Takes the drone out of the bay as an item. */
    private Button takeOutOfBay(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        if (p == null || d == null || !d.unlocked() || p.active() != null && p.active().drone() == d) {
            return null;
        }
        return Button.of(s.icon(spec, null), c -> {
            core.tell(c.player(), core.takeOut(c.player(), d.typeId()));
            s.open(LIST, (String) null);
        });
    }

    private Button info(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        DroneType type = core.type(s.context());
        if (p == null || d == null || type == null) {
            return Button.display(s.icon(spec, "unknown", "type", typeName(s.context())));
        }
        return Button.display(head(s, spec, isShield(p, d) ? "shield" : null, type, d.level(), p.group(),
                tw.sunlittown.ironroost.text.UnitDescriptions.droneFlavour(type, lang()), List.of(), stats(p, d, type)));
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
                DronesCore.Answer a = stillOut ? core.deactivate(c.player()) : core.summon(c.player(), d.typeId());
                core.tell(c.player(), a);
                if (stillOut && a.ok()) {
                    s.backTo(LIST);
                } else {
                    s.redraw();
                }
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

    /** Brings a parked drone (or one that never follows) to where the player stands. */
    private Button move(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        DroneType type = core.type(s.context());
        if (p == null || d == null || type == null || p.active() == null || p.active().drone() != d
                || p.active().mode() != ActiveDrone.Mode.PARK && !type.stationary()) {
            return null;
        }
        return Button.of(s.icon(spec, null), c -> {
            core.tell(c.player(), core.move(c.player()));
            s.redraw();
        });
    }

    /** Flies the drone that is out by hand; only for a player with a controller in hand. */
    private Button pilot(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        if (p == null || d == null || p.active() == null || p.active().drone() != d || !core.pilots().offered(s.viewer(), p.active())) {
            return null;
        }
        return Button.of(s.icon(spec, null), c -> {
            s.menus().platformClose(c.player());
            core.platform().sync(() -> core.control().fly(c.player())); // once the page is closed
        });
    }

    /** Whom the page's drone heals, or null if it doesn't heal. */
    private HealButtons.Unit healing(MenuSession s) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        HealTargets rules = p == null || d == null ? null : core.orders().healTargets(p, d);
        return rules == null ? null : new HealButtons.Unit(rules, d.settings(), o -> core.orders().flipHeal(p, d, o));
    }

    /** Whom the page's drone protects, or null if it is no shield drone. */
    private HealButtons.Unit protecting(MenuSession s) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        ShieldRules rules = p == null || d == null ? null : core.orders().shieldRules(p, d);
        return rules == null ? null : new HealButtons.Unit(rules.whom(), d.settings(), o -> core.orders().flipProtect(p, d, o));
    }

    /** Who gets the shield first. Left click: the next one; right click: the one before. */
    private Button protectFirst(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        ShieldRules rules = p == null || d == null ? null : core.orders().shieldRules(p, d);
        if (rules == null) {
            return null;
        }
        ShieldRules.Priority now = rules.priority(d.settings());
        return Button.of(s.icon(spec, now.key()), c -> {
            if (rules.priorityLocked()) {
                menus().sounds().refused();
                s.lang().send(c.player(), "menu.locked");
            } else if (core.orders().setShieldPriority(p, d, now.next(c.right()))) {
                s.redraw();
            }
        });
    }

    private boolean isShield(PlayerDrones p, Drone d) {
        return core.orders().shieldRules(p, d) != null;
    }

    private static String extra(ResolvedStats s, String key, double times) {
        return s == null ? "?" : DronesCore.fmt(s.values().extra(key, 0) * times);
    }

    private Button target(MenuSession s, ButtonSpec spec, TargetCategory c) {
        Drone d = drone(s);
        if (d == null || healing(s) != null || protecting(s) != null) {
            return null;
        }
        boolean on = d.targets(c);
        List<Component> unused = GuardDuty.guards(d) ? List.of(Lang.noItalic(lang().get("drone.guard-unused"))) : List.of();
        ItemStack icon = s.icon(spec, on ? "on" : "off", null, unused);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick click) {
                core.tell(click.player(), core.orders().setTarget(click.player(), d.typeId(), c, !d.targets(c)));
                s.open(DRONE, s.context());
            }
        };
    }

    /** Which players: none, only those who attacked first, or all. Left click: the next one; right click: the one before. */
    private Button players(MenuSession s, ButtonSpec spec) {
        Drone d = drone(s);
        if (d == null || healing(s) != null || protecting(s) != null) {
            return null;
        }
        PlayerTargets now = core.orders().playerTargets(d);
        List<Component> unused = GuardDuty.guards(d) ? List.of(Lang.noItalic(lang().get("drone.guard-unused"))) : List.of();
        ItemStack icon = s.icon(spec, now == PlayerTargets.FIRST ? "mixed" : now.key(), null, unused);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick click) {
                core.tell(click.player(), core.orders().setPlayers(click.player(), d.typeId(), core.orders().nextPlayers(click.player(), d, click.right())));
                s.open(DRONE, s.context());
            }
        };
    }

    /** Left click: the next attack mode; right click: the one before. */
    private Button attackMode(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        if (p == null || d == null || !core.orders().attacksOnItsOwn(p, d)) {
            return null;
        }
        AttackMode now = core.orders().mode(d);
        ItemStack icon = s.icon(spec, now.key());
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                core.tell(c.player(), core.orders().setMode(c.player(), d.typeId(), now.next(c.right())));
                s.open(DRONE, s.context());
            }
        };
    }

    /** To the page where the drone is upgraded, with how many of its upgrades it has had. */
    private Button upgrades(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        DroneType type = core.type(s.context());
        if (p == null || d == null || type == null) {
            return null;
        }
        int[] had = core.upgrades(p, d);
        return Button.of(s.icon(spec, had[0] >= had[1] ? "max" : null, "upgrades", had[0], "max_upgrades", had[1]),
                c -> s.open(UPGRADES, s.context()));
    }

    /** One thing that can be upgraded: its numbers now and at the next level, and the price. A click buys the level. */
    private Button upgrade(MenuSession s, ButtonSpec spec, UpgradeTrack track) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        DroneType type = core.type(s.context());
        var up = p == null || d == null || type == null ? null : type.def().upgrades(p.group());
        if (up == null || !up.tracks().contains(track)) {
            return null;
        }
        Player viewer = s.viewer();
        int level = core.level(p, d, track), max = up.max(track);
        boolean top = level >= max;
        DronesCore.Answer denied = top ? null : core.trade().upgradeDenial(viewer, p, d, track);
        String state = top ? "on" : denied != null ? "denied" : null;
        Object[] ph = {"level", level, "max_level", max};
        List<Component> lore = new ArrayList<>(lang().itemList(spec.langKey() + ".lore", ph));
        Map<String, String> first = numbers(type, at(p, d, track, 1)), last = numbers(type, at(p, d, track, max)),
                now = numbers(type, at(p, d, track, level)), next = numbers(type, at(p, d, track, level + 1));
        for (Map.Entry<String, String> e : now.entrySet()) {
            String key = e.getKey();
            if (Objects.equals(first.get(key), last.get(key))) {
                continue; // this upgrade never changes it
            }
            Component line = lang().get("drone.upgrade-lines." + key, "now", e.getValue());
            if (!top && next.containsKey(key) && !next.get(key).equals(e.getValue())) {
                line = line.append(lang().get("drone.upgrade-lines.next", "next", next.get(key)));
            }
            lore.add(Lang.noItalic(line));
        }
        if (!top) {
            lore.add(Lang.noItalic(lang().get("drone.upgrade-lines.price")));
            List<Cost> cost = core.prices(type).level(p.group(), track, level + 1).cost();
            if (cost.isEmpty() || viewer.hasPermission(DroneTrade.PERM_UPGRADE_FREE)) {
                lore.add(Lang.noItalic(lang().get("drone.price-free")));
            } else {
                lore.addAll(core.trade().describe(viewer, cost));
            }
        }
        if (denied != null) {
            lore.add(Lang.noItalic(lang().get("drone." + denied.key(), denied.placeholders())));
        }
        ItemStack icon = s.menus().icon(spec, state, spec.material(state), lang().item(spec.langKey() + ".name", ph), lore);
        if (top) {
            return Button.display(icon);
        }
        ItemStack shown = level > 1 ? s.menus().icons().bar(icon, (level - 1.0) / (max - 1)) : icon;
        return new Button() {
            public ItemStack icon() { return shown; }
            public void click(MenuClick c) {
                // only the level this page showed (with its price): one click never buys two levels, and a page left
                // open while the level changed (a double click, an admin's setlevel) buys nothing
                if (drone(s) == d && core.level(p, d, track) == level) {
                    core.tell(c.player(), core.upgrade(c.player(), d.typeId(), track));
                }
                s.open(UPGRADES, s.context());
            }
        };
    }

    /** The drone's numbers if one of its upgrades were at {@code level}. */
    private ResolvedStats at(PlayerDrones p, Drone d, UpgradeTrack track, int level) {
        return core.turrets().catalog().stats(tw.sunlittown.ironroost.core.UnitKind.DRONE, d.typeId(), p.group(),
                t -> t == track ? level : d.level(t));
    }

    /** What an upgrade may change, as it is written on the page: drone.upgrade-lines.&lt;key&gt; → the number. */
    Map<String, String> numbers(DroneType type, ResolvedStats st) {
        Map<String, String> out = new LinkedHashMap<>();
        if (st == null) {
            return out;
        }
        var v = st.values();
        var file = type.def().settings();
        String own = st.behavior() + ".";
        boolean heals = "healing".equals(st.behavior());
        if (heals) { // a beam that is always on: what it gives back each second
            double least = v.extra("heal", v.damage()) * 20 / Math.max(1, st.cooldownTicks());
            double most = v.extra("heal", v.damageMax()) * 20 / Math.max(1, st.cooldownTicks());
            out.put("heal", rate(least) + (most > least ? "-" + rate(most) : ""));
        } else {
            String hurt = DronesCore.fmt(v.damage());
            out.put("damage", v.damageMax() > v.damage() ? hurt + "-" + DronesCore.fmt(v.damageMax()) : hurt);
        }
        for (String key : List.of("heal-radius", "splash-radius", "push", "shield-seconds")) {
            out.put(key, DronesCore.fmt(v.extra(key, file.getDouble(own + key, 0))));
        }
        out.put("hearts", DronesCore.fmt(v.extra("absorption-level", file.getDouble(own + "absorption-level", 0)) * 2));
        if (!heals) {
            out.put("cooldown", java.math.BigDecimal.valueOf(st.cooldownTicks(), 0)
                    .divide(java.math.BigDecimal.valueOf(20)).stripTrailingZeros().toPlainString());
        }
        out.put("max-targets", String.valueOf(v.maxTargets()));
        out.put("accuracy", DronesCore.fmt(v.accuracy() * 100));
        out.put("shield".equals(st.behavior()) ? "guards" : "range", DronesCore.fmt(st.range()));
        out.put("shield-radius", DronesCore.fmt(v.extra("shield-radius", file.getDouble(own + "shield-radius", 0))));
        out.put("speed", DronesCore.fmt(type.speed(st)));
        out.put("health", DronesCore.fmt(st.health(40)));
        double amount = v.extra("regen-amount", file.getDouble("regen.amount", 0));
        double seconds = v.extra("regen-seconds", file.getDouble("regen.every-seconds", 0));
        out.put("regen", amount <= 0 || seconds <= 0 ? "0" : DronesCore.fmt(amount * 60 / seconds));
        out.put("ammo", String.valueOf(st.maxAmmo(0)));
        return out;
    }

    private static String rate(double v) {
        return java.math.BigDecimal.valueOf(v).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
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
        ItemStack icon = s.menus().icon(spec, state, spec.material(state), lang().item(nameKey, ph), lore);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                DronesCore.Answer a = core.repair(c.player(), d.typeId());
                core.tell(c.player(), a);
                if (a.ok()) {
                    menus().sounds().own();
                }
                s.open(DRONE, s.context());
            }
        };
    }

    // ------------------------------------------------------------------ the ammo bay

    private Button ammoLink(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        if (p == null || d == null || !core.ammo().takesAmmo(d) && d.ammo().total() == 0 && !d.ammo().hasBox()) {
            return null;
        }
        ItemStack icon = s.icon(spec, null, gauge(s).placeholders());
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { s.open(AMMO, s.context()); }
        };
    }

    private Button bayInfo(MenuSession s, ButtonSpec spec) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        if (p == null || d == null) {
            return Button.display(s.icon(spec, "unknown", "type", typeName(s.context())));
        }
        AmmoService ammo = core.turrets().ammo();
        AmmoRules r = core.ammoRules(d);
        return Button.display(s.icon(spec, d.ammo().hasBox() ? "infinite" : null, null,
                AmmoGauge.kindLines(s.lang(), spec.langKey() + ".kind", r.accepted(ammo.catalog()), ammo::name),
                gauge(s).placeholders("per_shot", r.roundsPerShot())));
    }

    /** The rounds of the drone the page is about (none while its owner's data is being read). */
    private AmmoGauge gauge(MenuSession s) {
        PlayerDrones p = session(s);
        Drone d = drone(s);
        return p == null || d == null ? new AmmoGauge(0, 0, false)
                : new AmmoGauge(d.ammo().total(), core.capacity(p, d), d.ammo().hasBox());
    }

    /** Takes the infinite ammo box out again, or all ammo with {@code ammo.take-out}. */
    private Button takeOut(MenuSession s, ButtonSpec spec) {
        Drone d = drone(s);
        boolean all = core.turrets().ammo().config().takeOut();
        if (d == null || !all && !d.ammo().hasBox()) {
            return null;
        }
        ItemStack icon = s.icon(spec, all ? null : "box");
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (mayUse(c.player())) {
                    core.tell(c.player(), core.ammo().unload(c.player(), s.context()));
                    s.open(AMMO, s.context());
                }
            }
        };
    }

    /** A click on the bar with ammo on the cursor: left puts the stack in, right one item. */
    private void cursorClick(MenuClick c) {
        PlayerItems.Stack held = core.platform().inventories().slot(c.player(), PlayerItems.CURSOR);
        if (held != null && mayUse(c.player())) {
            put(c, PlayerItems.CURSOR, c.right() ? 1 : held.amount());
        }
    }

    /** Shift-clicking ammo in your own inventory puts that stack in. */
    private void inventoryClick(MenuClick c, int slot) {
        if (!core.turrets().ammo().config().clickInventoryToDeposit()) {
            return;
        }
        PlayerItems.Stack stack = core.platform().inventories().slot(c.player(), slot);
        if (stack != null && mayUse(c.player())) {
            put(c, slot, stack.amount());
        }
    }

    private void put(MenuClick c, int source, int max) {
        String typeId = c.view().context();
        core.tell(c.player(), core.ammo().loadFrom(c.player(), typeId, source, max));
        menus().redraw(c.player(), c.view());
    }

    /** False (and the menu closes) if the player lost the use of drones while the menu was open. */
    private boolean mayUse(Player p) {
        if (p.hasPermission(DronesCore.PERM_USE)) {
            return true;
        }
        core.platform().closeMenu(p);
        core.tell(p, DronesCore.Answer.no("no-permission", "type", ""));
        return false;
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
            DronesCore.Answer denied = core.trade().buyDenial(viewer, p, type);
            String state = denied != null ? "denied" : owned ? "owned" : null;
            List<Component> extra = new ArrayList<>(core.trade().describe(viewer, prices.shop()));
            if (prices.shop().isEmpty()) {
                extra.add(Lang.noItalic(lang().get("drone.price-free")));
            }
            if (denied != null) {
                extra.add(Lang.noItalic(lang().get("drone." + denied.key(), denied.placeholders())));
            }
            ItemStack icon = head(s, spec, state, type, 1, p.group(), core.droneDescription(type, p.group(), 1), extra,
                    "type", core.typeName(type), "max_level", type.def().maxLevel(p.group()),
                    "upgrades", type.def().upgrades(p.group()).tracks().size());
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

    private Button controllerForSale(MenuSession s, ButtonSpec spec) {
        if (!core.control().sold()) {
            return null;
        }
        List<tw.sunlittown.turrets.upgrade.Cost> price = core.controllerPrice();
        ItemStack icon = s.icon(spec, null, "price", core.trade().line(s.viewer(), price));
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                core.tell(c.player(), core.control().buy(c.player()));
                s.open(SHOP, s.pageIndex());
            }
        };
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
                    core.tell(c.player(), core.orders().untrust(c.player(), name));
                    s.open(FRIENDS, s.pageIndex());
                }
            });
        }
        return out;
    }
}
