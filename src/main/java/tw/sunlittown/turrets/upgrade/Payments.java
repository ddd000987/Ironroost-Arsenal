package tw.sunlittown.turrets.upgrade;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.money.Purse;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reading and paying a price made of {@link Cost} parts, the same way everywhere a player buys something (drones, guns,
 * ammo): every part is asked first, then taken one by one (money last); if one fails, the parts already taken go back.
 * Money needs Vault and an economy plugin: without them a price with money can't be paid, and nothing becomes free.
 * A price with a part that couldn't be read can't be paid at all. Main thread only.
 */
public final class Payments {

    private Payments() {
    }

    /**
     * Why a price can't be paid now ({@code payment-unavailable} or {@code cant-afford}, the last part of a language
     * key), or null if it can.
     */
    public static String denial(Player p, List<Cost> parts) {
        for (Cost c : parts) {
            if (!c.available()) {
                return "payment-unavailable";
            }
        }
        for (Cost c : parts) {
            if (!c.canPay(p)) {
                return "cant-afford";
            }
        }
        return null;
    }

    /** Takes every part (money last); gives back what was taken if one part fails. */
    public static boolean pay(Player p, List<Cost> parts) {
        List<Cost> paid = new ArrayList<>();
        for (Cost c : parts) {
            if (!c.pay(p)) {
                for (Cost done : paid) {
                    done.refund(p);
                }
                return false;
            }
            paid.add(c);
        }
        return true;
    }

    /**
     * Settles paid parts once the thing paid for really happened (money goes to the income account). Returns what was
     * paid.
     */
    public static Receipt settle(Player p, List<Cost> parts) {
        double money = 0;
        int vouchers = 0;
        Map<String, Integer> items = new LinkedHashMap<>();
        for (Cost c : parts) {
            if (c instanceof MoneyCost m) {
                Purse.Paid paid = m.taken(p);
                money += paid.money();
                vouchers += paid.vouchers();
            } else if (c instanceof ItemCost i) {
                i.named().forEach((item, n) -> items.merge(item, n, Integer::sum));
            }
            c.settled(p);
        }
        return new Receipt(money, vouchers, items);
    }

    /** The money a price asks for (before vouchers stand in for any of it). */
    public static double money(List<Cost> parts) {
        return parts.stream().mapToDouble(c -> c instanceof MoneyCost m ? m.amount() : 0).sum();
    }

    /** Gives back paid parts when the thing paid for didn't happen after all. */
    public static void refund(Player p, List<Cost> parts) {
        for (Cost c : parts) {
            c.refund(p);
        }
    }

    /** True if some part of the price is money (it needs an economy plugin). */
    public static boolean usesMoney(List<Cost> parts) {
        return parts.stream().anyMatch(MoneyCost.class::isInstance);
    }

    /**
     * Reads the price under {@code key} of a section. A price written as a single value ({@code cost: 150}) says nothing
     * about what is to be paid: it is reported and can't be paid, never free.
     */
    public static List<Cost> read(ConfigurationSection parent, String key, Map<String, CostKind> kinds, List<String> problems,
                                  String where) {
        if (parent.get(key) != null && !parent.isConfigurationSection(key)) {
            problems.add(where + ": write money: and/or items: under it; it can't be paid until it is fixed");
            return List.of(UnreadableCost.INSTANCE);
        }
        return read(parent.getConfigurationSection(key), kinds, problems, where);
    }

    /**
     * The parts of one price written under {@code cost} (items, money), money last. Kinds nobody knows are reported and
     * make the price unpayable (never free, never cheaper than written).
     */
    public static List<Cost> read(ConfigurationSection cost, Map<String, CostKind> kinds, List<String> problems, String where) {
        if (cost == null) {
            return List.of();
        }
        List<Cost> parts = new ArrayList<>();
        boolean broken = false;
        for (String key : cost.getKeys(false)) {
            CostKind kind = kinds.get(key);
            if (kind == null) {
                problems.add(where + "." + key + ": this kind of price isn't supported (supported: " + String.join(", ", kinds.keySet())
                        + "); it can't be paid until it is fixed");
                broken = true;
                continue;
            }
            int before = problems.size();
            Cost c = kind.read(cost, problems, where);
            if (c != null) {
                parts.add(c);
            }
            broken |= c == null || problems.size() > before;
        }
        if (broken) {
            // a price with a part that couldn't be read is never free (or cheaper than written): it can't be paid
            parts.add(UnreadableCost.INSTANCE);
        }
        parts.sort(Comparator.comparingInt(Cost::order));
        return List.copyOf(parts);
    }
}
