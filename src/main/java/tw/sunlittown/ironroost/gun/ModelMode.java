package tw.sunlittown.ironroost.gun;

import java.util.Locale;

/**
 * How a gun item points at its model in Ironroost-Arsenal's resource pack (plan 6.6, config.yml
 * {@code guns.resource-pack.model-mode}). Players without the pack see the base item in either case; with
 * {@link #ITEM_MODEL} it is the missing-model cube, so that mode suits servers that require the pack.
 */
public enum ModelMode {
    /** The base item plus the {@code custom_model_data} string {@code ironroost:<model>}. */
    CUSTOM_MODEL_DATA("custom-model-data"),
    /** The {@code item_model} component {@code ironroost:gun/<model>}. */
    ITEM_MODEL("item-model");

    /** The state of a gun aimed with both arms out ({@code guns.aim-pose}): it points ahead in the raised arm. */
    public static final String RAISED = "raised";

    /**
     * The states a gun in hand can show with another model (G07b, {@code guns.resource-pack.state-models}), best first:
     * the second custom model data string of the item, and the end of the state model's name ({@code rifle_aim}).
     */
    public static final java.util.List<String> STATES = java.util.List.of("reload", "aim", RAISED, "empty", "sprint");

    /** The namespace of every gun model and of the gun item data. */
    public static final String NAMESPACE = "ironroost";

    private final String key;

    ModelMode(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    /** The mode a file names, or null. */
    public static ModelMode parse(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        for (ModelMode m : values()) {
            if (m.key.equals(t)) {
                return m;
            }
        }
        return null;
    }

    /** The custom model data string for a model id: {@code ironroost:rifle}. */
    public static String customModelData(String model) {
        return NAMESPACE + ":" + model;
    }

    /** The item model key's path for a model id: {@code gun/rifle} (namespace {@link #NAMESPACE}). */
    public static String itemModelPath(String model) {
        return "gun/" + model;
    }
}
