package tw.sunlittown.turrets.platform;

import java.util.Locale;

/**
 * A bundled projectile that can be seen flying: the plain item everybody without the resource pack sees, the mark the
 * pack knows it by, and how it is turned on its way. Another item or an item-model from the server's files has no look
 * and is shown as it is.
 */
public enum ProjectileLook {
    /** The light shells of the rapid turret. */
    RAPID("lightning_rod", Way.POINTED, 1),
    /** The bombs of the siege turret. */
    SIEGE("lightning_rod", Way.POINTED, 1),
    /** The shells of the mortar drone. */
    MORTAR("lightning_rod", Way.POINTED, 1),
    /** The missiles of the missile drone. */
    MISSILE("lightning_rod", Way.POINTED, 1),
    /** The rocket of a gun such as the rocket launcher. */
    ROCKET("lightning_rod", Way.POINTED, 0.8f),
    /** The missile of a guided launcher. */
    GUIDED("lightning_rod", Way.POINTED, 1),
    /** The bombs of an airstrike. */
    AIRSTRIKE("tnt", Way.UPRIGHT, 1),
    /** The bomblets a cluster grenade throws out. */
    BOMBLET("tnt", Way.POINTED, 0.3f, 0.06f);

    /** How a projectile is turned while it flies. */
    public enum Way {
        /** The model's top points where it flies. */
        POINTED,
        /** It stays upright. */
        UPRIGHT
    }

    private final String item;
    private final Way way;
    private final float scale;
    private final float lift;

    ProjectileLook(String item, Way way, float scale) {
        this(item, way, scale, 0);
    }

    ProjectileLook(String item, Way way, float scale, float lift) {
        this.item = item;
        this.way = way;
        this.scale = scale;
        this.lift = lift;
    }

    /** The plain item (a material id). */
    public String item() {
        return item;
    }

    public Way way() {
        return way;
    }

    /** Its size where the server's files don't give one. */
    public float scale() {
        return scale;
    }

    /** Blocks it is shown above its place: half its thickness for one that comes to lie on the ground. */
    public float lift() {
        return lift;
    }

    /** The custom model data string the pack knows it by. */
    public String mark() {
        return "ironroost:projectile/" + name().toLowerCase(Locale.ROOT);
    }

    /** This look if the files still name its plain item and no item-model of their own, else null. */
    public ProjectileLook unlessChanged(String item, String itemModel) {
        if (item == null || itemModel != null && !itemModel.isBlank()) {
            return null;
        }
        String id = item.trim().toLowerCase(Locale.ROOT);
        return this.item.equals(id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id) ? this : null;
    }

    /** The look of a turret weapon's shells, or null for a custom weapon. */
    public static ProjectileLook ofTurret(String weaponId, String item, String itemModel) {
        ProjectileLook own = ofTurret(weaponId);
        return own == null ? null : own.unlessChanged(item, itemModel);
    }

    /** The item a turret weapon's shells are when its file names none. One without a look always faces the viewer. */
    public static String plainItem(String weaponId) {
        ProjectileLook own = ofTurret(weaponId);
        return own == null ? "FIRE_CHARGE" : own.item().toUpperCase(Locale.ROOT);
    }

    private static ProjectileLook ofTurret(String weaponId) {
        return "rapid".equals(weaponId) ? RAPID : "siege".equals(weaponId) ? SIEGE : null;
    }
}
