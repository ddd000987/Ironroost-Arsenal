package tw.sunlittown.turrets.menu;

import tw.sunlittown.turrets.config.LocalText;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.ammo.AmmoItem;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.ammo.AmmoStock;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.List;

/**
 * The ammo button on the options page and the ammo page: one entry per ammo kind the turret takes
 * (left click puts a stack in, shift + left all of that kind, right click takes a stack out, shift + right
 * all of it), buttons to put in or take out everything, and an infinite-ammo switch for admins. Clicking
 * ammo in your own inventory while the page is open puts that stack in.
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
        menus.register(Menus.OPTIONS, "ammo", a::link);
        menus.register(AMMO, "info", a::info);
        menus.register(AMMO, "infinite", a::infinite);
        menus.registerList(AMMO, "entries", a::entries);
        menus.register(AMMO, "deposit-all", a::depositAll);
        menus.register(AMMO, "withdraw-all", a::withdrawAll);
        menus.register(AMMO, "back", (s, spec) -> DefaultButtons.link(s, spec, Menus.OPTIONS));
        menus.register(AMMO, "prev", (s, spec) -> RuleButtons.pageButton(s, spec, AMMO, -1));
        menus.register(AMMO, "next", (s, spec) -> RuleButtons.pageButton(s, spec, AMMO, 1));
        menus.registerInventoryClick(AMMO, a::inventoryClick);
    }

    private TurretType type(Turret t) {
        return service.types().get(t.typeId());
    }

    private Object total(Turret t) {
        return ammo.isInfinite(t) ? LocalText.key("ammo.infinite") : String.valueOf(t.ammo());
    }

    private Button link(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = type(t);
        if (!ammo.needsAmmo(type)) {
            return null;
        }
        ItemStack icon = s.icon(spec, null, "total", total(t), "max", ammo.capacity(t, type),
                "per_shot", ammo.rules(type).roundsPerShot());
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
        return Button.display(s.icon(spec, ammo.isInfinite(t) ? "infinite" : null, "total", total(t),
                "max", ammo.capacity(t, type), "per_shot", ammo.rules(type).roundsPerShot(),
                "page", s.pageIndex() + 1, "pages", s.pages()));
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
                s.open(AMMO, s.pageIndex());
            }
        };
    }

    private List<Button> entries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        Turret t = s.turret();
        TurretType type = type(t);
        if (!ammo.needsAmmo(type)) {
            return out;
        }
        AmmoStock stock = AmmoStock.of(t);
        PlayerItems inv = platform.inventories();
        for (AmmoItem a : ammo.accepted(type)) {
            long stored = stock.get(a.id());
            int carried = inv.count(s.viewer(), PlayerItems.ItemMatch.of(a));
            ItemStack icon = s.icon(spec, null, a.material(), List.of(),
                    "ammo", ammo.name(a), "rounds", a.rounds(), "stored", stored, "stored_items", stored / a.rounds(),
                    "carried", carried);
            out.add(new Button() {
                public ItemStack icon() { return icon; }
                public void click(MenuClick c) {
                    if (!stillThere(s, c.player())) {
                        return;
                    }
                    int stack = Math.max(1, inv.maxStack(a.material()));
                    if (c.right()) {
                        ammo.withdraw(c.player(), t, a, c.shift() ? Integer.MAX_VALUE : stack);
                    } else {
                        ammo.deposit(c.player(), t, a, c.shift() ? Integer.MAX_VALUE : stack, -1);
                    }
                    s.open(AMMO, s.pageIndex());
                }
            });
        }
        return out;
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
                    ammo.depositAll(c.player(), t);
                    s.open(AMMO, s.pageIndex());
                }
            }
        };
    }

    private Button withdrawAll(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        if (!ammo.mayWithdraw(s.viewer(), t)) {
            return null;
        }
        ItemStack icon = s.icon(spec, null);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (stillThere(s, c.player())) {
                    ammo.withdrawAll(c.player(), t);
                    s.open(AMMO, s.pageIndex());
                }
            }
        };
    }

    /** Clicking ammo in your own inventory: left = the whole stack, right = one item. */
    private void inventoryClick(MenuClick c, int slot) {
        Turret t = c.view().turret();
        Player p = c.player();
        if (t == null || !ammo.config().clickInventoryToDeposit()) {
            return;
        }
        if (service.turrets().byId(t.id()) == null) {
            menus.platformClose(p);
            menus.lang().send(p, "menu.turret-gone");
            return;
        }
        if (!service.mayManage(p, t)) {
            menus.platformClose(p);
            return;
        }
        TurretType type = type(t);
        PlayerItems.Stack stack = platform.inventories().slot(p, slot);
        if (stack == null) {
            return;
        }
        AmmoItem a = ammo.needsAmmo(type) ? ammo.kindIn(p, slot, type) : null;
        if (a == null) {
            menus.lang().send(p, "ammo.not-accepted");
            return;
        }
        ammo.deposit(p, t, a, c.right() ? 1 : stack.amount(), slot);
        menus.open(p, t, AMMO, c.view().pageIndex());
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
