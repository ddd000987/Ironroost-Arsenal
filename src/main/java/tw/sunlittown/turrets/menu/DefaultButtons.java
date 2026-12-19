package tw.sunlittown.turrets.menu;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.List;
import java.util.Locale;

/**
 * The buttons that come with the plugin: the main page (info, options, remove, close), the options page
 * (on/off, the four target groups, priority, back) and the remove confirmation.
 */
public final class DefaultButtons {

    private final Menus menus;
    private final TurretService service;

    private DefaultButtons(Menus menus, TurretService service) {
        this.menus = menus;
        this.service = service;
    }

    public static void registerAll(Menus menus, TurretService service) {
        DefaultButtons d = new DefaultButtons(menus, service);
        menus.register(Menus.MAIN, "info", d::info);
        menus.register(Menus.MAIN, "options", (s, spec) -> link(s, spec, Menus.OPTIONS));
        menus.register(Menus.MAIN, "remove", d::remove);
        menus.register(Menus.MAIN, "close", d::close);
        menus.register(Menus.OPTIONS, "status", d::status);
        for (TargetCategory c : TargetCategory.values()) {
            menus.register(Menus.OPTIONS, "target-" + c.key(), (s, spec) -> d.target(s, spec, c));
        }
        menus.register(Menus.OPTIONS, "priority", d::priority);
        menus.register(Menus.OPTIONS, "back", (s, spec) -> link(s, spec, Menus.MAIN));
        menus.register(Menus.CONFIRM_REMOVE, "confirm", d::confirmRemove);
        menus.register(Menus.CONFIRM_REMOVE, "cancel", (s, spec) -> link(s, spec, Menus.MAIN));
    }

    /** A button that opens another page. */
    public static Button link(MenuSession s, ButtonSpec spec, String page) {
        ItemStack icon = s.icon(spec, null);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { s.open(page); }
        };
    }

    private Button info(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = service.types().get(t.typeId());
        if (type == null) {
            return Button.display(s.icon(spec, "unknown", "type", t.typeId(), "owner", t.ownerName(), "id", t.shortId()));
        }
        LevelStats st = type.stats(t.level());
        return Button.display(s.icon(spec, null,
                "type", s.lang().typeName(type),
                "owner", t.ownerName(),
                "id", t.shortId(),
                "level", t.level(),
                "max_level", type.maxLevel(),
                "world", t.pos().world(), "x", t.pos().x(), "y", t.pos().y(), "z", t.pos().z(),
                "range", number(st.range()),
                "damage", number(st.damage()),
                "cooldown", number(st.cooldownTicks() / 20.0),
                "targets", st.maxTargets(),
                "accuracy", Math.round(st.accuracy() * 100),
                "state", LocalText.key(t.settings().enabled() ? "state.on" : "state.off")));
    }

    private Button remove(MenuSession s, ButtonSpec spec) {
        ItemStack icon = s.icon(spec, null);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (!stillThere(s, c.player()) || !mayRemove(s, c.player())) {
                    return;
                }
                if (service.settings().confirmMenuRemove()) {
                    s.open(Menus.CONFIRM_REMOVE);
                } else {
                    doRemove(s, c.player());
                }
            }
        };
    }

    private Button confirmRemove(MenuSession s, ButtonSpec spec) {
        ItemStack icon = s.icon(spec, null);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (stillThere(s, c.player())) {
                    doRemove(s, c.player());
                }
            }
        };
    }

    /** Owners and admins may take a turret away; others who can open its menu only if the server allows it. */
    private boolean mayRemove(MenuSession s, Player p) {
        Turret t = s.turret();
        if (t.owner().equals(p.getUniqueId()) || service.isAdmin(p) || service.settings().trustedCanRemove()) {
            return true;
        }
        menus.lang().send(p, "remove.owner-only", "owner", t.ownerName());
        return false;
    }

    private void doRemove(MenuSession s, Player p) {
        if (!mayRemove(s, p)) {
            return;
        }
        menus.platformClose(p);
        if (service.pickUp(p, s.turret())) {
            menus.lang().send(p, "remove.picked-up", "id", s.turret().shortId());
        }
    }

    private Button close(MenuSession s, ButtonSpec spec) {
        ItemStack icon = s.icon(spec, null);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { menus.platformClose(c.player()); }
        };
    }

    private Button status(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        boolean on = t.settings().enabled();
        ItemStack icon = s.icon(spec, on ? "on" : "off", "state", LocalText.key(on ? "state.on" : "state.off"));
        return toggle(s, icon, "enabled", () -> t.settings().setEnabled(!t.settings().enabled()));
    }

    private Button target(MenuSession s, ButtonSpec spec, TargetCategory c) {
        Turret t = s.turret();
        boolean on = t.settings().targets(c);
        ItemStack icon = s.icon(spec, on ? "on" : "off", "state", LocalText.key(on ? "state.on" : "state.off"));
        return toggle(s, icon, c.key(), () -> t.settings().setTargets(c, !t.settings().targets(c)));
    }

    private Button priority(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = service.types().get(t.typeId());
        List<Priority> allowed = type == null ? List.of(Priority.values()) : type.allowedPriorities();
        ItemStack icon = s.icon(spec, null, "priority",
                LocalText.key("priority." + t.settings().priority().name().toLowerCase(Locale.ROOT)));
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (!stillThere(s, c.player()) || !mayEdit(s, c.player(), "priority")) {
                    return;
                }
                int i = allowed.indexOf(t.settings().priority());
                int next = Math.floorMod(i + (c.right() ? -1 : 1), allowed.size());
                t.settings().setPriority(allowed.get(next));
                service.turrets().markDirty();
                s.open(Menus.OPTIONS);
            }
        };
    }

    private Button toggle(MenuSession s, ItemStack icon, String option, Runnable flip) {
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (!stillThere(s, c.player()) || !mayEdit(s, c.player(), option)) {
                    return;
                }
                flip.run();
                service.turrets().markDirty();
                s.open(currentPage(c));
            }
        };
    }

    private static String currentPage(MenuClick c) {
        return c.view().page();
    }

    /** False (and closes the menu) if the turret was removed while the menu was open, or the player lost access. */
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

    private boolean mayEdit(MenuSession s, Player p, String option) {
        TurretType type = service.types().get(s.turret().typeId());
        if (service.isAdmin(p) || (type != null && type.canChange(option))) {
            return true;
        }
        menus.lang().send(p, "menu.locked");
        return false;
    }

    public static String number(double d) {
        if (d == Math.rint(d)) {
            return String.valueOf((long) d);
        }
        return String.format(Locale.ROOT, "%.2f", d).replaceAll("0+$", "").replaceAll("\\.$", "");
    }
}
