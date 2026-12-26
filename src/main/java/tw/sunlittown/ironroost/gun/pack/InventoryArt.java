package tw.sunlittown.ironroost.gun.pack;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.meta.ItemMeta;
import tw.sunlittown.ironroost.gun.ModelMode;

import java.util.List;
import java.util.Set;

/** Inventory models shared by the stack factories, menu buttons and pack selectors. */
public enum InventoryArt {
    PISTOL("ammo/pistol-round", "iron_nugget"),
    RIFLE("ammo/rifle-round", "gold_nugget"),
    SHOTGUN("ammo/shotgun-shell", "red_dye"),
    LIGHT("ammo/light-shell", "orange_dye"),
    HEAVY("ammo/heavy-shell", "gray_dye"),
    ROCKET("ammo/rocket", "firework_rocket"),
    CELL("ammo/energy-cell", "prismarine_crystals"),
    BOX("ammo/infinite-box", "ender_chest"),
    BAG("ammo/ammo-bag", "bundle"),
    CRATE("ammo/ammo-crate", "green_bundle"),
    VOUCHER("ammo/voucher", "paper"),
    RAPID("turret/rapid", "chiseled_tuff_bricks"),
    MACHINE("turret/machine_gun", "chiseled_deepslate"),
    RIVET("turret/rivet", "chiseled_resin_bricks"),
    ANTI_AIR("turret/anti_air", "chiseled_nether_bricks"),
    HEALING("turret/healing", "sea_lantern"),
    ICE("turret/freeze", "packed_ice"),
    SIEGE("turret/siege", "chiseled_polished_blackstone"),
    CONTROLLER("controller", "golden_spear");

    /** The bundled drone types: the pack has a model for each, whole and {@code _broken}, shown on a plain player head. */
    private static final Set<String> DRONES = Set.of("drone/faf_missile", "drone/healing", "drone/laser",
            "drone/machine_gun", "drone/mortar", "drone/rivet", "drone/shield_generator");

    final String id;
    final String material;

    InventoryArt(String id, String material) {
        this.id = id;
        this.material = material;
    }

    String path() {
        return "gear/" + id;
    }

    String fallback() {
        if (this == BOX) {
            return """
                    {"type":"minecraft:special","base":"minecraft:item/ender_chest","model":{"type":"minecraft:chest","texture":"minecraft:ender"}}""";
        }
        if (this == BAG || this == CRATE) {
            return bundle(material);
        }
        return id.startsWith("turret/") ? ItemDefinitions.plain("minecraft:block/" + material) : ItemDefinitions.vanillaLook(material);
    }

    /** A bundle opens in the inventory to show the chosen stack, so its vanilla look is more than one model. */
    private static String bundle(String material) {
        return """
                {"type":"minecraft:select","property":"minecraft:display_context","cases":[{"when":"gui","model":\
                {"type":"minecraft:condition","property":"minecraft:bundle/has_selected_item",\
                "on_true":{"type":"minecraft:composite","models":[\
                {"type":"minecraft:model","model":"minecraft:item/%1$s_open_back"},\
                {"type":"minecraft:bundle/selected_item"},\
                {"type":"minecraft:model","model":"minecraft:item/%1$s_open_front"}]},\
                "on_false":{"type":"minecraft:model","model":"minecraft:item/%1$s"}}}],\
                "fallback":{"type":"minecraft:model","model":"minecraft:item/%1$s"}}""".formatted(material);
    }

    public static boolean apply(ItemMeta meta, ModelMode mode, String id, Material material) {
        if (mode == null) {
            return false;
        }
        for (InventoryArt art : values()) {
            if (art.id.equals(id)) {
                return look(meta, mode, art.path(), art.material, material);
            }
        }
        return DRONES.contains(id.endsWith("_broken") ? id.substring(0, id.length() - "_broken".length()) : id) && material == Material.PLAYER_HEAD && look(meta, mode, id, "player_head", material);
    }

    private static boolean look(ItemMeta meta, ModelMode mode, String path, String base, Material material) {
        if (mode == ModelMode.ITEM_MODEL) {
            meta.setItemModel(new NamespacedKey("ironroost", path));
        } else if (base.equalsIgnoreCase(material.name())) {
            var cmd = meta.getCustomModelDataComponent();
            cmd.setStrings(List.of("ironroost:" + path));
            meta.setCustomModelDataComponent(cmd);
        } else {
            return false;
        }
        return true;
    }
}
