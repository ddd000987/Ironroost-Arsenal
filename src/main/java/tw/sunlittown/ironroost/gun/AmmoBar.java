package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Maps a gun's magazine rounds to the item's vanilla durability bar: full magazine shows a full green bar (damage 1 of
 * {@link #MAX_DAMAGE}, because vanilla hides the bar at damage 0), empty shows an empty bar (damage
 * {@code MAX_DAMAGE - 1}, always strictly less than {@link #MAX_DAMAGE} so the item never breaks or vanishes). Items
 * without a magazine (consumed throwables, melee weapons, injections) show no bar.
 */
public final class AmmoBar {

    /** Large fixed max damage so damage 1 renders as a full green bar and MAX_DAMAGE - 1 as an empty bar. */
    public static final int MAX_DAMAGE = 1000;

    private AmmoBar() {
    }

    /** True if guns of this type have a magazine bar (firearms with a magazine, not throwables, melee or injections). */
    public static boolean hasBar(GunType type) {
        return type != null
                && !GunsCore.consumed(type)
                && !MeleeSpec.of(type).enabled()
                && !InjectionSpec.of(type).enabled()
                && type.reload().magazine() > 0;
    }

    /**
     * The vanilla damage component value for {@code rounds} out of {@code magazine} (0 when {@code magazine <= 0},
     * meaning no bar). Always in {@code [1, MAX_DAMAGE - 1]} when {@code magazine > 0}.
     */
    public static int damage(int rounds, int magazine) {
        if (magazine <= 0) {
            return 0;
        }
        int clamped = Math.clamp(rounds, 0, magazine);
        double fraction = (double) clamped / magazine;
        int scaled = 1 + (int) Math.round((1.0 - fraction) * (MAX_DAMAGE - 2));
        return Math.clamp(scaled, 1, MAX_DAMAGE - 1);
    }

    /** True if {@code meta}'s durability bar already matches {@code rounds} out of {@code magazine}. */
    static boolean matches(ItemMeta meta, int rounds, int magazine) {
        if (!(meta instanceof Damageable d)) {
            return true;
        }
        boolean stacks = meta.hasMaxStackSize() && meta.getMaxStackSize() > 1;
        if (magazine <= 0 || stacks) {
            return !d.hasMaxDamage() && (!d.hasDamage() || d.getDamage() == 0);
        }
        int want = damage(rounds, magazine);
        return d.hasMaxDamage() && d.getMaxDamage() == MAX_DAMAGE && d.hasDamage() && d.getDamage() == want;
    }

    /** Writes the magazine bar onto {@code meta}, or clears it when {@code magazine <= 0} or the item stacks. */
    static void apply(ItemMeta meta, int rounds, int magazine) {
        if (!(meta instanceof Damageable d)) {
            return;
        }
        boolean stacks = meta.hasMaxStackSize() && meta.getMaxStackSize() > 1;
        if (magazine <= 0 || stacks) {
            if (d.hasMaxDamage()) {
                d.setMaxDamage(null);
            }
            if (d.hasDamage()) {
                d.setDamage(0);
            }
            return;
        }
        d.setMaxDamage(MAX_DAMAGE);
        d.setDamage(damage(rounds, magazine));
    }
}
