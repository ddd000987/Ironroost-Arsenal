package tw.sunlittown.turrets.upgrade;

import tw.sunlittown.turrets.money.Purse;

import java.util.Map;

/** What a player really paid for something: money, arsenal vouchers and items (by name as written in the files). */
public record Receipt(double money, int vouchers, Map<String, Integer> items) {

    public static final Receipt NOTHING = new Receipt(0, 0, Map.of());

    /** What was taken where a price is money only (repairs). */
    public static Receipt of(Purse.Paid paid) {
        return new Receipt(paid.money(), paid.vouchers(), Map.of());
    }

    /** True if nothing at all was paid. */
    public boolean free() {
        return money <= 0 && vouchers <= 0 && items.isEmpty();
    }
}
