package tw.sunlittown.ironroost.gun.pack;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.meta.ItemMeta;
import tw.sunlittown.ironroost.gun.ModelMode;

import java.util.List;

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
    RAPID("turret/rapid", "chiseled_tuff_bricks"),
    MACHINE("turret/machine_gun", "chiseled_deepslate"),
    HEALING("turret/healing", "sea_lantern"),
    ICE("turret/slowness", "packed_ice"),
    SIEGE("turret/siege", "chiseled_polished_blackstone"),
    CONTROLLER("controller", "golden_axe");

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
        return ItemDefinitions.plain((id.startsWith("turret/") ? "minecraft:block/" : "minecraft:item/") + material);
    }

    public static boolean apply(ItemMeta meta, ModelMode mode, String id, Material material) {
        if (mode == null) {
            return false;
        }
        for (InventoryArt art : values()) {
            if (art.id.equals(id)) {
                if (mode == ModelMode.ITEM_MODEL) {
                    meta.setItemModel(new NamespacedKey("ironroost", art.path()));
                } else if (art.material.equalsIgnoreCase(material.name())) {
                    var cmd = meta.getCustomModelDataComponent();
                    cmd.setStrings(List.of("ironroost:" + art.path()));
                    meta.setCustomModelDataComponent(cmd);
                } else {
                    return false;
                }
                return true;
            }
        }
        return false;
    }
}
