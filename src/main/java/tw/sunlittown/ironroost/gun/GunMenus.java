package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.shop.ShopAccess;
import tw.sunlittown.ironroost.shop.ShopMenus;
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
 * The gun and ammo tabs of the shop, built by the same menu system as the turret and drone menus and laid
 * out in menus.yml: {@value #GUNS} (the guns for sale, and a button that repairs the gun in hand) and {@value #AMMO}
 * (the ammo kinds for sale). A gun is shown as the gun itself (its base item and its model in
 * the resource pack), so players with the pack see the gun's model and players without it see the base item, which
 * differs for every bundled gun. The icons carry no gun data: they are never guns. Every click goes through
 * {@link GunShop} or {@link GunRepair}, which check everything again, and the page is drawn again after it.
 */
public final class GunMenus {

    public static final String GUNS = "gun-shop";
    public static final String AMMO = "ammo-shop";
    /** The first page of /ars (the drone part's page). */
    public static final String HOME = Menus.HOME;

    private final GunsCore core;
    private boolean registered;

    GunMenus(GunsCore core) {
        this.core = core;
    }

    private Menus menus() {
        return core.turrets().menus();
    }

    private ShopAccess access() {
        return core.turrets().shopAccess();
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
        m.register(HOME, "guns", (s, spec) -> ShopMenus.link(access(), s, spec, ShopMenus.Tab.GUNS, null));

        m.registerList(GUNS, "entries", this::gunEntries);
        m.register(GUNS, "ammo", (s, spec) -> ShopMenus.link(access(), s, spec, ShopMenus.Tab.AMMO, s.context()));
        m.register(GUNS, "repair", this::repair);
        ShopMenus.registerNav(m, GUNS);

        m.registerList(AMMO, "entries", this::ammoEntries);
        ShopMenus.registerNav(m, AMMO);
    }

    /** /ars gun shop: the guns for sale. */
    public void openShop(Player p) {
        if (!access().admits(p, ShopMenus.Tab.GUNS)) {
            return;
        }
        register();
        menus().open(p, null, GUNS, 0, null);
    }

    // ------------------------------------------------------------------ guns

    private List<Button> gunEntries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        Player viewer = s.viewer();
        GunShop shop = core.shop();
        String store = s.context();
        if (access().visible(viewer, ShopMenus.Tab.GUNS, store)) {
            for (Map.Entry<String, GunShop.Offer> e : shop.guns().entrySet()) {
                GunType type = core.registry().get(e.getKey());
                if (type == null || !GunShop.mayBuy(viewer, type.id())) {
                    continue;
                }
                GunShop.Offer offer = e.getValue();
                GunShop.Answer denied = shop.gunDenial(viewer, type, store);
                String state = denied == null ? null : "denied";
                List<Component> extra = new ArrayList<>(shop.describe(viewer, shop.price(viewer, offer)));
                if (denied != null) {
                    extra.add(Lang.noItalic(lang().get("gun.shop." + denied.key(), denied.placeholders())));
                }
                ItemStack icon = gunIcon(s, spec, state, type, extra, "gun", core.name(type), "amount", offer.amount());
                String id = type.id();
                out.add(new Button() {
                    public ItemStack icon() { return icon; }
                    public void click(MenuClick c) {
                        shop.tell(c.player(), shop.buyGun(c.player(), id, store));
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
        return gunIcon(type, lang().item(nameKey, ph), lore, spec.glow(state));
    }

    /** An icon that looks like the gun. */
    public ItemStack gunIcon(GunType type, Component name, List<Component> lore, boolean glow) {
        GunLook look = core.look(type);
        ItemStack icon = core.port().icon(look, name, lore, glow);
        if (icon != null) {
            return icon;
        }
        return core.platform().icons().icon(look.material(), name, lore, glow);
    }

    /** Repairs the gun in hand; its icon says what that gives and costs (or why not). Hidden when wear is off. */
    private Button repair(MenuSession s, ButtonSpec spec) {
        if (!core.wearEnabled()) {
            return null;
        }
        Player viewer = s.viewer();
        GunRepair repair = core.repair();
        GunsCore.Held held = core.hands().inHand(viewer);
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
            Object price = q.free() || q.price() <= 0 ? lang().get("gun.shop.free") : core.turrets().purse().price(viewer, q.price());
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
        String store = s.context();
        // ammo is for turrets and drones too: sold while guns are switched off
        if (access().visible(viewer, ShopMenus.Tab.AMMO, store)) {
            for (Map.Entry<String, GunShop.Offer> e : shop.ammo().entrySet()) {
                AmmoItem kind = core.turrets().ammo().catalog().sellable(e.getKey());
                if (kind == null || !access().mayBuyAmmo(viewer, kind.id())) {
                    continue;
                }
                GunShop.Offer offer = e.getValue();
                GunShop.Answer denied = shop.ammoDenial(viewer, kind.id(), store);
                var bag = core.turrets().ammo().catalog().bags().get(kind.id());
                String state = denied == null ? bag == null ? null : "bag" : bag == null ? "denied" : "bag-denied";
                List<Component> extra = new ArrayList<>(shop.describe(viewer, shop.price(viewer, offer)));
                if (denied != null) {
                    extra.add(Lang.noItalic(lang().get("gun.shop." + denied.key(), denied.placeholders())));
                }
                boolean box = tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID.equals(kind.id());
                List<String> takenBy = core.registry().types().stream()
                        .filter(t -> box ? t.reload().needsAmmo() : t.reload().ammo().contains(kind.id()))
                        .map(t -> !box && t.reload().ammoPerShot() > 1
                                ? t.id() + " ×" + t.reload().ammoPerShot() : t.id()).toList();
                ItemStack button = s.icon(spec, state, kind.material(), extra, "ammo", shop.ammoName(kind),
                        "amount", offer.amount(), "capacity", bag == null ? 0 : bag.capacity(), "rounds", box
                                ? tw.sunlittown.turrets.config.LocalText.key("ammo.infinite")
                                : (long) offer.amount() * kind.rounds(),
                        "guns", takenBy.isEmpty() ? "-" : String.join(", ", takenBy));
                ItemStack icon = "<item>".equalsIgnoreCase(spec.material(state)) && kind.custom()
                        ? s.menus().icons().gear(button, "ammo/" + kind.id(), kind.itemModel()) : button;
                String id = kind.id();
                out.add(new Button() {
                    public ItemStack icon() { return icon; }
                    public void click(MenuClick c) {
                        shop.tell(c.player(), shop.buyAmmo(c.player(), id, store));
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
