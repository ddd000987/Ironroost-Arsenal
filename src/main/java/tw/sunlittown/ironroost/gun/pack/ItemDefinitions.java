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
     * {@link ModelMode#ITEM_MODEL} mode there is one file per gun model in Ironroost-Arsenal's own namespace.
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
            MenuArt.looks(assets).forEach((art, model) ->
                    out.put("assets/ironroost/items/menu/" + art + ".json", "{\"model\": " + model + "}\n"));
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
        Map<String, Map<String, String>> menu = MenuArt.byItem(assets);
        menu.keySet().forEach(material -> byMaterial.computeIfAbsent(material, k -> new ArrayList<>()));
        byMaterial.forEach((material, list) -> {
            StringBuilder sb = new StringBuilder();
            List<String> cases = new ArrayList<>();
            InventoryArt art = gear.get(material);
            if (art != null) {
                cases.add(when("ironroost:" + art.path(), plain("ironroost_gear:item/" + art.id)));
            }
            List<PackModel> sorted = new ArrayList<>(list);
            sorted.sort(java.util.Comparator.comparing(PackModel::model));
            for (PackModel m : sorted) {
                cases.add(when(m.customModelData(), model(m, states.apply(m), "      ")));
            }
            menu.getOrDefault(material, Map.of()).forEach((mark, model) -> cases.add(when(mark, model)));
            String vanilla = MenuArt.vanilla(material);
            sb.append("{\n  \"model\": {\n    \"type\": \"minecraft:select\",\n    \"property\": \"minecraft:custom_model_data\",\n")
                    .append("    \"index\": 0,\n    \"cases\": [\n").append(String.join(",\n", cases))
                    .append("\n    ],\n    \"fallback\": ")
                    .append(art != null ? art.fallback() : vanilla != null ? vanilla : vanillaLook(material))
                    .append("\n  }").append(art == null && list.isEmpty() ? "\n}\n" // only menu buttons: in the hand it stays as it is
                            : ",\n  \"hand_animation_on_swap\": false\n}\n");
            out.put("assets/minecraft/items/" + material + ".json", sb.toString());
        });
        return out;
    }

    private static String when(String mark, String model) {
        return "      {\"when\": " + json(mark) + ", \"model\": " + model + "}";
    }

    /**
     * {@code file} (a built-in definition) with the cases of {@code generated} it doesn't have and its rule for the
     * swap animation, or {@code file} itself
     * when it doesn't choose by the first custom model data string.
     */
    static String withCases(String file, String generated) {
        com.google.gson.JsonObject whole = com.google.gson.JsonParser.parseString(file).getAsJsonObject();
        com.google.gson.JsonObject model = whole.getAsJsonObject("model");
        if (model == null || !model.has("cases") || !"minecraft:custom_model_data".equals(string(model, "property"))
                || model.has("index") && model.get("index").getAsInt() != 0) {
            return file;
        }
        com.google.gson.JsonArray cases = model.getAsJsonArray("cases");
        java.util.Set<com.google.gson.JsonElement> had = new java.util.HashSet<>();
        cases.forEach(c -> had.add(c.getAsJsonObject().get("when")));
        com.google.gson.JsonObject other = com.google.gson.JsonParser.parseString(generated).getAsJsonObject();
        String swap = "hand_animation_on_swap";
        if (!whole.has(swap) && other.has(swap)) {
            whole.add(swap, other.get(swap)); // a gun on the same item must not bob with every shot
        }
        other.getAsJsonObject("model").getAsJsonArray("cases")
                .forEach(c -> {
                    if (had.add(c.getAsJsonObject().get("when"))) {
                        cases.add(c);
                    }
                });
        return whole + "\n";
    }

    private static String string(com.google.gson.JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsString() : null;
    }

    /**
     * The vanilla model of a plain item. Right for simple items like the feather (the default); items whose vanilla
     * definition is more than one model (a bow, a clock …) lose those extra looks while they are guns' base item,
     * which is why the plan keeps a plain item as the base.
     */
    static String vanillaModel(String material) {
        return "minecraft:item/" + material;
    }

    /** The vanilla look of a base item: a spear (the guns' base item) is another model in the hand than as an icon. */
    private static String vanillaLook(String material) {
        String model = vanillaModel(material);
        return !material.endsWith("_spear") ? plain(model)
                : "{\"type\": \"minecraft:select\", \"property\": \"minecraft:display_context\", \"cases\": [{\"when\": "
                + "[\"gui\", \"ground\", \"fixed\", \"on_shelf\"], \"model\": " + plain(model) + "}], \"fallback\": "
                + plain(model + "_in_hand") + "}";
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
