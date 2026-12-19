package tw.sunlittown.turrets.ammo;

import java.util.List;

/**
 * One kind of ammo from config.yml {@code ammo.items}. A plain one is any normal item of that material;
 * a custom one is only the special item {@code /ir turret giveammo} hands out. {@code displayName} "" and
 * {@code lore} null mean the texts come from the language files ({@code ammo-items.<id>}).
 */
public record AmmoItem(String id, String material, boolean custom, String displayName, List<String> lore,
                       String itemModel, boolean glow, long rounds) {
}
