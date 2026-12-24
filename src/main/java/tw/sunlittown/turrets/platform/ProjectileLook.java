package tw.sunlittown.turrets.platform;

import java.util.Locale;

/**
 * A bundled projectile that can be seen flying: the plain item everybody without the resource pack sees, the mark the
 * pack knows it by, and how it is turned on its way. Another item or an item-model from the server's files has no look
 * and is shown as it is.
 */
public enum ProjectileLook {
    /** The light shells of the rapid turret. */
    RAPID("fire_charge", Way.VIEWER, 1),
    /** The bombs of the siege turret. */
    SIEGE("fire_charge", Way.VIEWER, 1),
    /** The shells of the mortar drone. */
    MORTAR("fire_charge", Way.VIEWER, 1),
    /** The missiles of the missile drone. */
    MISSILE("lightning_rod", Way.POINTED, 1),
    /** The rocket of a gun such as the rocket launcher. */
    ROCKET("lightning_rod", Way.POINTED, 0.8f),
    /** The bombs of an airstrike. */
    AIRSTRIKE("tnt", Way.UPRIGHT, 1);

    /** How a projectile is turned while it flies. */
    public enum Way {
        /** Its front always faces whoever looks at it (the model's {@code fixed} display). */
        VIEWER,
        /** The model's top points where it flies. */
        POINTED,
        /** It stays upright. */
        UPRIGHT
    }

    private final String item;
    private final Way way;
    private final float scale;

    ProjectileLook(String item, Way way, float scale) {
        this.item = item;
        this.way = way;
        this.scale = scale;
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

    /** The look of a turret type's shells, or null for a custom type. */
    public static ProjectileLook ofTurret(String typeId, String item, String itemModel) {
        return "rapid".equals(typeId) ? RAPID.unlessChanged(item, itemModel)
                : "siege".equals(typeId) ? SIEGE.unlessChanged(item, itemModel) : null;
    }
}
