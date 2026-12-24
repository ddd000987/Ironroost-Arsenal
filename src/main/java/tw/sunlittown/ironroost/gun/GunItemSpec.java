package tw.sunlittown.ironroost.gun;

import java.util.List;

/**
 * The {@code item:} section of a gun file: the base item players without Ironroost-Arsenal's resource pack see (a feather by
 * default: right-clicking it does nothing in vanilla), the model id in the pack ({@code ""} = none, plan 6.6), and the
 * description lines. Read once per gun by {@link GunTypeLoader}; the resource pack phase (G04R) uses {@link #model}.
 */
public record GunItemSpec(String material, String model, List<String> lore) {

    public static final String DEFAULT_MATERIAL = "FEATHER";

    public GunItemSpec {
        lore = List.copyOf(lore);
    }

    public boolean hasModel() {
        return !model.isEmpty();
    }

    static GunItemSpec read(GunReader in, String id, java.util.function.Predicate<String> isItem) {
        String material = in.string("item.material", DEFAULT_MATERIAL).trim().toUpperCase(java.util.Locale.ROOT)
                .replace("MINECRAFT:", "");
        if (!isItem.test(material)) {
            in.warn("item.material", material, "is not an item; using " + DEFAULT_MATERIAL.toLowerCase(java.util.Locale.ROOT));
            material = DEFAULT_MATERIAL;
        }
        String model = in.has("item.model") ? in.string("item.model", id).trim().toLowerCase(java.util.Locale.ROOT) : id;
        if (!model.isEmpty() && !model.matches("[a-z0-9_./-]{1,64}")) {
            in.warn("item.model", model, "may only use a-z, 0-9, _, -, . and /; using '" + id + "'");
            model = id;
        }
        return new GunItemSpec(material, model, in.strings("item.lore"));
    }
}
