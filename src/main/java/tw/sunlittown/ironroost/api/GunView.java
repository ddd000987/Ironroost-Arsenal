package tw.sunlittown.ironroost.api;

import java.util.UUID;

/**
 * A read-only picture of one gun at the moment it was taken (API 1.1). Nothing changes when the gun changes later; ask
 * {@link IronroostApi} again for a fresh one.
 *
 * @param type          its gun type id (a file name in guns/, for example {@code rifle})
 * @param gunId         the gun's own id (every gun item has one; a stack of grenades shares one per type)
 * @param magazine      the rounds in its magazine
 * @param magazineSize  the most rounds its magazine holds
 * @param ammo          the ammo kind loaded (a code from ammo.yml), "" for a gun that needs none
 * @param mode          its fire mode: {@code semi}, {@code burst} or {@code auto}
 * @param durability    the wear left before it can't fire (0 for a gun that never wears out)
 * @param maxDurability its durability when new; 0 = it never wears out
 * @param reloading     true while its holder is reloading it (always false for a gun read from an item)
 */
public record GunView(String type, UUID gunId, int magazine, int magazineSize, String ammo, String mode, int durability,
                      int maxDurability, boolean reloading) {

    /** True if this gun wears out with use. */
    public boolean wears() {
        return maxDurability > 0;
    }

    /** True if it is worn out: it can't fire until it is repaired. */
    public boolean broken() {
        return wears() && durability <= 0;
    }
}
