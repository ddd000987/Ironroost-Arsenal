package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;

import java.util.List;

/**
 * How a gun item looks: its name and description (from the gun's file, in the server's language), its base item and
 * its model in the resource pack (plan 6.6). Made by {@link GunsCore#look}; a {@link GunPort} puts it on the item.
 *
 * @param model     the model id, "" for none
 * @param stackSize how many of these items stack in one slot: 1 for every gun except one used up when thrown (G05)
 */
public record GunLook(Component name, List<Component> lore, String material, String model, ModelMode modelMode,
                      int stackSize) {

    public GunLook {
        lore = List.copyOf(lore);
        stackSize = Math.max(1, Math.min(99, stackSize));
    }

    /** A gun that doesn't stack (every gun but grenades). */
    public GunLook(Component name, List<Component> lore, String material, String model, ModelMode modelMode) {
        this(name, lore, material, model, modelMode, 1);
    }
}
