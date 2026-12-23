package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.ButtonSpec;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuSession;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.money.RepairService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The gun and ammo tabs of the shop (plan 7.2), built by the same menu system as the turret and drone menus and laid
 * out in menus.yml: {@value #GUNS} (the guns for sale, and a button that repairs the gun in hand) and {@value #AMMO}
 * (the ammo kinds for sale). A gun is shown as the gun itself (its base item and its model in
 * the resource pack), so players with the pack see the gun's model and players without it see the base item, which
 * differs for every bundled gun. The icons carry no gun data: they are never guns. Every click goes through
 * {@link GunShop} or {@link GunRepair}, which check everything again, and the page is drawn again after it.
 */
public final class GunMenus {

    public static final String GUNS = "gun-shop";
    public static final String AMMO = "ammo-shop";
    /** The first page of /ir (the drone part's page). */
    public static final String HOME = "home";

    private final GunsCore core;
    private boolean registered;

    GunMenus(GunsCore core) {
        this.core = core;
    }

    private Menus menus() {
        return core.turrets().menus();
    }

    private Lang lang() {
        return core.lang();
    }

    /** Puts the gun shop buttons into the menu system (once). */
    public void register() {
        if (registered) {
            return;
        }
        registered = true;
        Menus m = menus();
        m.register(HOME, "guns", (s, spec) -> core.settings().enabled() ? link(s, spec, GUNS) : null);

        m.registerList(GUNS, "entries", this::gunEntries);
        m.register(GUNS, "ammo", (s, spec) -> link(s, spec, AMMO));
        m.register(GUNS, "repair", this::repair);
        m.register(GUNS, "back", (s, spec) -> link(s, spec, HOME));
        m.register(GUNS, "prev", (s, spec) -> page(s, spec, -1));
        m.register(GUNS, "next", (s, spec) -> page(s, spec, 1));

        m.registerList(AMMO, "entries", this::ammoEntries);
        m.register(AMMO, "back", this::ammoBack);
        m.register(AMMO, "prev", (s, spec) -> page(s, spec, -1));
        m.register(AMMO, "next", (s, spec) -> page(s, spec, 1));
    }

    /** /ir gun shop: the guns for sale. */
    public void openShop(Player p) {
        register();
        menus().open(p, null, GUNS, 0, null);
    }

    // ------------------------------------------------------------------ shared buttons

    private static Button link(MenuSession s, ButtonSpec spec, String page) {
        ItemStack icon = s.icon(spec, null);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { s.open(page, s.context()); }
        };
    }

    private static Button page(MenuSession s, ButtonSpec spec, int dir) {
        int to = s.pageIndex() + dir;
        if (to < 0 || to >= s.pages()) {
            return null;
        }
        ItemStack icon = s.icon(spec, null, "page", to + 1, "pages", s.pages());
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { s.open(spec.page(), to); }
        };
    }

    /** Every shop tab goes back to the first page (the texts' state "main" says so, not "back to the guns"). */
    private Button ammoBack(MenuSession s, ButtonSpec spec) {
        ItemStack icon = s.icon(spec, "main");
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) { s.open(HOME, s.context()); }
        };
    }

    // ------------------------------------------------------------------ guns

    private List<Button> gunEntries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        Player viewer = s.viewer();
        GunShop shop = core.shop();
        if (core.settings().enabled()) {
            for (Map.Entry<String, GunShop.Offer> e : shop.guns().entrySet()) {
                GunType type = core.registry().get(e.getKey());
                if (type == null || !GunShop.mayBuy(viewer, type.id())) {
                    continue;
                }
                GunShop.Offer offer = e.getValue();
                GunShop.Answer denied = shop.gunDenial(viewer, type);
                String state = denied == null ? null : "denied";
                List<Component> extra = new ArrayList<>(shop.describe(viewer, offer.cost()));
                if (denied != null) {
                    extra.add(Lang.noItalic(lang().get("gun.shop." + denied.key(), denied.placeholders())));
                }
                ItemStack icon = gunIcon(s, spec, state, type, extra, "gun", core.name(type), "amount", offer.amount());
                String id = type.id();
                out.add(new Button() {
                    public ItemStack icon() { return icon; }
                    public void click(MenuClick c) {
                        shop.tell(c.player(), shop.buyGun(c.player(), id));
                        s.open(GUNS, s.pageIndex());
                    }
                });
            }
        }
        if (out.isEmpty()) {
            out.add(Button.display(s.icon(spec, "none")));
        }
        return out;
    }

    /**
     * A gun's icon: the gun's look (base item and model) when menus.yml says {@code <item>}, with the button's texts,
     * the gun's own description and {@code extra} lines.
     */
    private ItemStack gunIcon(MenuSession s, ButtonSpec spec, String state, GunType type, List<Component> extra, Object... ph) {
        GunLook look = core.look(type);
        List<Component> lore = new ArrayList<>(look.lore());
        if (!"<item>".equalsIgnoreCase(spec.material(state))) {
            lore.addAll(extra);
            return s.icon(spec, state, null, lore, ph);
        }
        String key = spec.langKey() + (state == null ? "" : "." + state);
        String nameKey = lang().has(key + ".name") ? key + ".name" : spec.langKey() + ".name";
        String loreKey = lang().has(key + ".lore") ? key + ".lore" : spec.langKey() + ".lore";
        lore.addAll(lang().itemList(loreKey, ph));
        lore.addAll(extra);
        Component name = lang().item(nameKey, ph);
        ItemStack icon = core.port().icon(look, name, lore, spec.glow(state));
        if (icon != null) {
            return icon;
        }
        return core.platform().icons().icon(look.material(), name, lore, spec.glow(state));
    }

    /** Repairs the gun in hand; its icon says what that gives and costs (or why not). Hidden when wear is off. */
    private Button repair(MenuSession s, ButtonSpec spec) {
        if (!core.wearEnabled()) {
            return null;
        }
        Player viewer = s.viewer();
        GunRepair repair = core.repair();
        GunsCore.Held held = core.inHand(viewer);
        String state;
        List<Component> extra = new ArrayList<>();
        Object[] ph;
        int max = held == null ? 0 : core.maxDurability(held.type());
        if (held == null || max <= 0) {
            state = "none";
            ph = new Object[0];
        } else {
            GunType type = held.type();
            GunStack stack = held.stack();
            int dur = Math.min(max, stack.durability());
            GunRepair.Answer denied = repair.denial(viewer, type, stack);
            RepairService.Quote q = repair.quote(viewer, type, stack);
            state = dur >= max ? "full" : denied == null ? null : "denied";
            Object price = q.free() || q.price() <= 0 ? lang().get("gun.shop.free") : core.platform().wallet().format(q.price());
            ph = new Object[] {"gun", core.name(type), "durability", dur, "max", max,
                    "price", price};
            if (denied != null && !"full".equals(denied.key())) {
                extra.add(Lang.noItalic(lang().get("gun.repair." + denied.key(), denied.placeholders())));
            }
        }
        ItemStack icon = s.icon(spec, state, null, extra, ph);
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                repair.tell(c.player(), repair.repairInHand(c.player()));
                s.open(GUNS, s.pageIndex());
            }
        };
    }

    // ------------------------------------------------------------------ ammo

    private List<Button> ammoEntries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        Player viewer = s.viewer();
        GunShop shop = core.shop();
        // ammo is for turrets and drones too: sold while guns are switched off
        if (viewer.hasPermission(GunShop.PERM_SHOP)) {
            for (Map.Entry<String, GunShop.Offer> e : shop.ammo().entrySet()) {
                AmmoItem kind = core.turrets().ammo().catalog().sellable(e.getKey());
                if (kind == null) {
                    continue;
                }
                GunShop.Offer offer = e.getValue();
                GunShop.Answer denied = shop.ammoDenial(viewer, kind.id());
                String state = denied == null ? null : "denied";
                List<Component> extra = new ArrayList<>(shop.describe(viewer, offer.cost()));
                if (denied != null) {
                    extra.add(Lang.noItalic(lang().get("gun.shop." + denied.key(), denied.placeholders())));
                }
                boolean box = tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID.equals(kind.id());
                List<String> takenBy = core.registry().types().stream()
                        .filter(t -> box ? t.reload().needsAmmo() : t.reload().ammo().contains(kind.id()))
                        .map(t -> !box && t.reload().ammoPerShot() > 1
                                ? t.id() + " ×" + t.reload().ammoPerShot() : t.id()).toList();
                ItemStack icon = s.icon(spec, state, kind.material(), extra, "ammo", shop.ammoName(kind),
                        "amount", offer.amount(), "rounds", box
                                ? tw.sunlittown.turrets.config.LocalText.key("ammo.infinite")
                                : (long) offer.amount() * kind.rounds(),
                        "guns", takenBy.isEmpty() ? "-" : String.join(", ", takenBy));
                String id = kind.id();
                out.add(new Button() {
                    public ItemStack icon() { return icon; }
                    public void click(MenuClick c) {
                        shop.tell(c.player(), shop.buyAmmo(c.player(), id));
                        s.open(AMMO, s.pageIndex());
                    }
                });
            }
        }
        if (out.isEmpty()) {
            out.add(Button.display(s.icon(spec, "none")));
        }
        return out;
    }
}
