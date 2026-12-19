package tw.sunlittown.turrets.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The one language the whole server uses, chosen with {@code language:} in config.yml. Its texts come from
 * {@code lang/<code>.yml}, which the server owner can edit. Everyone (players and the console) reads the same
 * language; to show each player their own language, use a translation plugin such as Triton.
 */
public final class Languages {

    /** The language used when nothing else fits. Its bundled file has every key. */
    public static final String FALLBACK = "en_us";

    private final Lang lang;

    /** The language code config.yml asks for ({@code language: zh_tw}), or {@link #FALLBACK}. */
    public static String chosen(ConfigurationSection config) {
        if (config == null || !config.isString("language")) {
            return FALLBACK;
        }
        String code = normalize(config.getString("language"));
        return code.isEmpty() ? FALLBACK : code;
    }

    /**
     * @param files   each language's file from the server's lang/ folder, by code
     * @param bundled each language's file shipped in the plugin, by code (must have {@link #FALLBACK})
     * @param code    the language to use
     */
    public Languages(Map<String, YamlConfiguration> files, Map<String, YamlConfiguration> bundled, String code,
                     List<String> problems) {
        Map<String, YamlConfiguration> serverFiles = new LinkedHashMap<>();
        files.forEach((c, y) -> serverFiles.put(normalize(c), y));
        Map<String, YamlConfiguration> shipped = new LinkedHashMap<>();
        bundled.forEach((c, y) -> shipped.put(normalize(c), y));
        String use = normalize(code);
        if (!serverFiles.containsKey(use) && !shipped.containsKey(use)) {
            problems.add("config.yml language: there is no lang/" + use + ".yml, using " + FALLBACK);
            use = FALLBACK;
        }
        List<YamlConfiguration> chain = new ArrayList<>();
        add(chain, serverFiles.get(use));
        add(chain, shipped.get(use));
        add(chain, serverFiles.get(FALLBACK));
        add(chain, shipped.getOrDefault(FALLBACK, new YamlConfiguration()));
        lang = new Lang(use, chain);
    }

    private static void add(List<YamlConfiguration> chain, YamlConfiguration y) {
        if (y != null && !chain.contains(y)) {
            chain.add(y);
        }
    }

    /** "zh-TW", "zh_TW" and "zh_tw" all become "zh_tw". */
    public static String normalize(String code) {
        return code == null ? "" : code.trim().replace('-', '_').toLowerCase(Locale.ROOT);
    }

    /** The server's language. */
    public Lang lang() { return lang; }
}
