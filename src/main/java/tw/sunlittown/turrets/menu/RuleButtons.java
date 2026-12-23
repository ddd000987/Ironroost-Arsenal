package tw.sunlittown.turrets.menu;

import tw.sunlittown.turrets.config.LocalText;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.rule.Peacekeeping;
import tw.sunlittown.turrets.rule.RuleBook;
import tw.sunlittown.turrets.rule.TrustedList;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The peacekeeping switch, and the trusted list pages (who is on it, and adding online players). */
public final class RuleButtons {

    public static final String TRUSTED = "trusted";
    public static final String TRUSTED_ADD = "trusted-add";

    private final Menus menus;
    private final TurretService service;
    private final RuleBook rules;
    private final Platform platform;

    private RuleButtons(Menus menus, TurretService service, RuleBook rules, Platform platform) {
        this.menus = menus;
        this.service = service;
        this.rules = rules;
        this.platform = platform;
    }

    public static void registerAll(Menus menus, TurretService service, RuleBook rules, Platform platform) {
        RuleButtons r = new RuleButtons(menus, service, rules, platform);
        menus.register(Menus.OPTIONS, "peacekeeping", r::peacekeeping);
        menus.register(Menus.OPTIONS, "trusted", r::trustedLink);
        menus.registerList(TRUSTED, "entries", r::trustedEntries);
        menus.register(TRUSTED, "info", r::trustedInfo);
        menus.register(TRUSTED, "add", (s, spec) -> r.trustedEnabled() ? DefaultButtons.link(s, spec, TRUSTED_ADD) : null);
        menus.register(TRUSTED, "back", (s, spec) -> DefaultButtons.link(s, spec, Menus.OPTIONS));
        menus.registerList(TRUSTED_ADD, "entries", r::addEntries);
        menus.register(TRUSTED_ADD, "by-name", r::addByName);
        menus.register(TRUSTED_ADD, "back", (s, spec) -> DefaultButtons.link(s, spec, TRUSTED));
        for (String page : List.of(TRUSTED, TRUSTED_ADD)) {
            menus.register(page, "prev", (s, spec) -> pageButton(s, spec, page, -1));
            menus.register(page, "next", (s, spec) -> pageButton(s, spec, page, 1));
        }
    }

    /** "Previous page" / "next page": hidden when there is no such page. */
    static Button pageButton(MenuSession s, ButtonSpec spec, String page, int step) {
        int target = s.pageIndex() + step;
        if (target < 0 || target >= s.pages()) {
            return null;
        }
        ItemStack icon = s.icon(spec, null, "page", target + 1, "pages", s.pages());
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { s.open(page, target); }
        };
    }

    private boolean trustedEnabled() {
        return rules.config().trusted().enabled();
    }

    // ------------------------------------------------------------------ peacekeeping

    private Button peacekeeping(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        Peacekeeping pk = rules.rules(t.typeId()).peacekeeping();
        if (!pk.enabled()) {
            return null;
        }
        boolean on = rules.isPeacekeeping(t);
        ItemStack icon = s.icon(spec, on ? "on" : "off",
                "state", LocalText.key(on ? "state.on" : "state.off"),
                "seconds", pk.aggressionSeconds());
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (!stillThere(s, c.player())) {
                    return;
                }
                if (!service.isAdmin(c.player()) && !pk.playerCanToggle()) {
                    menus.lang().send(c.player(), "menu.locked");
                    return;
                }
                rules.setPeacekeeping(t, !rules.isPeacekeeping(t));
                s.open(c.view().page());
            }
        };
    }

    // ------------------------------------------------------------------ trusted list

    private Button trustedLink(MenuSession s, ButtonSpec spec) {
        if (!trustedEnabled()) {
            return null;
        }
        ItemStack icon = s.icon(spec, null, "count", TrustedList.size(s.turret()), "max", rules.config().trusted().maxEntries());
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { s.open(TRUSTED); }
        };
    }

    private Button trustedInfo(MenuSession s, ButtonSpec spec) {
        return Button.display(s.icon(spec, null, "count", TrustedList.size(s.turret()),
                "max", rules.config().trusted().maxEntries(), "page", s.pageIndex() + 1, "pages", s.pages()));
    }

    private List<Button> trustedEntries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        if (!trustedEnabled()) {
            return out;
        }
        Turret t = s.turret();
        for (Map.Entry<UUID, String> e : TrustedList.of(t).entrySet()) {
            UUID id = e.getKey();
            String name = e.getValue();
            boolean online = platform.player(id) != null;
            ItemStack icon = s.headIcon(spec, id, name, null, "player", name,
                    "online", LocalText.key(online ? "trusted.online" : "trusted.offline"));
            out.add(new Button() {
                public ItemStack icon() { return icon; }
                public void click(MenuClick c) {
                    if (!stillThere(s, c.player()) || !mayEditTrusted(c.player(), t)) {
                        return;
                    }
                    if (TrustedList.remove(t, id)) {
                        service.turrets().markDirty();
                        menus.lang().send(c.player(), "trusted.removed", "player", name);
                    }
                    s.open(TRUSTED, s.pageIndex());
                }
            });
        }
        return out;
    }

    private List<Button> addEntries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        if (!trustedEnabled()) {
            return out;
        }
        Turret t = s.turret();
        List<Player> candidates = new ArrayList<>();
        for (Player p : platform.onlinePlayers()) {
            if (!p.getUniqueId().equals(t.owner()) && !TrustedList.contains(t, p.getUniqueId())) {
                candidates.add(p);
            }
        }
        candidates.sort(Comparator.comparing(p -> p.getName().toLowerCase(java.util.Locale.ROOT)));
        for (Player p : candidates) {
            UUID id = p.getUniqueId();
            String name = p.getName();
            ItemStack icon = s.headIcon(spec, id, name, null, "player", name);
            out.add(new Button() {
                public ItemStack icon() { return icon; }
                public void click(MenuClick c) {
                    if (!stillThere(s, c.player()) || !mayEditTrusted(c.player(), t)) {
                        return;
                    }
                    if (addTrusted(c.player(), t, id, name)) {
                        s.open(TRUSTED_ADD, s.pageIndex());
                    }
                }
            });
        }
        return out;
    }

    /** Adds someone who isn't online, by the name typed. */
    private Button addByName(MenuSession s, ButtonSpec spec) {
        if (!trustedEnabled()) {
            return null;
        }
        return Button.of(s.icon(spec, null), c -> PlayerPicker.ask(s, platform, "player", "", name -> {
            if (!stillThere(s, s.viewer()) || !mayEditTrusted(s.viewer(), s.turret())) {
                return;
            }
            Platform.KnownPlayer who = platform.knownPlayer(name);
            if (who == null) {
                menus.lang().send(s.viewer(), "command.player-unknown", "player", name);
            } else {
                addTrusted(s.viewer(), s.turret(), who.id(), who.name());
            }
            s.redraw();
        }));
    }

    /** Adds a player to a turret's trusted list, telling the player who asked. Shared with the command. */
    public static boolean addTrusted(Menus menus, TurretService service, RuleBook rules, Player by, Turret t,
                                     UUID id, String name) {
        if (id.equals(t.owner())) {
            menus.lang().send(by, "trusted.is-owner");
            return false;
        }
        if (TrustedList.contains(t, id)) {
            menus.lang().send(by, "trusted.already", "player", name);
            return false;
        }
        int max = rules.config().trusted().maxEntries();
        if (TrustedList.size(t) >= max) {
            menus.lang().send(by, "trusted.full", "max", max);
            return false;
        }
        TrustedList.add(t, id, name);
        service.turrets().markDirty();
        menus.lang().send(by, "trusted.added", "player", name);
        return true;
    }

    private boolean addTrusted(Player by, Turret t, UUID id, String name) {
        return addTrusted(menus, service, rules, by, t, id, name);
    }

    /** The owner and admins may always change the list; trusted players only if the server allows it. */
    public static boolean mayEditTrusted(TurretService service, RuleBook rules, Player p, Turret t) {
        if (t.owner().equals(p.getUniqueId()) || service.isAdmin(p)) {
            return true;
        }
        return rules.config().trusted().canEditList() && service.mayManage(p, t);
    }

    private boolean mayEditTrusted(Player p, Turret t) {
        if (mayEditTrusted(service, rules, p, t)) {
            return true;
        }
        menus.lang().send(p, "trusted.no-edit");
        return false;
    }

    private boolean stillThere(MenuSession s, Player p) {
        if (service.turrets().byId(s.turret().id()) == null) {
            menus.platformClose(p);
            menus.lang().send(p, "menu.turret-gone");
            return false;
        }
        if (!service.mayManage(p, s.turret())) {
            menus.platformClose(p);
            menus.lang().send(p, "menu.not-yours", "owner", s.turret().ownerName());
            return false;
        }
        return true;
    }
}
