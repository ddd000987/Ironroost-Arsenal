package tw.sunlittown.ironroost.gun;

import java.util.UUID;

/**
 * How a {@link GunStack} is kept on an item (plan 8): one persistent data value per field, under the
 * {@code ironroost} namespace. The keys are fixed; changing one would turn every gun on every server back into its
 * base item. {@link Store} is the item's persistent data container on a real server ({@link BukkitGunPort}) and a map
 * in tests, so this class is the one place that decides what an item says.
 * <p>
 * Rewritten from WeaponMechanics' item tags ({@code CustomTag}, MIT, see NOTICE).
 */
public final class GunItemData {

    public static final String TYPE = "gun_type";
    public static final String ID = "gun_id";
    public static final String MAGAZINE = "gun_magazine";
    public static final String AMMO = "gun_ammo";
    public static final String MODE = "gun_mode";
    public static final String DURABILITY = "gun_durability";
    /** The magazine's rounds never paid for as items ({@link GunStack#freeRounds()}); missing = all of them. */
    public static final String FREE = "gun_free_rounds";
    /** The layout of the values; bumped if they ever change, so old items can be read differently. */
    public static final String FORMAT = "gun_format";
    public static final int CURRENT_FORMAT = 1;

    /** Values on one item. */
    public interface Store {
        String getString(String key);

        Integer getInt(String key);

        void setString(String key, String value);

        void setInt(String key, int value);
    }

    /**
     * What an item says.
     *
     * @param repaired true when a value was missing or broken and a safe one is used (a new id when the id was missing
     *                 or unreadable): write the stack back so the item says it too
     */
    public record Read(GunStack stack, boolean repaired) {
    }

    private GunItemData() {
    }

    /** The gun on an item, or null when the item is not a gun (no gun type on it). */
    public static Read read(Store store) {
        String type = store.getString(TYPE);
        if (type == null || type.isBlank()) {
            return null;
        }
        boolean repaired = false;
        UUID id = null;
        String rawId = store.getString(ID);
        if (rawId != null) {
            try {
                id = UUID.fromString(rawId);
            } catch (IllegalArgumentException ignored) {
                // a broken id: the gun gets a new one below
            }
        }
        if (id == null) {
            id = UUID.randomUUID();
            repaired = true;
        }
        Integer magazine = store.getInt(MAGAZINE);
        if (magazine == null || magazine < 0) {
            repaired |= magazine != null;
            magazine = 0;
        }
        String ammo = store.getString(AMMO);
        FireMode mode = FireMode.parse(store.getString(MODE));
        if (mode == null) {
            mode = FireMode.SEMI;
            repaired = true;
        }
        Integer durability = store.getInt(DURABILITY);
        if (durability == null) {
            durability = GunStack.UNWORN; // no wear written: taking it in hand cuts it to its type's durability
        } else if (durability < 0) {
            durability = 0;
        }
        Integer free = store.getInt(FREE);
        if (free == null) {
            free = magazine; // written before free rounds were kept: none of its rounds can come back as items
        }
        return new Read(new GunStack(type, id, magazine, ammo == null ? "" : ammo, mode, durability, free), repaired);
    }

    /** Writes every value of {@code stack}. */
    public static void write(Store store, GunStack stack) {
        store.setInt(FORMAT, CURRENT_FORMAT);
        store.setString(TYPE, stack.typeId());
        store.setString(ID, stack.gunId().toString());
        store.setInt(MAGAZINE, stack.magazine());
        store.setString(AMMO, stack.ammoId());
        store.setString(MODE, stack.mode().key());
        store.setInt(DURABILITY, stack.durability());
        store.setInt(FREE, stack.freeRounds());
    }
}
