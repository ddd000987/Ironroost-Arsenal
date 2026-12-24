package tw.sunlittown.ironroost.gun.pack;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the server and its packs agree on: the same names and lore lines in both language files and in every bundled
 * style's pack languages, and no real firearm named by the server's own texts.
 */
class PackContractTest {

    private static final Function<String, InputStream> JAR = PackContractTest.class.getClassLoader()::getResourceAsStream;
    private static final List<String> SECTIONS = List.of("gun-types", "ammo-items", "turret-types", "drone-types");

    /** Words of present-day firearms and explosives, which only a resource pack may use. */
    private static final Map<String, Pattern> WORDS = Map.of(
            "en_us", Pattern.compile("(?i)\\b(guns?|gunfire|gunshots?|firearms?|rifles?|pistols?|handguns?|shotguns?"
                    + "|snipers?|smg|lmg|submachine|machine[ -]guns?|revolvers?|rockets?|grenades?|flashbangs?|bullets?"
                    + "|magazines?|missiles?|mortars?|bombs?|bomblets?|air ?strikes?|headshots?|calibers?|shells?"
                    + "|pellets?|sidearms?|explosives?)\\b"),
            "zh_tw", Pattern.compile("槍|子彈|步槍|衝鋒|霰彈|散彈槍|狙擊|機槍|左輪|火箭|手榴|手雷|閃光彈|榴彈"
                    + "|砲彈|炮彈|飛彈|導彈|彈匣|彈夾|爆頭|開火|迫擊|空襲|炸彈|彈丸"));

    /** What players type or owners open stays as it is: command words, the guns folder and config keys. */
    private static final Pattern NOT_PROSE = Pattern.compile("<[^<>]*>|/(<[a-z]+>|ir|武裝) (gun|槍械)( 給子彈)?"
            + "|guns/|guns(\\.[a-z-]+)+|ironroost\\.gun(\\.[a-z-]+)+");

    private static YamlConfiguration yml(String code) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(JAR.apply("lang/" + code + ".yml"), StandardCharsets.UTF_8));
    }

    /** The translation keys a language file has, as a pack must name them. */
    private static List<String> keys(YamlConfiguration y) {
        List<String> out = new ArrayList<>();
        for (String section : SECTIONS) {
            for (String id : y.getConfigurationSection(section).getKeys(false)) {
                String key = section + "." + id;
                assertFalse(y.getString(key + ".name", "").isBlank(), key + ".name");
                out.add("ironroost." + key + ".name");
                for (int n = 1; n <= y.getStringList(key + ".lore").size(); n++) {
                    out.add("ironroost." + key + ".lore." + n);
                }
            }
        }
        out.sort(null);
        return out;
    }

    @Test
    void bothLanguagesAndEveryStyleHaveTheSameNamesAndLoreLines() {
        List<String> keys = keys(yml("en_us"));
        assertEquals(keys, keys(yml("zh_tw")));
        Map<String, PackStyle> styles = PackStyle.bundled(JAR);
        assertEquals(List.of("modern", "laser", "arcane"), List.copyOf(styles.keySet()));
        for (PackStyle style : styles.values()) {
            Map<String, byte[]> files = PackBuilder.builtIn(JAR, style);
            for (String code : List.of("en_us", "zh_tw")) {
                String file = "assets/ironroost/lang/" + code + ".json";
                assertNotNull(files.get(file), style.id() + " lacks " + file);
                JsonObject json = JsonParser.parseString(new String(files.get(file), StandardCharsets.UTF_8)).getAsJsonObject();
                assertEquals(keys, json.keySet().stream().filter(k -> !k.startsWith("ironroost.menu.")).sorted().toList(),
                         style.id() + " " + file);
                json.entrySet().forEach(e -> {
                    String text = e.getValue().getAsString();
                    assertFalse(text.isBlank() || text.contains("<"), style.id() + " " + file + " " + e.getKey() + ": " + text);
                });
            }
        }
    }

    @Test
    void theServersOwnTextsNameNoRealFirearm() {
        List<String> found = new ArrayList<>();
        for (String code : List.of("en_us", "zh_tw")) {
            new TreeMap<>(yml(code).getValues(true)).forEach((key, value) -> {
                List<?> texts = value instanceof List<?> list ? list : value instanceof String s ? List.of(s) : List.of();
                for (Object text : texts) {
                    if (WORDS.get(code).matcher(NOT_PROSE.matcher(String.valueOf(text)).replaceAll("")).find()) {
                        found.add(code + " " + key + ": " + text);
                    }
                }
            });
        }
        assertEquals(List.of(), found);
    }
}
