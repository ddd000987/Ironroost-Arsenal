package tw.sunlittown.turrets.testkit;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reads each YAML text once and hands out copies. Nearly every test starts the whole plugin, and reading the same bundled
 * files again was most of the time that took. A copy shares nothing that can be changed, so no test sees another's.
 */
public final class YamlCopies {

    private static final Map<String, YamlConfiguration> READ = new ConcurrentHashMap<>();

    private YamlCopies() {
    }

    public static YamlConfiguration of(String text) throws InvalidConfigurationException {
        YamlConfiguration read = READ.get(text);
        if (read == null) {
            read = parse(text);
            READ.put(text, read);
        }
        YamlConfiguration copy = new YamlConfiguration();
        copy.options().parseComments(true);
        copy.options().setHeader(read.options().getHeader());
        copy.options().setFooter(read.options().getFooter());
        copy(read, copy);
        return copy;
    }

    /** As the plugin reads it on a server. */
    static YamlConfiguration parse(String text) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().parseComments(true);
        y.loadFromString(text);
        return y;
    }

    private static void copy(ConfigurationSection from, ConfigurationSection to) {
        for (String key : from.getKeys(false)) {
            if (from.get(key) instanceof ConfigurationSection inner) {
                copy(inner, to.createSection(key));
            } else {
                to.set(key, value(from.get(key)));
            }
            to.setComments(key, from.getComments(key));
            to.setInlineComments(key, from.getInlineComments(key));
        }
    }

    private static Object value(Object v) {
        if (v instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            list.forEach(e -> out.add(value(e)));
            return out;
        }
        if (v instanceof Map<?, ?> map) {
            Map<Object, Object> out = new LinkedHashMap<>();
            map.forEach((k, e) -> out.put(k, value(e)));
            return out;
        }
        return v;
    }
}
