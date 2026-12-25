package tw.sunlittown.turrets.menu;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.combat.HealingAttack;
import tw.sunlittown.turrets.combat.Teamwork;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * The buttons that come with the plugin: a turret's page (info, on/off, the four target groups, priority, sharing out targets, remove) and
 * the remove confirmation.
 */
public final class DefaultButtons {

    private final Menus menus;
    private final TurretService service;

    private DefaultButtons(Menus menus, TurretService service) {
        this.menus = menus;
        this.service = service;
    }

    public static void registerAll(Menus menus, TurretService service, HealingAttack healing, BooleanSupplier towns) {
        DefaultButtons d = new DefaultButtons(menus, service);
        menus.register(Menus.MAIN, "info", d::info);
        menus.register(Menus.MAIN, "remove", d::remove);
        menus.register(Menus.MAIN, "close", Nav::close);
        Nav.register(menus, Menus.MAIN, null); // opened at the block there is no page to go back to
        menus.register(Menus.MAIN, "status", d::status);
        for (TargetCategory c : TargetCategory.values()) {
            menus.register(Menus.MAIN, "target-" + c.key(), (s, spec) -> d.target(s, spec, c));
        }
        menus.register(Menus.MAIN, "priority", d::priority);
        menus.register(Menus.MAIN, "split-targets", d::split);
        HealButtons.register(menus, Menus.MAIN, s -> {
            TurretType type = service.types().get(s.turret().typeId());
            return !heals(type) ? null : new HealButtons.Unit(healing.rules(type).targets(), s.turret().data(), o -> {
                if (!d.stillThere(s, s.viewer())) {
                    return false;
                }
                healing.rules(type).targets().flip(o, s.turret().data());
                service.turrets().markDirty();
                return true;
            });
        }, towns);
        menus.register(Menus.CONFIRM_REMOVE, "confirm", d::confirmRemove);
        menus.register(Menus.CONFIRM_REMOVE, "cancel", (s, spec) -> Nav.back(s, spec, Menus.MAIN));
    }

    /** True for turrets that heal friends: their page has other switches than those of the turrets that attack. */
    static boolean heals(TurretType type) {
        return type != null && HealingAttack.ID.equals(type.attack());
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
        return Button.display(s.icon(spec, heals(type) ? "healing" : null,
                "type", s.lang().typeName(type),
                "heal", number(HealingAttack.perSecond(st)),
                "radius", number(HealingAttack.radius(type, st)),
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
                "state", state(t)));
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
        menus.sounds().refused();
        menus.lang().send(p, "remove.owner-only", "owner", t.ownerName());
        return false;
    }

    private void doRemove(MenuSession s, Player p) {
        if (!mayRemove(s, p) || !service.isAdmin(p) && noPower(s.turret(), p)) {
            return;
        }
        menus.platformClose(p);
        if (service.pickUp(p, s.turret())) {
            menus.lang().send(p, "remove.picked-up", "id", s.turret().shortId());
        }
    }

    private Button status(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        boolean on = t.settings().enabled();
        ItemStack icon = s.icon(spec, on && !t.jammed() ? "on" : "off", "state", state(t));
        return toggle(s, icon, "enabled", () -> {
            if (!noPower(t, s.viewer())) {
                t.settings().setEnabled(!t.settings().enabled());
            }
        });
    }

    private LocalText state(Turret t) {
        int seconds = service.secondsWithoutPower.applyAsInt(t);
        return seconds > 0 ? LocalText.key("state.no-power", "seconds", seconds)
                : LocalText.key(t.settings().enabled() ? "state.on" : "state.off");
    }

    /** True (and tells the player) while a pulse keeps the turret shut down: nobody can turn it on or take it away then. */
    private boolean noPower(Turret t, Player p) {
        int seconds = service.secondsWithoutPower.applyAsInt(t);
        if (seconds > 0) {
            menus.sounds().refused();
            menus.lang().send(p, "outage.turret", "seconds", seconds);
        }
        return seconds > 0;
    }

    private Button target(MenuSession s, ButtonSpec spec, TargetCategory c) {
        Turret t = s.turret();
        if (heals(service.types().get(t.typeId()))) {
            return null;
        }
        boolean on = t.settings().targets(c);
        ItemStack icon = s.icon(spec, on ? "on" : "off", "state", LocalText.key(on ? "state.on" : "state.off"));
        return toggle(s, icon, c.key(), () -> t.settings().setTargets(c, !t.settings().targets(c)));
    }

    private Button priority(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = service.types().get(t.typeId());
        if (heals(type)) {
            return null;
        }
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
                s.redraw();
            }
        };
    }

    private Button split(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = service.types().get(t.typeId());
        if (type == null || heals(type)) {
            return null;
        }
        boolean on = Teamwork.on(t, type);
        ItemStack icon = s.icon(spec, on ? "on" : "off", "state", LocalText.key(on ? "state.on" : "state.off"));
        return toggle(s, icon, "split-targets", () -> Teamwork.set(t, !Teamwork.on(t, type)));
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
            menus.sounds().refused();
            menus.lang().send(p, "menu.turret-gone");
            return false;
        }
        if (!service.mayManage(p, s.turret())) {
            menus.platformClose(p);
            menus.sounds().refused();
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
        menus.sounds().refused();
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
