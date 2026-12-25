package tw.sunlittown.turrets.menu;

import tw.sunlittown.turrets.config.LocalText;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.type.TurretType;

import java.util.List;

/**
 * The ammo button (main menu) and the ammo page: how many rounds the turret holds, as a number and a bar. Ammo on the
 * cursor goes in with a click or a drag on the bar, and shift-clicking ammo in your own inventory puts that stack in;
 * it only adds to the number. Also a button to put in everything, one to take the infinite ammo box out again (or all
 * ammo, with {@code ammo.take-out}), and an infinite-ammo switch for admins.
 */
public final class AmmoButtons {

    public static final String AMMO = "ammo";

    private final Menus menus;
    private final TurretService service;
    private final AmmoService ammo;
    private final Platform platform;

    private AmmoButtons(Menus menus, TurretService service, AmmoService ammo, Platform platform) {
        this.menus = menus;
        this.service = service;
        this.ammo = ammo;
        this.platform = platform;
    }

    public static void registerAll(Menus menus, TurretService service, AmmoService ammo, Platform platform) {
        AmmoButtons a = new AmmoButtons(menus, service, ammo, platform);
        menus.register(Menus.MAIN, "ammo", a::link);
        menus.register(AMMO, "info", a::info);
        menus.register(AMMO, "infinite", a::infinite);
        menus.registerList(AMMO, "gauge", (s, spec) -> a.gauge(s.turret()).bar(s, spec));
        menus.registerBay(AMMO, "gauge", a::cursorClick);
        menus.registerTitleValues(AMMO, s -> a.gauge(s.turret()).placeholders());
        menus.register(AMMO, "deposit-all", a::depositAll);
        menus.register(AMMO, "withdraw-all", a::withdrawAll);
        Nav.register(menus, AMMO, Menus.MAIN);
        menus.registerInventoryClick(AMMO, a::inventoryClick);
    }

    private TurretType type(Turret t) {
        return service.types().get(t.typeId());
    }

    private AmmoGauge gauge(Turret t) {
        return new AmmoGauge(t.ammo(), ammo.capacity(t, type(t)), ammo.isInfinite(t));
    }

    private Button link(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = type(t);
        if (!ammo.needsAmmo(type)) {
            return null;
        }
        ItemStack icon = s.icon(spec, null, gauge(t).placeholders("per_shot", ammo.rules(type).roundsPerShot()));
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (stillThere(s, c.player())) {
                    s.open(AMMO);
                }
            }
        };
    }

    private Button info(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = type(t);
        return Button.display(s.icon(spec, ammo.isInfinite(t) ? "infinite" : null, null,
                AmmoGauge.kindLines(s.lang(), spec.langKey() + ".kind", ammo.accepted(type), ammo::name),
                gauge(t).placeholders("per_shot", ammo.rules(type).roundsPerShot())));
    }

    private Button infinite(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        if (!s.viewer().hasPermission(AmmoService.PERM_TOGGLE_INFINITE)) {
            return null;
        }
        boolean on = ammo.isSetInfinite(t);
        ItemStack icon = s.icon(spec, on ? "on" : "off", "state", LocalText.key(on ? "state.on" : "state.off"));
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (!stillThere(s, c.player()) || !c.player().hasPermission(AmmoService.PERM_TOGGLE_INFINITE)) {
                    return;
                }
                ammo.setInfinite(t, !ammo.isSetInfinite(t));
                s.open(AMMO);
            }
        };
    }

    private Button depositAll(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        if (!ammo.mayDeposit(s.viewer(), t)) {
            return null;
        }
        ItemStack icon = s.icon(spec, null);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (stillThere(s, c.player())) {
                    menus.sounds().answered(ammo.depositAll(c.player(), t) > 0);
                    s.open(AMMO);
                }
            }
        };
    }

    private Button withdrawAll(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        boolean all = ammo.config().takeOut();
        if (!ammo.mayWithdraw(s.viewer(), t) || !all && !t.ammoAccount().hasBox()) {
            return null;
        }
        ItemStack icon = s.icon(spec, all ? null : "box");
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (stillThere(s, c.player())) {
                    menus.sounds().answered(ammo.withdrawAll(c.player(), t) > 0);
                    s.open(AMMO);
                }
            }
        };
    }

    /** A click on the bar with ammo on the cursor: left puts the stack in, right one item. */
    private void cursorClick(MenuClick c) {
        Turret t = c.view().turret();
        if (t == null || !stillThere(t, c.player())) {
            return;
        }
        PlayerItems.Stack held = platform.inventories().slot(c.player(), PlayerItems.CURSOR);
        if (held != null) {
            put(c, t, PlayerItems.CURSOR, c.right() ? 1 : held.amount());
        }
    }

    /** Shift-clicking ammo in your own inventory puts that stack in. */
    private void inventoryClick(MenuClick c, int slot) {
        Turret t = c.view().turret();
        if (t == null || !ammo.config().clickInventoryToDeposit() || !stillThere(t, c.player())) {
            return;
        }
        PlayerItems.Stack stack = platform.inventories().slot(c.player(), slot);
        if (stack != null) {
            put(c, t, slot, stack.amount());
        }
    }

    /** Puts up to {@code max} items from an inventory slot or the cursor into the turret. */
    private void put(MenuClick c, Turret t, int source, int max) {
        Player p = c.player();
        TurretType type = type(t);
        AmmoItem a = ammo.needsAmmo(type) ? ammo.kindIn(p, source, type) : null;
        if (a == null) {
            menus.sounds().refused();
            menus.lang().send(p, "ammo.not-accepted");
            return;
        }
        int in = ammo.deposit(p, t, a, max, source);
        menus.sounds().answered(in > 0);
        if (in > 0 && in < max && !tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID.equals(a.id())
                && ammo.room(t, type, a) == 0) {
            menus.lang().send(p, "ammo.full", "max", ammo.capacity(t, type)); // only part of it fitted
        }
        menus.redraw(p, c.view());
    }

    private boolean stillThere(MenuSession s, Player p) {
        return stillThere(s.turret(), p);
    }

    private boolean stillThere(Turret t, Player p) {
        if (service.turrets().byId(t.id()) == null) {
            menus.platformClose(p);
            menus.sounds().refused();
            menus.lang().send(p, "menu.turret-gone");
            return false;
        }
        if (!service.mayManage(p, t)) {
            menus.platformClose(p);
            menus.sounds().refused();
            menus.lang().send(p, "menu.not-yours", "owner", t.ownerName());
            return false;
        }
        return true;
    }
}
