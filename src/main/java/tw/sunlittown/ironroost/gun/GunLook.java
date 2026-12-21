package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;

import java.util.List;

/**
 * How a gun item looks: its name and description (from the gun's file, in the server's language), its base item and
 * its model in the resource pack (plan 6.6). Made by {@link GunsCore#look}; a {@link GunPort} puts it on the item.
 *
 * @param model the model id, "" for none
 */
public record GunLook(Component name, List<Component> lore, String material, String model, ModelMode modelMode) {

    public GunLook {
        lore = List.copyOf(lore);
    }
}
