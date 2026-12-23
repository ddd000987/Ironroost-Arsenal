package tw.sunlittown.ironroost.gun.pack;

import tw.sunlittown.ironroost.gun.ModelMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Writes the 26.4 item definitions ({@code assets/<namespace>/items/...json}) that point gun items at their models
 * (plan 6.6). Every definition sets {@code hand_animation_on_swap: false} so the hand doesn't bob each time a shot
 * rewrites the item (R3).
 */
public final class ItemDefinitions {

    private ItemDefinitions() {
    }

    /**
     * The definition files for {@code models} (path in the pack to JSON text), sorted by path. In
     * {@link ModelMode#CUSTOM_MODEL_DATA} mode there is one file per base material, replacing that vanilla item's
     * definition with a {@code select} on the custom model data string and the vanilla model as fallback; in
     * {@link ModelMode#ITEM_MODEL} mode there is one file per gun model in Ironroost's own namespace.
     */
    public static Map<String, String> files(ModelMode mode, List<PackModel> models) {
        return files(mode, models, m -> List.of());
    }

    /**
     * As {@link #files(ModelMode, List)}, with each gun's state models (G07b): {@code states} gives the states a model
     * has a file for, in the order of {@link ModelMode#STATES}. A gun with any becomes a second {@code select}, on the
     * second custom model data string, with its plain model as fallback (the item carries no state string then).
     */
    public static Map<String, String> files(ModelMode mode, List<PackModel> models,
                                            java.util.function.Function<PackModel, List<String>> states) {
        return files(mode, models, states, java.util.Set.of());
    }

    static Map<String, String> files(ModelMode mode, List<PackModel> models,
                                     java.util.function.Function<PackModel, List<String>> states,
                                     java.util.Set<String> assets) {
        Map<String, String> out = new TreeMap<>();
        if (mode == ModelMode.ITEM_MODEL) {
            for (PackModel m : models) {
                out.put("assets/ironroost/items/gun/" + m.model() + ".json",
                        "{\n  \"model\": " + model(m, states.apply(m), "  ") + ",\n  \"hand_animation_on_swap\": false\n}\n");
            }
            return out;
        }
        Map<String, List<PackModel>> byMaterial = new TreeMap<>();
        for (PackModel m : models) {
            byMaterial.computeIfAbsent(m.material(), k -> new ArrayList<>()).add(m);
        }
        // One selector per material. In particular RED_DYE serves both shotgun shells and the marker.
        Map<String, InventoryArt> gear = new TreeMap<>();
        for (InventoryArt art : InventoryArt.values()) {
            if (assets.contains("assets/ironroost/items/" + art.path() + ".json")) {
                gear.put(art.material, art);
                byMaterial.computeIfAbsent(art.material, k -> new ArrayList<>());
            }
        }
        byMaterial.forEach((material, list) -> {
            StringBuilder sb = new StringBuilder();
            sb.append("{\n  \"model\": {\n    \"type\": \"minecraft:select\",\n    \"property\": \"minecraft:custom_model_data\",\n")
                    .append("    \"index\": 0,\n    \"cases\": [\n");
            InventoryArt art = gear.get(material);
            if (art != null) {
                sb.append("      {\"when\": ").append(json("ironroost:" + art.path())).append(", \"model\": ")
                        .append(plain("ironroost_gear:item/" + art.id)).append(list.isEmpty() ? "}\n" : "},\n");
            }
            List<PackModel> sorted = new ArrayList<>(list);
            sorted.sort(java.util.Comparator.comparing(PackModel::model));
            for (int i = 0; i < sorted.size(); i++) {
                PackModel m = sorted.get(i);
                sb.append("      {\"when\": ").append(json(m.customModelData())).append(", \"model\": ")
                        .append(model(m, states.apply(m), "      ")).append('}')
                        .append(i + 1 < sorted.size() ? ",\n" : "\n");
            }
            sb.append("    ],\n    \"fallback\": ").append(art == null ? plain(vanillaModel(material)) : art.fallback()).append("\n  },\n")
                    .append("  \"hand_animation_on_swap\": false\n}\n");
            out.put("assets/minecraft/items/" + material + ".json", sb.toString());
        });
        return out;
    }

    /**
     * The vanilla model of a plain item. Right for simple items like the feather (the default); items whose vanilla
     * definition is more than one model (a bow, a clock …) lose those extra looks while they are guns' base item,
     * which is why the plan keeps a plain item as the base.
     */
    static String vanillaModel(String material) {
        return "minecraft:item/" + material;
    }

    /** A gun's model: plain, or with state models a select on the state string (custom model data index 1). */
    private static String model(PackModel m, List<String> states, String indent) {
        if (states == null || states.isEmpty()) {
            return plain(m.modelId());
        }
        StringBuilder sb = new StringBuilder("{\"type\": \"minecraft:select\", \"property\": \"minecraft:custom_model_data\", ")
                .append("\"index\": 1, \"cases\": [\n");
        for (int i = 0; i < states.size(); i++) {
            String state = states.get(i);
            sb.append(indent).append("  {\"when\": ").append(json(state)).append(", \"model\": ")
                    .append(plain(m.stateModelId(state))).append('}').append(i + 1 < states.size() ? ",\n" : "\n");
        }
        return sb.append(indent).append("], \"fallback\": ").append(plain(m.modelId())).append('}').toString();
    }

    static String plain(String model) {
        return "{\"type\": \"minecraft:model\", \"model\": " + json(model) + "}";
    }

    static String json(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
