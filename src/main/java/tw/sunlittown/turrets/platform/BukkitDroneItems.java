package tw.sunlittown.turrets.platform;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Equippable;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import tw.sunlittown.ironroost.drone.DroneItems;

import tw.sunlittown.ironroost.gun.AimPose;
import tw.sunlittown.ironroost.gun.ModelMode;
import tw.sunlittown.ironroost.gun.SpearHold;
import tw.sunlittown.ironroost.gun.pack.InventoryArt;
import java.util.function.Supplier;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The drone controller and drones as items on a real server: whatever carries the plugin's {@code drone_controller} mark, or
 * a drone's id.
 */
public final class BukkitDroneItems implements DroneItems {

    public static final String CONTROLLER_KEY = "drone_controller";

    /** How far a player reaches with anything else in hand (blocks). */
    private static final double BLOCK_REACH = 4.5, ENTITY_REACH = 3;

    /** What a drone item says: its id, type, whether it is broken, its upgrades. */
    static final String UNIT_KEY = "loose_drone", TYPE_KEY = "loose_drone_type", BROKEN_KEY = "loose_drone_broken",
            LEVELS_KEY = "loose_drone_levels";

    private static final Key VIEW = Key.key("ironroost", "gear/controller_view");
    private static final String LENS = "ironroost:misc/drone_view", LENS_ALERT = "ironroost:misc/drone_view_alert";

    private final NamespacedKey key;
    private final NamespacedKey unit;
    private final NamespacedKey type;
    private final NamespacedKey broken;
    private final NamespacedKey levels;

    private final Supplier<ModelMode> artMode;
    private final Map<Frame, Equippable> frames = new EnumMap<>(Frame.class);

    public BukkitDroneItems(JavaPlugin plugin) {
        this(plugin, () -> ModelMode.CUSTOM_MODEL_DATA);
    }

    BukkitDroneItems(JavaPlugin plugin, Supplier<ModelMode> artMode) {
        this.artMode = artMode;
        this.key = new NamespacedKey(plugin, CONTROLLER_KEY);
        this.unit = new NamespacedKey(plugin, UNIT_KEY);
        this.type = new NamespacedKey(plugin, TYPE_KEY);
        this.broken = new NamespacedKey(plugin, BROKEN_KEY);
        this.levels = new NamespacedKey(plugin, LEVELS_KEY);
    }

    @Override
    public ItemStack controller(String material, Component name, List<Component> lore, double reach) {
        Material m = Material.matchMaterial(material == null ? "" : material.toUpperCase(Locale.ROOT));
        ItemStack item = ItemStack.of(m == null || !m.isItem() ? Material.GOLDEN_SPEAR : m);
        ItemMeta meta = item.getItemMeta();
        InventoryArt.apply(meta, artMode.get(), "controller", item.getType());
        meta.displayName(name);
        meta.lore(lore);
        meta.setUnbreakable(true);
        // the game shows and reports clicks this far away; it doesn't dig either
        reach(meta, Attribute.BLOCK_INTERACTION_RANGE, reach - BLOCK_REACH);
        reach(meta, Attribute.ENTITY_INTERACTION_RANGE, reach - ENTITY_REACH);
        meta.addAttributeModifier(Attribute.BLOCK_BREAK_SPEED, new AttributeModifier(key, -1,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.MAINHAND));
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE);
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        // a spear is held up in front, but a controller doesn't stab or charge, and clicks don't swing the arm
        SpearHold.blunt(item);
        AimPose.stillArm(item);
        return item;
    }

    private void reach(ItemMeta meta, Attribute attribute, double more) {
        meta.addAttributeModifier(attribute, new AttributeModifier(key, more, AttributeModifier.Operation.ADD_NUMBER,
                EquipmentSlotGroup.MAINHAND));
    }

    @Override
    public boolean isController(ItemStack item) {
        return item != null && !item.isEmpty() && item.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    /** Written as the game writes it: this is the only way to name the sound that is no sound. */
    private static Equippable lens(Frame frame) {
        return Bukkit.getItemFactory().createItemStack("minecraft:stick[minecraft:equippable={slot:mainhand,camera_overlay:'"
                + (frame == Frame.ALERT ? LENS_ALERT : LENS) + "',equip_sound:{sound_id:'minecraft:intentionally_empty'},"
                + "swappable:false,dispensable:false,damage_on_hurt:false}]").getData(DataComponentTypes.EQUIPPABLE);
    }

    @Override
    public void frame(ItemStack item, Frame frame) {
        if (!isController(item)) {
            return;
        }
        if (frame == Frame.NONE) {
            if (!VIEW.equals(item.getData(DataComponentTypes.ITEM_MODEL))) {
                return;
            }
            item.resetData(DataComponentTypes.EQUIPPABLE);
            item.resetData(DataComponentTypes.ITEM_MODEL);
            item.editMeta(meta -> InventoryArt.apply(meta, artMode.get(), "controller", item.getType()));
            return;
        }
        item.setData(DataComponentTypes.ITEM_MODEL, VIEW);
        item.setData(DataComponentTypes.EQUIPPABLE, frames.computeIfAbsent(frame, BukkitDroneItems::lens));
    }

    @Override
    public ItemStack drone(ItemStack look, Mark mark) {
        look.editMeta(meta -> {
            meta.setMaxStackSize(1);
            var pdc = meta.getPersistentDataContainer();
            pdc.set(unit, PersistentDataType.STRING, mark.unit().toString());
            pdc.set(type, PersistentDataType.STRING, mark.type());
            pdc.set(broken, PersistentDataType.BYTE, (byte) (mark.broken() ? 1 : 0));
            pdc.set(levels, PersistentDataType.STRING, mark.levels());
        });
        return look;
    }

    @Override
    public Mark drone(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return null;
        }
        var pdc = item.getPersistentDataContainer();
        String id = pdc.get(unit, PersistentDataType.STRING);
        String of = pdc.get(type, PersistentDataType.STRING);
        if (id == null || of == null) {
            return null;
        }
        try {
            Byte hurt = pdc.get(broken, PersistentDataType.BYTE);
            return new Mark(UUID.fromString(id), of, hurt != null && hurt != 0, pdc.getOrDefault(levels, PersistentDataType.STRING, ""));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Override
    public void clearHand(Player player, boolean offHand) {
        if (offHand) {
            player.getInventory().setItemInOffHand(null);
        } else {
            player.getInventory().setItemInMainHand(null);
        }
    }

    @Override
    public List<Item> lying() {
        List<Item> out = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) {
            for (Item i : w.getEntitiesByClass(Item.class)) {
                if (drone(i.getItemStack()) != null) {
                    out.add(i);
                }
            }
        }
        return out;
    }

    @Override
    public ItemStack held(Player player, boolean offHand) {
        return offHand ? player.getInventory().getItemInOffHand() : player.getInventory().getItemInMainHand();
    }
}
