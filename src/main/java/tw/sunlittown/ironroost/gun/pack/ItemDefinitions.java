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
        Map<String, String> out = new TreeMap<>();
        if (mode == ModelMode.ITEM_MODEL) {
            for (PackModel m : models) {
                out.put("assets/ironroost/items/gun/" + m.model() + ".json",
                        "{\n  \"model\": " + plain(m.modelId()) + ",\n  \"hand_animation_on_swap\": false\n}\n");
            }
            return out;
        }
        Map<String, List<PackModel>> byMaterial = new TreeMap<>();
        for (PackModel m : models) {
            byMaterial.computeIfAbsent(m.material(), k -> new ArrayList<>()).add(m);
        }
        byMaterial.forEach((material, list) -> {
            StringBuilder sb = new StringBuilder();
            sb.append("{\n  \"model\": {\n    \"type\": \"minecraft:select\",\n    \"property\": \"minecraft:custom_model_data\",\n")
                    .append("    \"index\": 0,\n    \"cases\": [\n");
            List<PackModel> sorted = new ArrayList<>(list);
            sorted.sort(java.util.Comparator.comparing(PackModel::model));
            for (int i = 0; i < sorted.size(); i++) {
                PackModel m = sorted.get(i);
                sb.append("      {\"when\": ").append(json(m.customModelData())).append(", \"model\": ").append(plain(m.modelId())).append('}')
                        .append(i + 1 < sorted.size() ? ",\n" : "\n");
            }
            sb.append("    ],\n    \"fallback\": ").append(plain(vanillaModel(material))).append("\n  },\n")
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

    private static String plain(String model) {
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
