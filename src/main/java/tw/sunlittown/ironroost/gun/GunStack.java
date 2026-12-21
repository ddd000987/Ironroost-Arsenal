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
 * {@code durability} is the wear left. A gun of a type that doesn't wear out ({@code durability: 0}) carries
 * {@link #UNWORN}: if the owner later gives the type a durability, those guns start full instead of worn out.
 */
public record GunStack(String typeId, UUID gunId, int magazine, String ammoId, FireMode mode, int durability) {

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
    }

    public GunStack withMagazine(int rounds) {
        return new GunStack(typeId, gunId, rounds, ammoId, mode, durability);
    }

    public GunStack withAmmo(String ammo) {
        return new GunStack(typeId, gunId, magazine, ammo, mode, durability);
    }

    public GunStack withMode(FireMode m) {
        return new GunStack(typeId, gunId, magazine, ammoId, m, durability);
    }

    public GunStack withDurability(int d) {
        return new GunStack(typeId, gunId, magazine, ammoId, mode, d);
    }

    public GunStack withGunId(UUID id) {
        return new GunStack(typeId, id, magazine, ammoId, mode, durability);
    }

    /** True for a gun that loads no ammo kind ({@code reload.ammo: none}). */
    public boolean noAmmo() {
        return ammoId.isEmpty();
    }
}
