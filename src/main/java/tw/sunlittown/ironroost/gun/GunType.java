package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.ConfigurationSection;

import java.util.Map;
import java.util.Objects;

/**
 * One kind of gun, read from {@code guns/<id>.yml} by {@link GunTypeLoader} (plan 6.2). The id is the file name. A gun
 * is an item in a player's hand, not a unit: it is not a {@code UnitKind} and has no levels; it only uses the shared
 * ammo, protection, costs and texts.
 * <p>
 * The sections every phase needs are records here ({@link #item}, {@link #shoot}, {@link #reload}, {@link #scope},
 * {@link #cancel}, the keys); sections added by later phases are {@link GunPart}s, looked up with {@link #part}.
 *
 * @param displayName MiniMessage text of the item's name
 * @param settings the whole file, for values no reader keeps
 */
public record GunType(String id, String file, String displayName, GunItemSpec item, ShootSpec shoot, ReloadSpec reload,
                      ScopeSpec scope, CancelSpec cancel, int durability, GunKeys keys, ConfigurationSection settings,
                      Map<Class<?>, Object> parts) {

    public GunType {
        Objects.requireNonNull(id, "id");
        parts = Map.copyOf(parts);
    }

    /** What a {@link GunPart} read from this gun's file, or null if no such part is registered. */
    public <T> T part(Class<T> type) {
        return type.cast(parts.get(type));
    }

    /** The permission to use this gun type (besides {@code ironroost.arsenal.gun.type.all}). */
    public String permission() {
        return GunsCore.PERM_TYPE + id;
    }

    /**
     * A new gun of this type: a full magazine of the first ammo kind, in the start mode, unworn. The magazine came with
     * the gun, so its rounds are free: they can be fired, never given back as ammo items.
     */
    public GunStack newStack(java.util.UUID gunId) {
        return new GunStack(id, gunId, reload.magazine(), reload.firstAmmo(), shoot.mode(), unworn(), reload.magazine());
    }

    /** The wear left on a new gun: the durability, or {@link GunStack#UNWORN} for a type that doesn't wear out. */
    private int unworn() {
        return durability > 0 ? durability : GunStack.UNWORN;
    }

    /**
     * {@code stack} made to fit this type as it is now (after a reload changed the file): the magazine is cut to the
     * magazine size (never raised), an unknown ammo kind becomes the first one (or none), a mode the gun no longer has
     * becomes the start mode, wear is cut to the durability (a gun that was never worn, {@link GunStack#UNWORN}, starts
     * full when its type gets a durability; while the type doesn't wear out, its guns carry no wear). Returns the same
     * object when nothing needed changing.
     */
    public GunStack fit(GunStack stack) {
        GunStack out = stack;
        if (out.magazine() > reload.magazine()) {
            out = out.withMagazine(reload.magazine());
        }
        if (reload.needsAmmo() ? !reload.ammo().contains(out.ammoId()) : !out.ammoId().isEmpty()) {
            // a different kind can't stay loaded: its rounds can't be counted as the new kind's
            out = out.withAmmo(reload.firstAmmo()).withMagazine(0);
        }
        if (!shoot.modes().contains(out.mode())) {
            out = out.withMode(shoot.mode());
        }
        if (durability > 0 ? out.durability() > durability : out.durability() != GunStack.UNWORN) {
            out = out.withDurability(unworn());
        }
        return out;
    }
}
