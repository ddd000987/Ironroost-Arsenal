package tw.sunlittown.ironroost.gun.pack;

/**
 * One gun's look in the pack: its {@code model} id (guns/&lt;gun&gt;.yml {@code item.model}) and the vanilla
 * {@code material} it is made of (shown to players without the pack, and whose definition the pack replaces in
 * {@link ModelMode#CUSTOM_MODEL_DATA} mode). Material ids are lower case without the namespace ({@code feather}).
 */
public record PackModel(String model, String material) {

    /** The six guns of plan 6.1 with built-in models, all on a feather: used until the gun types are loaded. */
    public static final java.util.List<PackModel> BUILT_IN = java.util.stream.Stream.of("rifle", "pistol", "smg", "shotgun", "sniper", "lmg")
            .map(m -> new PackModel(m, "feather")).toList();

    /** The {@code custom_model_data} string a gun item carries in {@link ModelMode#CUSTOM_MODEL_DATA} mode. */
    public String customModelData() {
        return tw.sunlittown.ironroost.gun.ModelMode.customModelData(model);
    }

    /** The {@code item_model} component a gun item carries in {@link ModelMode#ITEM_MODEL} mode. */
    public String itemModel() {
        return tw.sunlittown.ironroost.gun.ModelMode.NAMESPACE + ":" + tw.sunlittown.ironroost.gun.ModelMode.itemModelPath(model);
    }

    /** The model file inside the pack. */
    public String modelFile() {
        return "assets/ironroost/models/item/gun/" + model + ".json";
    }

    /** The model's id as item definitions name it. */
    public String modelId() {
        return "ironroost:item/gun/" + model;
    }

    /** The file of this gun's model for a state ({@code reload}, {@code aim} …; G07b), which the pack may have. */
    public String stateModelFile(String state) {
        return "assets/ironroost/models/item/gun/" + model + "_" + state + ".json";
    }

    /** The id of this gun's model for a state. */
    public String stateModelId(String state) {
        return "ironroost:item/gun/" + model + "_" + state;
    }
}
