package tw.sunlittown.turrets.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.turrets.combat.HealingAttack;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.upgrade.Cost;
import tw.sunlittown.turrets.upgrade.UpgradeService;

import java.util.ArrayList;
import java.util.List;

/** The upgrade button on the main page, the upgrade page (now, next level, buy) and its confirmation. */
public final class UpgradeButtons {

    public static final String UPGRADE = "upgrade";
    public static final String CONFIRM = "upgrade-confirm";

    private final Menus menus;
    private final TurretService service;
    private final UpgradeService upgrades;
    private final AmmoService ammo;

    private UpgradeButtons(Menus menus, TurretService service, UpgradeService upgrades, AmmoService ammo) {
        this.menus = menus;
        this.service = service;
        this.upgrades = upgrades;
        this.ammo = ammo;
    }

    public static void registerAll(Menus menus, TurretService service, UpgradeService upgrades, AmmoService ammo) {
        UpgradeButtons u = new UpgradeButtons(menus, service, upgrades, ammo);
        menus.register(Menus.MAIN, "upgrade", u::link);
        menus.register(UPGRADE, "current", (s, spec) -> u.stats(s, spec, false));
        menus.register(UPGRADE, "next", (s, spec) -> u.stats(s, spec, true));
        menus.register(UPGRADE, "buy", u::buy);
        menus.register(UPGRADE, "back", (s, spec) -> Nav.back(s, spec, Menus.MAIN)); // "next" is the next level here
        menus.register(UPGRADE, "home", Nav::home);
        menus.register(CONFIRM, "confirm", u::confirm);
        menus.register(CONFIRM, "cancel", (s, spec) -> Nav.back(s, spec, UPGRADE));
    }

    private Button link(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = service.types().get(t.typeId());
        if (type == null || !upgrades.config().enabled()) {
            return null;
        }
        boolean max = t.level() >= type.maxLevel();
        ItemStack icon = s.icon(spec, max ? "max" : null, "level", t.level(), "max_level", type.maxLevel());
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (stillThere(s, c.player())) {
                    s.open(UPGRADE);
                }
            }
        };
    }

    /** The placeholders for a level's numbers; "next_…" ones for the level above (same numbers at the top). */
    private Object[] numbers(Turret t, TurretType type) {
        LevelStats now = type.stats(t.level());
        LevelStats next = type.stats(Math.min(type.maxLevel(), t.level() + 1));
        boolean usesAmmo = ammo.needsAmmo(type);
        List<Object> p = new ArrayList<>();
        add(p, "", now, t.level(), type, usesAmmo);
        add(p, "next_", next, Math.min(type.maxLevel(), t.level() + 1), type, usesAmmo);
        p.add("max_level");
        p.add(type.maxLevel());
        return p.toArray();
    }

    private void add(List<Object> p, String prefix, LevelStats st, int level, TurretType type, boolean usesAmmo) {
        LocalText none = LocalText.key("upgrade.none");
        p.addAll(List.of(prefix + "heal", DefaultButtons.number(HealingAttack.perSecond(st)),
                prefix + "radius", DefaultButtons.number(HealingAttack.radius(type, st))));
        double health = st.extra("health", 0);
        p.addAll(List.of(
                prefix + "level", level,
                prefix + "range", DefaultButtons.number(st.range()),
                prefix + "damage", DefaultButtons.number(st.damage()),
                prefix + "cooldown", DefaultButtons.number(st.cooldownTicks() / 20.0),
                prefix + "targets", st.maxTargets(),
                prefix + "accuracy", Math.round(st.accuracy() * 100),
                prefix + "health", health > 0 ? DefaultButtons.number(health) : none,
                prefix + "max_ammo", usesAmmo ? String.valueOf((long) st.extra("max-ammo", ammo.config().defaultCapacity())) : none));
    }

    private Button stats(MenuSession s, ButtonSpec spec, boolean next) {
        Turret t = s.turret();
        TurretType type = service.types().get(t.typeId());
        if (type == null) {
            return null;
        }
        if (next && t.level() >= type.maxLevel()) {
            return Button.display(s.icon(spec, "max", numbers(t, type)));
        }
        return Button.display(s.icon(spec, DefaultButtons.heals(type) ? "healing" : null, numbers(t, type)));
    }

    /** The lines that show the price of the next level. */
    private List<Component> priceLines(Player viewer, Lang lang, TurretType type, int nextLevel) {
        List<Component> lines = new ArrayList<>();
        UpgradeService.LevelCost cost = upgrades.costOf(type, nextLevel);
        if (upgrades.isFree(viewer)) {
            lines.add(lang.item("upgrade.cost-free-admin"));
        } else if (cost.parts().isEmpty()) {
            lines.add(lang.item("upgrade.cost-free"));
        } else {
            lines.add(lang.item("upgrade.cost-header"));
            for (Cost c : cost.parts()) {
                lines.addAll(c.describe(viewer, lang));
            }
        }
        return lines;
    }

    private Button buy(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = service.types().get(t.typeId());
        if (type == null) {
            return null;
        }
        if (t.level() >= type.maxLevel()) {
            return Button.display(s.icon(spec, "max", numbers(t, type)));
        }
        UpgradeService.Denial d = upgrades.check(s.viewer(), t);
        List<Component> extra = new ArrayList<>(priceLines(s.viewer(), s.lang(), type, t.level() + 1));
        if (d != null) {
            extra.add(Lang.noItalic(s.lang().get(d.langKey, "level", t.level(), "max_level", type.maxLevel())));
        }
        ItemStack icon = s.icon(spec, d == null ? null : "denied", null, extra, numbers(t, type));
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (!stillThere(s, c.player())) {
                    return;
                }
                if (upgrades.config().confirm() && upgrades.check(c.player(), t) == null) {
                    s.open(CONFIRM);
                    return;
                }
                buy(c.player(), t);
                s.open(UPGRADE);
            }
        };
    }

    private Button confirm(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = service.types().get(t.typeId());
        if (type == null || t.level() >= type.maxLevel()) {
            return null;
        }
        ItemStack icon = s.icon(spec, null, null, priceLines(s.viewer(), s.lang(), type, t.level() + 1), numbers(t, type));
        int from = t.level();
        UpgradeService.LevelCost shown = upgrades.costOf(type, from + 1);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (!stillThere(s, c.player())) {
                    return;
                }
                TurretType now = service.types().get(t.typeId());
                if (t.level() == from && now != null && upgrades.costOf(now, from + 1) != shown) {
                    menus.sounds().refused();
                    s.open(CONFIRM); // the files were read again since: show the price as it is now first
                    return;
                }
                if (t.level() == from) {
                    // only if nothing changed while this page was open, so one click never buys two levels
                    buy(c.player(), t);
                }
                s.back(UPGRADE);
            }
        };
    }

    private void buy(Player p, Turret t) {
        if (upgrades.upgrade(p, t)) {
            menus.sounds().own();
        } else {
            menus.sounds().refused();
        }
    }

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
}
