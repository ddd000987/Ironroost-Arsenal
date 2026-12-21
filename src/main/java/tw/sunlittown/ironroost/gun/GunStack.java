package tw.sunlittown.ironroost.gun;

import java.util.Objects;
import java.util.UUID;

/**
 * What one gun item carries (plan 3.2), read from and written to the item's persistent data (plan 8): its type, its own
 * id, the rounds left in its magazine, the ammo kind loaded, its fire mode and its wear.
 * <p>
 * {@code gunId} is written once when the item is made and never changes, except when the same id turns up on two items
 * (a creative-mode copy, a duplication bug): the copy is then given a new id ({@link GunIdentities}), so two guns never
 * share one magazine. {@code ammoId} is an ammo.yml code, or "" for a gun that needs no ammo.
 * <p>
 * {@code freeRounds} is how many of the magazine's rounds were never paid for as ammo items: the full magazine a new
 * gun comes with (from the shop, a command or a copy). Shots use these first, and the switch-ammo key gives back only
 * the rest as items, so a new gun's magazine can be fired but never cashed out (overall review R2). It is never more
 * than the magazine.
 * <p>
 * {@code durability} is the wear left. A gun of a type that doesn't wear out ({@code durability: 0}) carries
 * {@link #UNWORN}: if the owner later gives the type a durability, those guns start full instead of worn out.
 */
public record GunStack(String typeId, UUID gunId, int magazine, String ammoId, FireMode mode, int durability,
                       int freeRounds) {

    /** The wear left on a gun whose type doesn't wear out (no wear counted yet): full, whatever the durability. */
    public static final int UNWORN = Integer.MAX_VALUE;

    public GunStack {
        Objects.requireNonNull(typeId, "typeId");
        Objects.requireNonNull(gunId, "gunId");
        Objects.requireNonNull(mode, "mode");
        ammoId = ammoId == null ? "" : ammoId;
        if (magazine < 0) {
            throw new IllegalArgumentException("magazine can't be negative: " + magazine);
        }
        if (durability < 0) {
            throw new IllegalArgumentException("durability can't be negative: " + durability);
        }
        freeRounds = Math.clamp(freeRounds, 0, magazine);
    }

    /** A gun whose rounds were all paid for (no free rounds). */
    public GunStack(String typeId, UUID gunId, int magazine, String ammoId, FireMode mode, int durability) {
        this(typeId, gunId, magazine, ammoId, mode, durability, 0);
    }

    /**
     * The same gun with {@code rounds} in the magazine. Rounds taken away (shots, a smaller magazine) come out of the free
     * rounds first; rounds added are paid for and leave the free rounds as they are.
     */
    public GunStack withMagazine(int rounds) {
        int free = rounds < magazine ? freeRounds - (magazine - rounds) : freeRounds;
        return new GunStack(typeId, gunId, rounds, ammoId, mode, durability, free);
    }

    /** The same gun with {@code n} free rounds (cut to the magazine). */
    public GunStack withFreeRounds(int n) {
        return new GunStack(typeId, gunId, magazine, ammoId, mode, durability, n);
    }

    /** The rounds in the magazine that were paid for as ammo items: what the switch-ammo key may give back. */
    public int paidRounds() {
        return magazine - freeRounds;
    }

    public GunStack withAmmo(String ammo) {
        return new GunStack(typeId, gunId, magazine, ammo, mode, durability, freeRounds);
    }

    public GunStack withMode(FireMode m) {
        return new GunStack(typeId, gunId, magazine, ammoId, m, durability, freeRounds);
    }

    public GunStack withDurability(int d) {
        return new GunStack(typeId, gunId, magazine, ammoId, mode, d, freeRounds);
    }

    public GunStack withGunId(UUID id) {
        return new GunStack(typeId, id, magazine, ammoId, mode, durability, freeRounds);
    }

    /** True for a gun that loads no ammo kind ({@code reload.ammo: none}). */
    public boolean noAmmo() {
        return ammoId.isEmpty();
    }
}
