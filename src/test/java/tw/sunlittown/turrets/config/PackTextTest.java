package tw.sunlittown.turrets.config;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Names and lore of weapons, ammo, turrets and drones: translatable for resource packs, the server's text without one. */
class PackTextTest {

    static YamlConfiguration bundled(String code) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                PackTextTest.class.getClassLoader().getResourceAsStream("lang/" + code + ".yml"), StandardCharsets.UTF_8));
    }

    static Lang lang(String... keysAndTexts) {
        YamlConfiguration y = new YamlConfiguration();
        for (int i = 0; i < keysAndTexts.length; i += 2) {
            y.set(keysAndTexts[i], keysAndTexts[i + 1]);
        }
        return new Lang(y, new YamlConfiguration());
    }

    static TranslatableComponent translatable(Component c) {
        return assertInstanceOf(TranslatableComponent.class, c);
    }

    /** Every translatable key in a text, however deep. */
    static List<String> keys(Component c) {
        List<String> out = new ArrayList<>();
        if (c instanceof TranslatableComponent t) {
            out.add(t.key());
        }
        c.children().forEach(child -> out.addAll(keys(child)));
        return out;
    }

    @Test
    void everyBundledNameAndLoreLineCarriesItsKeyAndTheServersText() {
        for (String code : List.of("en_us", "zh_tw")) {
            YamlConfiguration y = bundled(code);
            Lang l = new Lang(y, y);
            for (String section : List.of("gun-types", "ammo-items", "turret-types", "drone-types")) {
                for (String id : y.getConfigurationSection(section).getKeys(false)) {
                    String key = section + "." + id;
                    TranslatableComponent name = translatable(l.get(key + ".name"));
                    assertEquals("ironroost." + key + ".name", name.key());
                    Component parsed = Lang.parse(l.raw(key + ".name"));
                    assertEquals(Lang.plain(parsed), name.fallback(), key);
                    assertEquals(parsed.color(), name.color(), key + ": the server's colour");
                    List<Component> lore = l.itemList(key + ".lore");
                    assertEquals(l.rawList(key + ".lore").size(), lore.size());
                    for (int n = 1; n <= lore.size(); n++) {
                        TranslatableComponent line = translatable(lore.get(n - 1));
                        assertEquals("ironroost." + key + ".lore." + n, line.key());
                        assertEquals(TextDecoration.State.FALSE, line.decoration(TextDecoration.ITALIC));
                        assertEquals(Lang.plain(Lang.parse(l.rawList(key + ".lore").get(n - 1))), Lang.plain(line));
                        assertFalse(Lang.plain(line).contains("§"), Lang.plain(line));
                    }
                }
            }
        }
    }

    @Test
    void theDroneControllerCarriesItsKeysToo() {
        YamlConfiguration y = bundled("en_us");
        Lang l = new Lang(y, y);
        assertEquals("ironroost.drone.controller-item.name", translatable(l.get("drone.controller-item.name")).key());
        List<Component> lore = l.itemList("drone.controller-item.lore");
        assertEquals("ironroost.drone.controller-item.lore.5", translatable(lore.get(4)).key());
        assertEquals("§eRight click§r §fto pilot your drone", translatable(lore.get(0)).fallback());
    }

    @Test
    void aTextOfOneStyleKeepsItOnTheComponent() {
        TranslatableComponent name = translatable(lang("gun-types.x.name", "<#ff8800><bold>Boom").get("gun-types.x.name"));
        assertEquals("Boom", name.fallback());
        assertEquals(TextColor.color(0xff8800), name.color());
        assertEquals(TextDecoration.State.TRUE, name.decoration(TextDecoration.BOLD));
    }

    @Test
    void aLineOfSeveralStylesSwitchesWithSectionCodes() {
        Lang l = lang("gun-types.x.name", "<white>Good for: <yellow>rooms</yellow> and <bold>halls",
                "gun-types.y.name", "plain <yellow>part</yellow> plain");
        TranslatableComponent white = translatable(l.get("gun-types.x.name"));
        assertEquals("Good for: §erooms§r and §f§lhalls", white.fallback());
        assertEquals(NamedTextColor.WHITE, white.color());
        assertEquals("Good for: rooms and halls", Lang.plain(white), "the plain text has no codes");
        TranslatableComponent bare = translatable(l.get("gun-types.y.name"));
        assertEquals("plain §epart§r plain", bare.fallback());
        assertNull(bare.color());
    }

    @Test
    void otherTextsStayOrdinaryText() {
        Lang l = lang("unit-stats.range", "<white>Range", "gun-types.x.title", "<white>Title");
        assertInstanceOf(TextComponent.class, l.get("unit-stats.range"));
        assertInstanceOf(TextComponent.class, l.get("gun-types.x.title"));
        assertInstanceOf(TextComponent.class, l.get("gun-types.missing.name"), "a missing key shows as itself");
    }

    @Test
    void aNameStaysTranslatableInsideAMessage() {
        Lang l = lang("gun-types.x.name", "<aqua>Auto Weapon", "msg", "<gray>You hold <gun>.");
        Component message = l.get("msg", "gun", l.get("gun-types.x.name"));
        assertEquals(List.of("ironroost.gun-types.x.name"), keys(message));
        assertEquals("You hold Auto Weapon.", Lang.plain(message));
        assertEquals("You hold Auto Weapon.", Lang.plain(l.get("msg", "gun", (LocalText) in -> in.get("gun-types.x.name"))));
    }

    @Test
    void aNameInAMessageTakesTheMessagesColour() throws Exception {
        org.bukkit.configuration.file.YamlConfiguration y = new org.bukkit.configuration.file.YamlConfiguration();
        y.set("said", "<white><yellow><type></yellow> <price>");
        Component out = new Lang(y, y).message("said", "type", Component.text("Auto", net.kyori.adventure.text.format.NamedTextColor.AQUA),
                "price", Component.text("5", net.kyori.adventure.text.format.NamedTextColor.RED));
        String json = net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson().serialize(out);
        assertFalse(json.contains("aqua"), json);
        assertTrue(json.contains("yellow") && json.contains("red"), json);
    }
}
