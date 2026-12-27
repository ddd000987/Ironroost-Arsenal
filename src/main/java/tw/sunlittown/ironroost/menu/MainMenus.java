package tw.sunlittown.ironroost.menu;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.gun.GunsCore;
import tw.sunlittown.ironroost.shop.ShopMenus;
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
import tw.sunlittown.turrets.menu.TrustButtons;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * The pages about everything a player has at once: {@value #TURRETS} (their turrets and where they stand) and
 * {@value #SETTINGS} (settings of all their turrets together, the trusted list, the resource pack), and the
 * first page's buttons for them. One turret's own menu stays at its block.
 */
public final class MainMenus {

    public static final String TURRETS = "turrets";
    public static final String SETTINGS = "settings";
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
        m.register(TURRETS, "shop", (s, spec) -> ShopMenus.link(turrets.shopAccess(), s, spec, ShopMenus.Tab.TURRETS, null));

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
        m.register(SETTINGS, "trusted", (s, spec) -> TrustButtons.link(s, spec, turrets.trustEdits()));
        m.register(SETTINGS, "pack", this::pack);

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

    // ------------------------------------------------------------------ the resource pack

    /**
     * Whether the player has the weapons' pack; where they install it themselves, a click changes what they
     * said; where the server sends it, a click switches it off for a pack of their own, or on again.
     * Who uses the pack in the companion mod is told where to change it.
     */
    private Button pack(MenuSession s, ButtonSpec spec) {
        var pack = core.guns().pack();
        Player viewer = s.viewer();
        if (!pack.settings().enabled() || !viewer.hasPermission(GunsCore.PERM_USE)) {
            return null;
        }
        if (pack.usesModPack(viewer.getUniqueId())) {
            return Button.display(s.icon(spec, "mod"));
        }
        if (pack.maySwitchOff(viewer.getUniqueId())) {
            boolean used = !pack.ownPack(viewer.getUniqueId());
            return Button.of(s.icon(spec, used ? "server-on" : "server-off", "state",
                    lang().get(pack.state(viewer.getUniqueId()).langKey())), c -> {
                pack.useServerPack(c.player(), !used);
                s.redraw();
            });
        }
        if (!pack.playersChoose()) {
            return Button.display(s.icon(spec, "sent", "state", lang().get(pack.state(viewer.getUniqueId()).langKey())));
        }
        boolean on = pack.usesPackSounds(viewer.getUniqueId());
        return Button.of(s.icon(spec, on ? "on" : "off"), c -> {
            pack.answered(c.player(), !on);
            s.redraw();
        });
    }
}
