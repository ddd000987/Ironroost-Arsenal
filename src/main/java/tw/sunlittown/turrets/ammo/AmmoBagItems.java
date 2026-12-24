package tw.sunlittown.turrets.ammo;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.ammo.AmmoBag;
import tw.sunlittown.ironroost.ammo.AmmoBags;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.platform.PlayerItems;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ammo bags as items ({@link AmmoBags} has the numbers): their look, putting ammo in, taking it out, and the ammo in
 * the bags a player carries, which their guns load. The numbers on the item are what counts. The bundle's own contents
 * are one stack of stand-ins that only gives the bundle's bar its length.
 */
public final class AmmoBagItems {

    /** A full bundle holds this many ordinary items: the steps of its bar. */
    static final int BAR = 64;

    /** What a change to a bag did: the bag as it is now and how many items moved. */
    public record Moved(ItemStack bag, int items) {
    }

    /** One stack taken out of a bag. */
    public record Taken(ItemStack bag, ItemStack out) {
    }

    /** What a slot and the cursor hold after a click; not changed = the click does nothing. */
    public record Clicked(boolean changed, ItemStack slot, ItemStack cursor) {
        static final Clicked NOTHING = new Clicked(false, null, null);
    }

    private final AmmoService ammo;
    private final java.util.function.Supplier<PlayerItems> items;
    private final java.util.function.Supplier<Lang> lang;

    AmmoBagItems(AmmoService ammo, java.util.function.Supplier<PlayerItems> items, java.util.function.Supplier<Lang> lang) {
        this.ammo = ammo;
        this.items = items;
        this.lang = lang;
    }

    private AmmoBags bags() {
        return ammo.catalog().bags();
    }

    public boolean isBag(ItemStack item) {
        return items.get().bag(item) != null;
    }

    /** A new, empty bag. */
    ItemStack make(AmmoBag bag) {
        return draw(null, bag.item(), bag, Map.of());
    }

    private ItemStack draw(ItemStack old, AmmoItem item, AmmoBag bag, Map<String, Integer> holds) {
        Lang l = lang.get();
        long used = bags().used(holds);
        int capacity = bag == null ? 0 : bag.capacity();
        Component name = ammo.name(item, l).append(l.get("ammo-bag.amount", "used", used, "capacity", capacity));
        List<Component> lore = new ArrayList<>(ammo.lore(item, l));
        ItemStack shown = null;
        if (holds.isEmpty()) {
            lore.addAll(l.itemList("ammo-bag.empty"));
        } else {
            lore.addAll(l.itemList("ammo-bag.holds"));
            for (Map.Entry<String, Integer> e : newestFirst(holds)) {
                AmmoItem kind = ammo.catalog().get(e.getKey());
                Component label = kind == null ? Component.text(e.getKey()) : ammo.name(kind, l);
                lore.add(l.item("ammo-bag.kind", "ammo", label, "amount", e.getValue()));
                if (shown == null && kind != null) {
                    int part = used >= capacity ? BAR : (int) Math.clamp((long) BAR * used / capacity, 1, BAR - 1);
                    shown = ammo.make(kind, part, null);
                }
            }
        }
        return items.get().bag(old, item, holds, shown, name, lore);
    }

    private static List<Map.Entry<String, Integer>> newestFirst(Map<String, Integer> holds) {
        List<Map.Entry<String, Integer>> out = new ArrayList<>(holds.entrySet());
        java.util.Collections.reverse(out);
        return out;
    }

    /** The bag's item with other contents; everything else on it stays. */
    private ItemStack redraw(ItemStack item, PlayerItems.Bag was, Map<String, Integer> holds) {
        AmmoBag bag = bags().get(was.id());
        AmmoItem look = bag != null ? bag.item()
                : new AmmoItem(was.id(), "BUNDLE", true, "", null, null, false, 1); // its kind was deleted
        return draw(item, look, bag, holds);
    }

    /** Puts up to {@code stack}'s items into a bag: only real ammo that may go in, as much as fits. */
    public Moved put(ItemStack bagItem, ItemStack stack) {
        PlayerItems.Bag was = items.get().bag(bagItem);
        PlayerItems.Stack in = items.get().describe(stack);
        if (was == null || in == null) {
            return new Moved(bagItem, 0);
        }
        AmmoItem kind = ammo.catalog().items().values().stream()
                .filter(k -> PlayerItems.ItemMatch.of(k).matches(in)).findFirst().orElse(null);
        int n = kind == null ? 0 : Math.min(in.amount(), bags().fits(bags().get(was.id()), was.holds(), kind.id()));
        if (n <= 0) {
            return new Moved(bagItem, 0);
        }
        Map<String, Integer> holds = new LinkedHashMap<>(was.holds());
        int before = holds.getOrDefault(kind.id(), 0);
        holds.remove(kind.id()); // the kind put in last comes out first
        holds.put(kind.id(), before + n);
        return new Moved(redraw(bagItem, was, holds), n);
    }

    /** Counts ammo a creative client put into the bundle itself; what doesn't fit or isn't ammo is gone. */
    public ItemStack absorb(ItemStack bagItem) {
        ItemStack bag = bagItem;
        for (ItemStack in : items.get().inBundle(bagItem)) {
            bag = put(bag, in).bag();
        }
        PlayerItems.Bag now = items.get().bag(bag);
        return redraw(bag, now, now.holds());
    }

    /** Takes a stack of the kind put in last out of a bag, or null when there is none. */
    public Taken takeOut(ItemStack bagItem) {
        PlayerItems.Bag was = items.get().bag(bagItem);
        if (was == null) {
            return null;
        }
        for (Map.Entry<String, Integer> e : newestFirst(was.holds())) {
            AmmoItem kind = ammo.catalog().get(e.getKey());
            if (kind != null) { // a kind deleted from ammo.yml waits in the bag until it is back
                int n = Math.min(e.getValue(), ammo.stackSize(kind));
                return new Taken(redraw(bagItem, was, less(was.holds(), kind.id(), n)), ammo.make(kind, n, null));
            }
        }
        return null;
    }

    private static Map<String, Integer> less(Map<String, Integer> holds, String kind, int n) {
        Map<String, Integer> out = new LinkedHashMap<>(holds);
        out.computeIfPresent(kind, (k, had) -> had > n ? had - n : null);
        return out;
    }

    // ------------------------------------------------------------------ clicking

    /**
     * A left or right click with a bag in the slot or on the cursor, by the rules of a bundle. Null when it is an
     * ordinary click the game does (picking a bag up, putting it down, swapping).
     *
     * @param storage whether items may be put into and taken out of this slot freely; elsewhere nothing happens
     */
    public Clicked click(boolean left, ItemStack slot, ItemStack cursor, boolean storage) {
        boolean noItem = slot == null || slot.isEmpty();
        boolean noCursor = cursor == null || cursor.isEmpty();
        boolean onBag = isBag(slot);
        boolean withBag = isBag(cursor);
        if (left ? !(onBag && !noCursor || withBag && !noItem) : !(onBag && noCursor || withBag && noItem)) {
            return null;
        }
        if (!storage || onBag && withBag) {
            return Clicked.NOTHING;
        }
        if (left) {
            ItemStack stack = onBag ? cursor : slot;
            Moved m = put(onBag ? slot : cursor, stack);
            if (m.items() == 0) {
                return Clicked.NOTHING;
            }
            ItemStack rest = null;
            if (m.items() < stack.getAmount()) {
                rest = stack.clone();
                rest.setAmount(stack.getAmount() - m.items());
            }
            return onBag ? new Clicked(true, m.bag(), rest) : new Clicked(true, rest, m.bag());
        }
        Taken t = takeOut(onBag ? slot : cursor);
        if (t == null) {
            return Clicked.NOTHING;
        }
        return onBag ? new Clicked(true, t.bag(), t.out()) : new Clicked(true, t.out(), t.bag());
    }

    // ------------------------------------------------------------------ the bags a player carries

    /** Items of an ammo kind in the bags in the player's main inventory and off hand. */
    public long count(Player p, String kind) {
        long sum = 0;
        for (int slot = 0; slot <= PlayerItems.OFF_HAND; slot++) {
            PlayerItems.Bag bag = items.get().bag(items.get().item(p, slot));
            if (bag != null) {
                sum += bag.holds().getOrDefault(kind, 0);
            }
        }
        return sum;
    }

    /** Takes up to {@code max} items of an ammo kind out of the player's bags; returns how many were taken. */
    public long take(Player p, String kind, long max) {
        long taken = 0;
        for (int slot = 0; slot <= PlayerItems.OFF_HAND && taken < max; slot++) {
            ItemStack item = items.get().item(p, slot);
            PlayerItems.Bag bag = items.get().bag(item);
            int n = bag == null ? 0 : (int) Math.min(max - taken, bag.holds().getOrDefault(kind, 0));
            if (n > 0) {
                items.get().setItem(p, slot, redraw(item, bag, less(bag.holds(), kind, n)));
                taken += n;
            }
        }
        return taken;
    }
}
