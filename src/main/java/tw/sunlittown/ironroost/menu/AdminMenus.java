package tw.sunlittown.ironroost.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.ironroost.drone.Drone;
import tw.sunlittown.ironroost.drone.DroneCommand;
import tw.sunlittown.ironroost.drone.DroneType;
import tw.sunlittown.ironroost.drone.PlayerDrones;
import tw.sunlittown.ironroost.gun.GunCommand;
import tw.sunlittown.ironroost.store.UnitRepository.TurretSummary;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.ButtonSpec;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuSession;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.menu.Nav;
import tw.sunlittown.turrets.menu.PlayerPicker;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The admin pages: giving things, every player's turrets and drones, and looking after the plugin. A button does its
 * work by running the /ars command for it, so the command's permission, checks and messages hold here too; a button is
 * hidden from whoever may not use its command.
 */
final class AdminMenus {

    static final String ADMIN = "admin";
    static final String GIVE_PLAYER = "admin-give-player";
    /** What to give one player; the context is a {@link Gift}. */
    static final String GIVE = "admin-give";
    /** Every turret, or one owner's (the context is the owner's id). */
    static final String TURRETS = "admin-turrets";
    static final String OWNERS = "admin-owners";
    static final String TURRET = "admin-turret";
    /** "Are you sure?"; the context says what about: {@value #REMOVE} or {@value #REBUILD}. */
    static final String CONFIRM = "admin-confirm";
    static final String DRONE_PLAYER = "admin-drone-player";
    /** One player's drones; the context is the player's name. */
    static final String DRONES = "admin-drones";
    /** One drone of a player; the context is "name|type". */
    static final String DRONE = "admin-drone";
    static final String GROUPS = "admin-groups";
    static final String PARDON = "admin-pardon";

    static final String REMOVE = "remove";
    static final String REBUILD = "rebuild";

    private static final String TP = "ironroost.arsenal.turret.command.";
    static final String PERM_OTHERS = TP + "list.others";
    static final List<Integer> AMOUNTS = List.of(1, 5, 16, 32, 64);
    /** Lines an icon shows of a long status; a click writes all of it in the chat. */
    private static final int MOST_LINES = 24;

    /** What {@value #GIVE} is set to. Player names have no '|'. */
    record Gift(String player, String kind, int amount, int level) {

        static Gift parse(String context) {
            String[] p = context.split("\\|", -1);
            return new Gift(p[0], p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]));
        }

        @Override
        public String toString() {
            return player + "|" + kind + "|" + amount + "|" + level;
        }
    }

    private final IronroostCore core;
    private final TurretsCore turrets;
    private final TurretCards cards;
    private final IronroostCommand command;
    private final GunCommand gunCommand;

    AdminMenus(IronroostCore core, TurretCards cards) {
        this.core = core;
        this.turrets = core.turrets();
        this.cards = cards;
        this.command = new IronroostCommand(core, new TurretCommand(turrets));
        this.gunCommand = new GunCommand(core.guns());
    }

    void register() {
        Menus m = turrets.menus();
        m.register(Menus.HOME, "admin", (s, spec) -> offered(s.viewer()) ? Nav.link(s, spec, ADMIN) : null);

        Nav.register(m, ADMIN, Menus.HOME);
        m.register(ADMIN, "give", (s, spec) -> kinds(s.viewer()).isEmpty() ? null : Nav.link(s, spec, GIVE_PLAYER));
        m.register(ADMIN, "turrets", (s, spec) -> may(s, PERM_OTHERS) ? Nav.link(s, spec, TURRETS) : null);
        m.register(ADMIN, "drones", (s, spec) -> anyDrone(s.viewer()) ? Nav.link(s, spec, DRONE_PLAYER) : null);
        m.register(ADMIN, "pardon", (s, spec) -> may(s, TP + "pardon") ? Nav.link(s, spec, PARDON) : null);
        m.register(ADMIN, "status", (s, spec) -> may(s, IronroostCommand.STATUS_PERMISSION)
                ? Button.of(lines(s, spec, command.statusLines()), c -> run(c.player(), "status")) : null);
        m.register(ADMIN, "pack", this::pack);
        m.register(ADMIN, "rebuild", (s, spec) -> may(s, GunCommand.PERM_PACK) && core.guns().pack().settings().enabled()
                ? Button.of(s.icon(spec, null), c -> s.open(CONFIRM, REBUILD)) : null);
        m.register(ADMIN, "prune", (s, spec) -> act(s, spec, DroneCommand.PERM_PRUNE, "drone", "prune"));
        m.register(ADMIN, "reload", (s, spec) -> act(s, spec, IronroostCommand.RELOAD_PERMISSION, "reload"));

        registerGive(m);
        registerTurrets(m);
        registerDrones(m);

        Nav.register(m, PARDON, ADMIN);
        PlayerPicker.register(m, core.platform(), PARDON, (s, p) -> may(s, TP + "pardon"), (s, name) -> {
            run(s.viewer(), "turret", "pardon", name);
            s.redraw();
        });

        m.register(CONFIRM, "confirm", this::confirm);
        m.register(CONFIRM, "cancel", (s, spec) -> Nav.back(s, spec, ADMIN));
    }

    // ------------------------------------------------------------------ shared

    private Lang lang() {
        return turrets.lang();
    }

    /** Runs {@code /ars <args>} as the player. */
    private void run(Player p, String... args) {
        command.onCommand(p, null, "ars", args);
    }

    private static boolean may(MenuSession s, String permission) {
        return s.viewer().hasPermission(permission);
    }

    /** True if the player has the use of any button on the admin page. */
    private static boolean offered(Player p) {
        return !kinds(p).isEmpty() || anyDrone(p) || List.of(PERM_OTHERS, TP + "pardon", IronroostCommand.STATUS_PERMISSION,
                GunCommand.PERM_PACK, DroneCommand.PERM_PRUNE, IronroostCommand.RELOAD_PERMISSION).stream().anyMatch(p::hasPermission);
    }

    private static boolean anyDrone(Player p) {
        return List.of(DroneCommand.PERM_UNLOCK, DroneCommand.PERM_SETLEVEL, DroneCommand.PERM_GROUP).stream()
                .anyMatch(p::hasPermission);
    }

    /** A button that runs a command and draws the page again; hidden without the permission. */
    private Button act(MenuSession s, ButtonSpec spec, String permission, String... args) {
        return !may(s, permission) ? null : Button.of(s.icon(spec, null), c -> {
            run(c.player(), args);
            s.redraw();
        });
    }

    /** An icon that carries a status as its description. */
    private ItemStack lines(MenuSession s, ButtonSpec spec, List<Component> lines) {
        List<Component> shown = new ArrayList<>(lines.subList(0, Math.min(MOST_LINES, lines.size())).stream()
                .map(Lang::noItalic).toList());
        if (lines.size() > MOST_LINES) {
            shown.add(lang().item("menu.admin.more-lines", "count", lines.size() - MOST_LINES));
        }
        return s.icon(spec, null, null, shown);
    }

    private Button pack(MenuSession s, ButtonSpec spec) {
        if (!may(s, GunCommand.PERM_PACK)) {
            return null;
        }
        if (!core.guns().pack().settings().enabled()) {
            return Button.display(s.icon(spec, "off"));
        }
        return Button.of(lines(s, spec, gunCommand.packStatus()), c -> run(c.player(), "gun", "pack", "status"));
    }

    private Button confirm(MenuSession s, ButtonSpec spec) {
        if (REBUILD.equals(s.context())) {
            return Button.of(s.icon(spec, REBUILD), c -> {
                run(c.player(), "gun", "pack", "rebuild");
                s.back(ADMIN);
            });
        }
        Turret t = s.turret();
        if (t == null) {
            return null;
        }
        return Button.of(s.icon(spec, REMOVE, cards.describe(s.viewer(), t)), c -> {
            run(c.player(), "turret", "remove", t.id().toString());
            s.backTo(TURRETS);
        });
    }

    // ------------------------------------------------------------------ giving

    /** The kinds of thing the player may give, by the same permissions as /ars give. */
    private static List<String> kinds(Player p) {
        return IronroostCommand.GIVE_KINDS.stream().filter(k -> IronroostCommand.mayGive(p, k)
                || k.equals("drone") && p.hasPermission(DroneCommand.PERM_CONTROLLER)).toList();
    }

    private void registerGive(Menus m) {
        Nav.register(m, GIVE_PLAYER, ADMIN);
        PlayerPicker.register(m, core.platform(), GIVE_PLAYER, (s, p) -> !kinds(s.viewer()).isEmpty(), (s, name) -> {
            List<String> kinds = kinds(s.viewer());
            if (!kinds.isEmpty()) {
                s.open(GIVE, new Gift(name, kinds.getFirst(), 1, 1).toString());
            }
        });

        Nav.register(m, GIVE, GIVE_PLAYER);
        m.registerTitlePlayer(GIVE, c -> Gift.parse(c).player());
        for (String kind : IronroostCommand.GIVE_KINDS) {
            m.register(GIVE, "kind-" + kind, (s, spec) -> {
                Gift g = Gift.parse(s.context());
                return !kinds(s.viewer()).contains(kind) ? null : Button.of(s.icon(spec, g.kind().equals(kind) ? "on" : null),
                        c -> s.open(GIVE, new Gift(g.player(), kind, g.amount(), 1).toString()));
            });
        }
        m.registerList(GIVE, "entries", this::gifts);
        m.register(GIVE, "amount", (s, spec) -> {
            Gift g = Gift.parse(s.context());
            return g.kind().equals("drone") ? null : Button.of(s.icon(spec, null, "amount", g.amount()), c -> {
                int i = Math.floorMod(AMOUNTS.indexOf(g.amount()) + (c.right() ? -1 : 1), AMOUNTS.size());
                set(s, new Gift(g.player(), g.kind(), AMOUNTS.get(i), g.level()));
            });
        });
        m.register(GIVE, "level", (s, spec) -> {
            Gift g = Gift.parse(s.context());
            int max = turrets.types().all().stream().mapToInt(TurretType::maxLevel).max().orElse(1);
            return !g.kind().equals("turret") ? null : Button.of(s.icon(spec, null, "level", g.level(), "max_level", max),
                    c -> set(s, new Gift(g.player(), g.kind(), g.amount(),
                            Math.floorMod(g.level() - 1 + (c.right() ? -1 : 1), max) + 1)));
        });
        m.register(GIVE, "controller", (s, spec) -> {
            Gift g = Gift.parse(s.context());
            return !g.kind().equals("drone") || !may(s, DroneCommand.PERM_CONTROLLER) ? null
                    : Button.of(s.icon(spec, null, "player", g.player()), c -> run(c.player(), "drone", "controller", g.player()));
        });
    }

    /** The same page of the list with another setting. */
    private static void set(MenuSession s, Gift g) {
        s.redraw(g.toString());
    }

    private List<Button> gifts(MenuSession s, ButtonSpec spec) {
        Gift g = Gift.parse(s.context());
        List<Button> out = new ArrayList<>();
        if (!IronroostCommand.mayGive(s.viewer(), g.kind())) {
            return out;
        }
        String amount = Integer.toString(g.amount());
        switch (g.kind()) {
            case "gun" -> core.guns().registry().types().forEach(t -> out.add(gift(core.guns().menus().gunIcon(t,
                    core.guns().name(t), text(spec, null, g, 0), false), "give", g.player(), "gun", t.id(), amount)));
            case "turret" -> {
                for (TurretType t : turrets.types().all()) {
                    int level = Math.min(g.level(), t.maxLevel());
                    out.add(gift(s.menus().icons().gear(icon(s, t.block(), lang().typeName(t), text(spec, "level", g, level)),
                            "turret/" + t.id(), t.itemModel()),
                            "turret", "give", g.player(), t.id(), amount, Integer.toString(level)));
                }
            }
            case "ammo" -> {
                AmmoCatalog catalog = turrets.ammo().catalog();
                List<AmmoItem> items = new ArrayList<>(catalog.items().values());
                items.add(catalog.box());
                for (AmmoItem a : items) {
                    ItemStack icon = s.menus().icons().stack(a.material(), a.itemModel(), 1,
                                    Lang.noItalic(turrets.ammo().name(a, lang())), text(spec, null, g, 0), a.glow());
                    out.add(gift(a.custom() ? s.menus().icons().gear(icon, "ammo/" + a.id(), a.itemModel()) : icon,
                            "give", g.player(), "ammo", a.id(), amount));
                }
            }
            default -> {
                for (DroneType t : core.drones().types().values()) {
                    out.add(gift(droneIcon(t, text(spec, "drone", g, 0), false), "give", g.player(), "drone", t.id()));
                }
            }
        }
        return out;
    }

    private List<Component> text(ButtonSpec spec, String state, Gift g, int level) {
        return lang().itemList(spec.langKey() + (state == null ? "" : "." + state) + ".lore",
                "player", g.player(), "amount", g.amount(), "level", level);
    }

    private static ItemStack icon(MenuSession s, String material, Component name, List<Component> lore) {
        return s.menus().icons().icon(material, Lang.noItalic(name), lore, false);
    }

    private ItemStack droneIcon(DroneType t, List<Component> lore, boolean glow) {
        DroneType.Look look = t.look("default", 1);
        return core.platform().icons().drone(t.id(), look.headTexture(), look.headMaterial(),
                Lang.noItalic(core.drones().typeName(t)), lore, glow);
    }

    /** The page stays as it is after giving, so another click gives again. */
    private Button gift(ItemStack icon, String... args) {
        return Button.of(icon, c -> run(c.player(), args));
    }

    // ------------------------------------------------------------------ turrets

    private void registerTurrets(Menus m) {
        Nav.register(m, TURRETS, ADMIN);
        m.registerList(TURRETS, "entries", this::turretEntries);
        m.register(TURRETS, "owners", (s, spec) -> Nav.link(s, spec, OWNERS));
        Nav.register(m, OWNERS, TURRETS);
        m.registerList(OWNERS, "entries", this::ownerEntries);

        Nav.register(m, TURRET, TURRETS);
        m.register(TURRET, "info", (s, spec) -> Button.display(cards.icon(s, spec, s.turret())));
        m.register(TURRET, "open", (s, spec) -> turrets.service().mayManage(s.viewer(), s.turret()) ? change(s, spec, null,
                c -> s.open(Menus.MAIN, (String) null)) : null);
        m.register(TURRET, "tp", (s, spec) -> change(s, spec, "tp", c -> {
            turrets.menus().platformClose(c.player());
            run(c.player(), "turret", "tp", id(s));
        }));
        m.register(TURRET, "remove", (s, spec) -> change(s, spec, "remove", c -> s.open(CONFIRM, REMOVE)));
        m.register(TURRET, "level", this::level);
        m.register(TURRET, "ammo", this::ammo);
        m.register(TURRET, "health", this::health);
    }

    private static String id(MenuSession s) {
        return s.turret().id().toString();
    }

    private List<Button> turretEntries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        if (!may(s, PERM_OTHERS)) {
            return out;
        }
        UUID owner = s.context() == null ? null : UUID.fromString(s.context());
        for (Turret t : TurretCards.sorted(owner == null ? turrets.turrets().all() : turrets.turrets().ownedBy(owner), s.viewer())) {
            out.add(Button.of(cards.icon(s, spec, t), c -> s.open(TURRET, t, null)));
        }
        for (TurretSummary t : cards.elsewhere(s, TURRETS)) {
            if (owner == null || owner.equals(t.owner())) {
                out.add(Button.display(cards.icon(s, spec, t)));
            }
        }
        if (out.isEmpty()) {
            out.add(Button.display(s.icon(spec, "none")));
        }
        return out;
    }

    private List<Button> ownerEntries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        if (!may(s, PERM_OTHERS)) {
            return out;
        }
        Map<String, UUID> owners = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<UUID, Integer> counts = new java.util.HashMap<>();
        for (Turret t : turrets.turrets().all()) {
            owners.put(t.ownerName(), t.owner());
            counts.merge(t.owner(), 1, Integer::sum);
        }
        for (TurretSummary t : cards.elsewhere(s, OWNERS)) {
            owners.putIfAbsent(t.ownerName() == null ? "?" : t.ownerName(), t.owner());
            counts.merge(t.owner(), 1, Integer::sum);
        }
        Set<UUID> shown = new LinkedHashSet<>();
        owners.forEach((name, id) -> {
            if (shown.add(id)) { // a player who changed their name between two turrets is one owner
                out.add(Button.of(s.headIcon(spec, id, name, null, "player", name, "count", counts.get(id)),
                        c -> s.open(TURRETS, id.toString())));
            }
        });
        return out;
    }

    /** A button of the turret page: hidden without the command's permission, and back to the list if the turret is gone. */
    private Button change(MenuSession s, ButtonSpec spec, String sub, java.util.function.Consumer<MenuClick> onClick,
                          Object... placeholders) {
        if (sub != null && !may(s, TP + sub)) {
            return null;
        }
        return Button.of(s.icon(spec, null, placeholders), c -> {
            if (turrets.turrets().byId(s.turret().id()) == null) {
                lang().send(c.player(), "menu.turret-gone");
                s.backTo(TURRETS);
            } else {
                onClick.accept(c);
            }
        });
    }

    private void setTurret(MenuSession s, String sub, String value) {
        run(s.viewer(), "turret", sub, id(s), value);
        s.redraw();
    }

    private void askTurret(MenuSession s, String sub, String prompt, Object now) {
        PlayerPicker.ask(s, core.platform(), prompt, String.valueOf(now), value -> setTurret(s, sub, value));
    }

    private Button level(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = turrets.types().get(t.typeId());
        if (type == null || type.maxLevel() < 2) {
            return null;
        }
        return change(s, spec, "setlevel", c -> {
            if (c.shift()) {
                askTurret(s, "setlevel", "level", t.level());
                return;
            }
            int to = t.level() + (c.right() ? -1 : 1);
            if (to >= 1 && to <= type.maxLevel()) {
                setTurret(s, "setlevel", Integer.toString(to));
            }
        }, "level", t.level(), "max_level", type.maxLevel());
    }

    private Button ammo(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = turrets.types().get(t.typeId());
        if (type == null || !turrets.ammo().needsAmmo(type)) {
            return null;
        }
        long max = turrets.ammo().capacity(t, type);
        return change(s, spec, "setammo", c -> {
            if (c.shift()) {
                askTurret(s, "setammo", "rounds", t.ammo());
            } else {
                setTurret(s, "setammo", c.right() ? "0" : Long.toString(turrets.ammo().capacity(t, type)));
            }
        }, "ammo", turrets.ammo().isInfinite(t) ? lang().get("ammo.infinite") : t.ammo(), "max", max);
    }

    private Button health(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = turrets.types().get(t.typeId());
        if (type == null || !turrets.health().enabled(type)) {
            return null;
        }
        double now = Math.ceil(turrets.health().current(t, type) * 10) / 10;
        return change(s, spec, "sethealth", c -> {
            if (c.shift()) {
                askTurret(s, "sethealth", "health", tw.sunlittown.turrets.health.TurretHealth.fmt(now));
            } else {
                setTurret(s, "sethealth", "full");
            }
        }, "health", tw.sunlittown.turrets.health.TurretHealth.fmt(now),
                "max", tw.sunlittown.turrets.health.TurretHealth.fmt(turrets.health().max(t, type)));
    }

    // ------------------------------------------------------------------ drones

    private void registerDrones(Menus m) {
        Nav.register(m, DRONE_PLAYER, ADMIN);
        PlayerPicker.register(m, core.platform(), DRONE_PLAYER, (s, p) -> anyDrone(s.viewer()), (s, name) -> {
            var known = core.platform().knownPlayer(name);
            if (known == null) {
                lang().send(s.viewer(), "command.player-unknown", "player", name);
                s.redraw();
            } else {
                s.open(DRONES, known.name());
            }
        });

        Nav.register(m, DRONES, DRONE_PLAYER);
        m.registerTitlePlayer(DRONES, c -> c);
        m.registerList(DRONES, "entries", this::droneEntries);
        m.register(DRONES, "group", (s, spec) -> {
            PlayerDrones p = here(s.context());
            return !may(s, DroneCommand.PERM_GROUP) ? null
                    : Button.of(p == null ? s.icon(spec, "unknown") : s.icon(spec, null, "group", p.savedGroup(), "effective", p.group()),
                            c -> s.open(GROUPS, s.context()));
        });

        Nav.register(m, DRONE, DRONES);
        m.registerTitlePlayer(DRONE, c -> c.substring(0, c.indexOf('|')));
        m.register(DRONE, "info", (s, spec) -> Button.display(droneState(s, spec, player(s), type(s))));
        m.register(DRONE, "unlock", (s, spec) -> droneChange(s, spec, "unlock", DroneCommand.PERM_UNLOCK));
        m.register(DRONE, "lock", (s, spec) -> droneChange(s, spec, "lock", DroneCommand.PERM_UNLOCK));
        m.register(DRONE, "level", this::droneLevel);

        Nav.register(m, GROUPS, DRONES);
        m.registerTitlePlayer(GROUPS, c -> c);
        m.registerList(GROUPS, "entries", (s, spec) -> {
            List<Button> out = new ArrayList<>();
            if (may(s, DroneCommand.PERM_GROUP)) {
                Set<String> groups = new LinkedHashSet<>(List.of("default"));
                groups.addAll(core.drones().settings().players().permissionGroups());
                PlayerDrones p = here(s.context());
                for (String g : groups) {
                    out.add(Button.of(s.icon(spec, p != null && g.equals(p.savedGroup()) ? "on" : null, "group", g), c -> group(s, g)));
                }
            }
            return out;
        });
        m.register(GROUPS, "by-name", (s, spec) -> !may(s, DroneCommand.PERM_GROUP) ? null : Button.of(s.icon(spec, null),
                c -> PlayerPicker.ask(s, core.platform(), "group", "", g -> group(s, g))));
    }

    private void group(MenuSession s, String group) {
        run(s.viewer(), "drone", "group", s.context(), group);
        s.redraw();
    }

    private static String player(MenuSession s) {
        return s.context().substring(0, s.context().indexOf('|'));
    }

    private DroneType type(MenuSession s) {
        return core.drones().type(s.context().substring(s.context().indexOf('|') + 1));
    }

    /** The drones of a player who is on this server and loaded, or null: then only the database knows. */
    private PlayerDrones here(String name) {
        Player p = core.platform().player(name);
        PlayerDrones s = p == null ? null : core.drones().player(p.getUniqueId());
        return s == null || !s.ready() ? null : s;
    }

    private List<Button> droneEntries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        if (anyDrone(s.viewer())) {
            for (DroneType t : core.drones().types().values()) {
                out.add(Button.of(droneState(s, spec, s.context(), t), c -> s.open(DRONE, s.context() + "|" + t.id())));
            }
        }
        return out;
    }

    private ItemStack droneState(MenuSession s, ButtonSpec spec, String player, DroneType t) {
        if (t == null) {
            return s.icon(spec, "gone"); // the type was taken out of the files while the page was open
        }
        PlayerDrones p = here(player);
        Drone d = p == null ? null : p.drone(t.id());
        String state = p == null ? "unknown" : d != null && d.unlocked() ? "unlocked" : "locked";
        return droneIcon(t, lang().itemList(spec.langKey() + "." + state + ".lore", "level", d == null ? 1 : d.level(),
                "max_level", t.def().maxLevel(p == null ? "default" : p.group()),
                "upgrades", d == null ? 0 : core.drones().upgrades(p, d)[0], "max_upgrades", d == null ? 0 : core.drones().upgrades(p, d)[1]),
                spec.glow(state));
    }

    private Button droneChange(MenuSession s, ButtonSpec spec, String sub, String permission) {
        DroneType t = type(s);
        PlayerDrones p = here(player(s));
        Drone d = p == null || t == null ? null : p.drone(t.id());
        boolean unlocked = d != null && d.unlocked();
        // for a player who isn't here both are offered: the command says when there was nothing to change
        if (t == null || p != null && unlocked == sub.equals("unlock")) {
            return null;
        }
        return act(s, spec, permission, "drone", sub, player(s), t.id());
    }

    private Button droneLevel(MenuSession s, ButtonSpec spec) {
        DroneType t = type(s);
        if (t == null || !may(s, DroneCommand.PERM_SETLEVEL)) {
            return null;
        }
        PlayerDrones p = here(player(s));
        Drone d = p == null ? null : p.drone(t.id());
        if (p != null && d == null) {
            return null;
        }
        java.util.function.Consumer<String> set = level -> {
            run(s.viewer(), "drone", "setlevel", player(s), t.id(), level);
            s.redraw();
        };
        int max = t.def().maxLevel(p == null ? "default" : p.group());
        ItemStack icon = d == null ? s.icon(spec, "unknown", "max_level", max) : s.icon(spec, null, "level", d.level(), "max_level", max);
        return Button.of(icon, c -> {
            if (d == null || c.shift()) {
                PlayerPicker.ask(s, core.platform(), "level", d == null ? "" : Integer.toString(d.level()), set);
                return;
            }
            int to = d.level() + (c.right() ? -1 : 1);
            if (to >= 1 && to <= max) {
                set.accept(Integer.toString(to));
            }
        });
    }
}
