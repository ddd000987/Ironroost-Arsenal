package tw.sunlittown.ironroost.menu;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.drone.DroneMenus;
import tw.sunlittown.ironroost.drone.DronesCore;
import tw.sunlittown.ironroost.gun.GunsCore;
import tw.sunlittown.ironroost.store.UnitRepository.TurretSummary;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.ButtonSpec;
import tw.sunlittown.turrets.menu.MenuSession;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.menu.Nav;
import tw.sunlittown.turrets.menu.PlayerPicker;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.rule.TrustedList;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * The pages about everything a player has at once: {@value #TURRETS} (their turrets and where they stand) and
 * {@value #SETTINGS} (settings of all their turrets together, trusted players and friends, the resource pack), and the
 * first page's buttons for them. One turret's own menu stays at its block.
 */
public final class MainMenus {

    public static final String TURRETS = "turrets";
    public static final String SETTINGS = "settings";
    /** Players trusted by the player's turrets. */
    public static final String TRUST = "trust-all";
    public static final String TRUST_ADD = "trust-all-add";
    static final String PERM_LIST = "ironroost.arsenal.turret.command.list";

    private final IronroostCore core;
    private final TurretsCore turrets;
    private final TurretCards cards;
    private final AdminMenus admin;
    private boolean registered;

    public MainMenus(IronroostCore core) {
        this.core = core;
        this.turrets = core.turrets();
        this.cards = new TurretCards(turrets);
        this.admin = new AdminMenus(core, cards);
    }

    /** Puts the buttons into the menu system (once). */
    public void register() {
        if (registered) {
            return;
        }
        registered = true;
        Menus m = turrets.menus();
        m.register(Menus.HOME, "turrets", (s, spec) -> s.viewer().hasPermission(PERM_LIST) ? Nav.link(s, spec, TURRETS) : null);
        m.register(Menus.HOME, "settings", (s, spec) -> Nav.link(s, spec, SETTINGS));

        Nav.register(m, TURRETS, Menus.HOME);
        m.registerList(TURRETS, "entries", this::turretEntries);
        m.register(TURRETS, "shop", (s, spec) -> Nav.link(s, spec, tw.sunlittown.ironroost.shop.ShopMenus.TURRETS));

        Nav.register(m, SETTINGS, Menus.HOME);
        m.register(SETTINGS, "all-status", (s, spec) -> all(s, spec, (t, type, isAdmin) -> isAdmin || type.canChange("enabled"),
                t -> t.settings().enabled(), (t, on) -> t.settings().setEnabled(on)));
        for (TargetCategory c : TargetCategory.values()) {
            m.register(SETTINGS, "all-target-" + c.key(), (s, spec) -> all(s, spec, (t, type, isAdmin) -> isAdmin || type.canChange(c),
                    t -> t.settings().targets(c), (t, on) -> t.settings().setTargets(c, on)));
        }
        var rules = turrets.rules();
        m.register(SETTINGS, "all-peacekeeping", (s, spec) -> all(s, spec,
                (t, type, isAdmin) -> rules.rules(type.id()).peacekeeping().enabled()
                        && (isAdmin || rules.rules(type.id()).peacekeeping().playerCanToggle()), rules::isPeacekeeping, rules::setPeacekeeping));
        m.register(SETTINGS, "trust", (s, spec) -> trusting() ? Nav.link(s, spec, TRUST) : null);
        m.register(SETTINGS, "friends", (s, spec) -> s.viewer().hasPermission(DronesCore.PERM_USE)
                ? Nav.link(s, spec, DroneMenus.FRIENDS) : null);
        m.register(SETTINGS, "pack", this::pack);

        Nav.register(m, TRUST, SETTINGS);
        m.registerList(TRUST, "entries", this::trustedEntries);
        m.register(TRUST, "info", (s, spec) -> Button.display(s.icon(spec, null)));
        m.register(TRUST, "add", (s, spec) -> trusting() ? Nav.link(s, spec, TRUST_ADD) : null);
        Nav.register(m, TRUST_ADD, TRUST);
        PlayerPicker.register(m, core.platform(), TRUST_ADD, (s, p) -> trusting() && !p.equals(s.viewer())
                && mine(s.viewer()).stream().anyMatch(t -> !TrustedList.contains(t, p.getUniqueId())), this::trustEverywhere);
        admin.register();
    }

    TurretCards cards() {
        return cards;
    }

    private Lang lang() {
        return turrets.lang();
    }

    /** The player's turrets on this server that they may still use. */
    private List<Turret> mine(Player p) {
        TurretService service = turrets.service();
        return turrets.turrets().ownedBy(p.getUniqueId()).stream().filter(t -> service.mayManage(p, t)).toList();
    }

    // ------------------------------------------------------------------ the player's turrets

    private List<Button> turretEntries(MenuSession s, ButtonSpec spec) {
        Player viewer = s.viewer();
        List<Button> out = new ArrayList<>();
        if (!viewer.hasPermission(PERM_LIST)) {
            return out;
        }
        for (Turret t : TurretCards.sorted(turrets.turrets().ownedBy(viewer.getUniqueId()), viewer)) {
            // the place in the chat stays readable after the menu is closed
            out.add(Button.of(cards.icon(s, spec, t), c -> lang().send(c.player(),
                    TurretCards.near(c.player(), t) ? "turret-list.where-near" : "turret-list.where", cards.describe(c.player(), t))));
        }
        for (TurretSummary t : cards.elsewhere(s, TURRETS)) {
            if (t.owner().equals(viewer.getUniqueId())) {
                out.add(Button.of(cards.icon(s, spec, t),
                        c -> lang().send(c.player(), "turret-list.where-elsewhere", cards.describe(t))));
            }
        }
        if (out.isEmpty()) {
            out.add(Button.display(s.icon(spec, "none")));
        }
        return out;
    }

    // ------------------------------------------------------------------ settings of every turret

    @FunctionalInterface
    private interface Allowed {
        boolean may(Turret t, TurretType type, boolean isAdmin);
    }

    /**
     * A switch for all the player's turrets here: off when every one is on, else on. Turrets whose type doesn't let
     * players change it are left as they are, as in their own menu.
     */
    private Button all(MenuSession s, ButtonSpec spec, Allowed allowed, Predicate<Turret> isOn, BiConsumer<Turret, Boolean> set) {
        List<Turret> now = changeable(s.viewer(), allowed);
        long on = now.stream().filter(isOn).count();
        String state = now.isEmpty() ? "none" : on == now.size() ? "on" : on == 0 ? "off" : "mixed";
        var icon = s.icon(spec, state, "state", LocalText.key("settings.state." + state), "on", on, "count", now.size());
        return Button.of(icon, c -> {
            List<Turret> list = changeable(c.player(), allowed);
            if (list.isEmpty()) {
                lang().send(c.player(), "settings.no-turrets");
            } else {
                boolean to = !list.stream().allMatch(isOn);
                list.forEach(t -> set.accept(t, to));
                turrets.turrets().markDirty();
                lang().send(c.player(), "settings.all-done", "count", list.size(), "state", LocalText.key(to ? "state.on" : "state.off"));
            }
            s.redraw();
        });
    }

    private List<Turret> changeable(Player p, Allowed allowed) {
        boolean isAdmin = turrets.service().isAdmin(p);
        return mine(p).stream().filter(t -> {
            TurretType type = turrets.types().get(t.typeId());
            return type != null && allowed.may(t, type, isAdmin);
        }).toList();
    }

    // ------------------------------------------------------------------ trusted by every turret

    private boolean trusting() {
        return turrets.rules().config().trusted().enabled();
    }

    private List<Button> trustedEntries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        if (!trusting()) {
            return out;
        }
        List<Turret> mine = mine(s.viewer());
        Map<UUID, String> names = new LinkedHashMap<>();
        Map<UUID, Integer> counts = new LinkedHashMap<>();
        for (Turret t : mine) {
            TrustedList.of(t).forEach((id, name) -> {
                names.put(id, name);
                counts.merge(id, 1, Integer::sum);
            });
        }
        names.forEach((id, name) -> out.add(Button.of(s.headIcon(spec, id, name, null, "player", name,
                "on", counts.get(id), "count", mine.size()), c -> {
            long removed = mine(c.player()).stream().filter(t -> TrustedList.remove(t, id)).count();
            if (removed > 0) {
                turrets.turrets().markDirty();
                lang().send(c.player(), "settings.untrusted", "player", name, "count", removed);
            }
            s.redraw();
        })));
        if (out.isEmpty()) {
            out.add(Button.display(s.icon(spec, "none")));
        }
        return out;
    }

    private void trustEverywhere(MenuSession s, String typed) {
        Player p = s.viewer();
        Platform.KnownPlayer who = core.platform().knownPlayer(typed);
        List<Turret> mine = mine(p);
        if (!trusting()) {
            lang().send(p, "trusted.disabled");
        } else if (who == null) {
            lang().send(p, "command.player-unknown", "player", typed);
        } else if (who.id().equals(p.getUniqueId())) {
            lang().send(p, "trusted.is-owner");
        } else if (mine.isEmpty()) {
            lang().send(p, "settings.no-turrets");
        } else {
            int max = turrets.rules().config().trusted().maxEntries();
            int added = 0;
            int full = 0;
            for (Turret t : mine) {
                if (TrustedList.contains(t, who.id())) {
                    continue;
                }
                if (TrustedList.size(t) >= max) {
                    full++;
                } else {
                    TrustedList.add(t, who.id(), who.name());
                    added++;
                }
            }
            if (added > 0) {
                turrets.turrets().markDirty();
                lang().send(p, "settings.trusted", "player", who.name(), "count", added);
            } else if (full == 0) {
                lang().send(p, "trusted.already", "player", who.name());
            }
            if (full > 0) {
                lang().send(p, "settings.trusted-full", "count", full, "max", max);
            }
        }
        s.redraw();
    }

    // ------------------------------------------------------------------ the resource pack

    /** Says whether the player's guns show their models; where players load the pack themselves, a click tells so. */
    private Button pack(MenuSession s, ButtonSpec spec) {
        var pack = core.guns().pack();
        Player viewer = s.viewer();
        if (!pack.settings().enabled() || !viewer.hasPermission(GunsCore.PERM_USE)) {
            return null;
        }
        if (!pack.manualAllowed()) {
            return Button.display(s.icon(spec, "sent", "state", lang().get(pack.state(viewer.getUniqueId()).langKey())));
        }
        Boolean told = pack.manualLoaded(viewer.getUniqueId());
        boolean on = told == null ? pack.settings().assumeLoaded() : told;
        return Button.of(s.icon(spec, on ? "on" : "off"), c -> {
            pack.setManualLoaded(c.player().getUniqueId(), !on);
            lang().send(c.player(), on ? "gun.pack.manual.off" : "gun.pack.manual.on");
            s.redraw();
        });
    }
}
