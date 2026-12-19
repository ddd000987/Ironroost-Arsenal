package tw.sunlittown.ironroost.ammo;

import java.util.ArrayList;
import java.util.List;

/**
 * One unit type's ammo rules, read by {@link AmmoCatalog#rules}.
 *
 * @param required       whether it needs ammo to fire
 * @param order          the kinds it takes, in the order they are used up (after free rounds)
 * @param acceptAll      it takes every kind of ammo.yml ({@code order} is then empty)
 * @param roundsPerShot  rounds one shot uses
 * @param startingAmmo   free rounds a brand-new unit gets
 */
public record AmmoRules(boolean required, List<String> order, boolean acceptAll, long roundsPerShot, long startingAmmo) {

    public static final AmmoRules NONE = new AmmoRules(false, List.of(), false, 1, 0);

    public AmmoRules {
        order = List.copyOf(order);
        if (roundsPerShot < 1) {
            throw new IllegalArgumentException("roundsPerShot must be at least 1: " + roundsPerShot);
        }
        if (startingAmmo < 0) {
            throw new IllegalArgumentException("startingAmmo can't be negative: " + startingAmmo);
        }
    }

    /** True if this unit takes the kind (a kind of the catalog). */
    public boolean accepts(String id, AmmoCatalog catalog) {
        return acceptAll ? catalog.has(id) : order.contains(id);
    }

    /** The kinds it takes, in the order they are used up. */
    public List<AmmoItem> accepted(AmmoCatalog catalog) {
        List<AmmoItem> out = new ArrayList<>();
        if (acceptAll) {
            out.addAll(catalog.items().values());
        } else {
            for (String id : order) {
                AmmoItem a = catalog.get(id);
                if (a != null) {
                    out.add(a);
                }
            }
        }
        return out;
    }
}
