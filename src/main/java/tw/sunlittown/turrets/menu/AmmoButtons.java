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
 * The ammo button (main menu) and the ammo page, a bay that works like a chest: what the turret holds is shown as
 * stacks. Ammo on the cursor goes in with a click or a drag on the bay, shift-clicking ammo in your own inventory puts
 * that stack in, and clicking a stored stack takes it out (left: the stack, right: half, shift: all of that kind).
 * Also buttons to put in or take out everything, and an infinite-ammo switch for admins. The turret holds rounds, the
 * stacks are only icons.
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
        menus.register(Menus.OPTIONS, "ammo", a::link); // for menus.yml files that have it there
        menus.register(AMMO, "info", a::info);
        menus.register(AMMO, "infinite", a::infinite);
        menus.registerList(AMMO, "entries", a::stacks);
        menus.registerBay(AMMO, "entries", a::cursorClick);
        menus.register(AMMO, "deposit-all", a::depositAll);
        menus.register(AMMO, "withdraw-all", a::withdrawAll);
        menus.register(AMMO, "back", a::back);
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
        List<AmmoItem> shown = BayStacks.kinds(ammo.accepted(type), ammo.catalog().items().values());
        return Button.display(s.icon(spec, ammo.isInfinite(t) ? "infinite" : "bay", null,
                BayStacks.kindLines(s.lang(), spec.langKey() + ".kind", ammo.accepted(type), ammo::name),
                "total", total(t), "max", ammo.capacity(t, type), "per_shot", ammo.rules(type).roundsPerShot(),
                "loose", BayStacks.loose(t.ammo(), shown, a -> t.ammoAccount().get(a.id())),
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

    private List<Button> stacks(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = type(t);
        if (!ammo.needsAmmo(type)) {
            return List.of();
        }
        BayStacks stacks = new BayStacks(BayStacks.kinds(ammo.accepted(type), ammo.catalog().items().values()),
                a -> t.ammoAccount().get(a.id()), platform.inventories()::maxStack,
                (a, amount) -> stack(s, spec, a, amount));
        return t.ammoAccount().hasBox() ? BayStacks.after(stack(s, spec, ammo.catalog().box(), 1), stacks) : stacks;
    }

    private Button stack(MenuSession s, ButtonSpec spec, AmmoItem a, int amount) {
        Turret t = s.turret();
        boolean box = tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID.equals(a.id());
        ItemStack icon = s.stack(spec, box ? "box" : "stack", a, amount, "ammo", ammo.name(a), "rounds", a.rounds());
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (!stillThere(t, c.player())) {
                    return;
                }
                AmmoItem now = ammo.catalog().sellable(a.id());
                if (now != null) {
                    ammo.withdraw(c.player(), t, now, c.shift() ? Integer.MAX_VALUE : c.right() ? (amount + 1) / 2 : amount);
                }
                s.open(AMMO, s.pageIndex());
            }
        };
    }

    private Button back(MenuSession s, ButtonSpec spec) {
        ItemStack icon = s.icon(spec, "main");
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (stillThere(s.turret(), c.player())) {
                    s.open(Menus.MAIN);
                }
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

    /** A click on the bay with ammo on the cursor: left puts the stack in, right one item. */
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
            menus.lang().send(p, "ammo.not-accepted");
            return;
        }
        int in = ammo.deposit(p, t, a, max, source);
        if (in > 0 && in < max && !tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID.equals(a.id())
                && ammo.room(t, type, a) == 0) {
            menus.lang().send(p, "ammo.full", "max", ammo.capacity(t, type)); // only part of it fitted
        }
        menus.open(p, t, AMMO, c.view().pageIndex());
    }

    private boolean stillThere(MenuSession s, Player p) {
        return stillThere(s.turret(), p);
    }

    private boolean stillThere(Turret t, Player p) {
        if (service.turrets().byId(t.id()) == null) {
            menus.platformClose(p);
            menus.lang().send(p, "menu.turret-gone");
            return false;
        }
        if (!service.mayManage(p, t)) {
            menus.platformClose(p);
            menus.lang().send(p, "menu.not-yours", "owner", t.ownerName());
            return false;
        }
        return true;
    }
}
