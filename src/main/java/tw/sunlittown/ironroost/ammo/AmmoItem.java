package tw.sunlittown.ironroost.ammo;

import java.util.List;

/**
 * One kind of ammo from {@code ammo.yml}. A plain one is any ordinary item of that material; a custom one is only
 * the special item this plugin hands out ({@code /ars turret giveammo}), recognised by its stored mark and material,
 * never by its name. {@code displayName} "" and {@code lore} null mean the texts come from the language files
 * ({@code ammo-items.<id>}). Turrets and drones use the same kinds.
 *
 * @param rounds how many rounds one item is worth (1 to {@link AmmoCatalog#MAX_ROUNDS_PER_ITEM})
 */
public record AmmoItem(String id, String material, boolean custom, String displayName, List<String> lore,
                       String itemModel, boolean glow, long rounds) {
}
