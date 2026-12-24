package tw.sunlittown.ironroost.gun.pack;

import com.google.gson.JsonParser;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.ironroost.gun.ModelMode;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One style of the resource pack: its own models, textures, sounds and texts. A bundled style is a resource folder
 * with a line in {@value #LIST}; a server owner's is a folder {@code resourcepack/styles/<id>/} holding pack files
 * and, optionally, a {@value #INFO} with its {@code title} and the style it is {@code based-on}. Each style's zip is
 * built from the styles it is based on, then its own files, then the owner's overrides folder for it.
 *
 * @param root    the resource folder of a bundled style (ending in '/'), null for the owner's own
 * @param folder  the folder of the owner's style, null for a bundled one
 * @param basedOn the style that fills in what this one lacks, or "" for none
 */
public record PackStyle(String id, String title, String root, Path folder, String basedOn) {

    /** The list of bundled styles, in the jar. */
    public static final String LIST = "pack-styles.yml";
    /** The list of a style's files, in its folder. */
    static final String INDEX = "index.txt";
    /** The style config.yml uses when it names none; its overrides folder is plainly {@code overrides/}. */
    public static final String DEFAULT = "modern";
    /** Where the owner's own styles are, under {@code resourcepack/}. */
    public static final String FOLDER = "styles";
    public static final String INFO = "style.yml";

    private static final Pattern ID = Pattern.compile("[a-z0-9_-]+");
    private static final int NAMED = 3;

    /** A style's files: those from the jar, and the owner's, which lie on top. */
    public record Layers(Map<String, byte[]> builtIn, Map<String, byte[]> owner) {
    }

    public boolean bundled() {
        return root != null;
    }

    /** The folder under {@code resourcepack/} whose files replace this style's. */
    public String overrides() {
        return DEFAULT.equals(id) ? GunPackService.OVERRIDES : GunPackService.OVERRIDES + "-" + id;
    }

    /**
     * The bundled styles, in the order of {@value #LIST}. A style whose folder has no {@value #INDEX} yet is still
     * being made and is left out.
     */
    public static Map<String, PackStyle> bundled(Function<String, InputStream> resource) {
        Map<String, PackStyle> out = new LinkedHashMap<>();
        try (InputStream in = resource.apply(LIST)) {
            if (in == null) {
                return out;
            }
            YamlConfiguration list = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String id : list.getKeys(false)) {
                String root = list.getString(id + ".folder") + "/";
                try (InputStream index = resource.apply(root + INDEX)) {
                    if (index != null) {
                        out.put(id, new PackStyle(id, list.getString(id + ".title", "Ironroost-Arsenal | " + id), root, null, ""));
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    /** The bundled styles, then the owner's under {@code packFolder/styles/}; what can't be used is warned about. */
    public static Map<String, PackStyle> all(Function<String, InputStream> resource, Path packFolder,
                                             List<String> warnings) {
        Map<String, PackStyle> out = bundled(resource);
        Path styles = packFolder.resolve(FOLDER);
        if (!Files.isDirectory(styles)) {
            return out;
        }
        List<Path> folders;
        try (Stream<Path> list = Files.list(styles)) {
            folders = list.filter(Files::isDirectory).sorted().toList();
        } catch (IOException e) {
            warnings.add("resourcepack/" + FOLDER + " could not be read (" + e.getMessage() + ")");
            return out;
        }
        for (Path folder : folders) {
            String id = folder.getFileName().toString();
            String at = "resourcepack/" + FOLDER + "/" + id;
            if (id.startsWith(".")) {
                continue;
            }
            if (!ID.matcher(id).matches()) {
                warnings.add(at + ": skipped, a style's name may only use lower case letters, digits, _ and -");
            } else if (out.containsKey(id)) {
                warnings.add(at + ": skipped, '" + id + "' is a bundled style (change it with resourcepack/"
                        + out.get(id).overrides() + "/)");
            } else {
                out.put(id, read(id, folder, warnings));
            }
        }
        return out;
    }

    private static PackStyle read(String id, Path folder, List<String> warnings) {
        YamlConfiguration info = new YamlConfiguration();
        Path file = folder.resolve(INFO);
        if (Files.isRegularFile(file)) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                info.load(in);
            } catch (IOException | InvalidConfigurationException e) {
                warnings.add("resourcepack/" + FOLDER + "/" + id + "/" + INFO + " could not be read ("
                        + e.getMessage().lines().findFirst().orElse("") + "); it is ignored");
                info = new YamlConfiguration();
            }
        }
        String basedOn = info.getString("based-on", "").trim().toLowerCase(Locale.ROOT);
        return new PackStyle(id, info.getString("title", "Ironroost-Arsenal | " + id), null, folder,
                "none".equals(basedOn) ? "" : basedOn);
    }

    /**
     * This style's files.
     *
     * @param styles  every style, by id
     * @param builtIn each bundled style's files, by id
     */
    public Layers layers(Map<String, PackStyle> styles, Map<String, Map<String, byte[]>> builtIn, Path packFolder,
                         List<String> warnings) {
        List<PackStyle> chain = new ArrayList<>(); // the style everything rests on first
        PackStyle style = this;
        while (style != null) {
            if (chain.contains(style)) {
                warnings.add("resourcepack/" + FOLDER + "/" + style.id + "/" + INFO
                        + ": based-on leads back to the style itself; the circle is cut there");
                break;
            }
            chain.add(0, style);
            if (style.basedOn.isEmpty()) {
                break;
            }
            PackStyle next = styles.get(style.basedOn);
            if (next == null) {
                warnings.add("resourcepack/" + FOLDER + "/" + style.id + "/" + INFO + ": based-on '" + style.basedOn
                        + "' is not a style (there are " + String.join(", ", styles.keySet()) + ")");
            }
            style = next;
        }
        Layers out = new Layers(new TreeMap<>(), new TreeMap<>());
        for (PackStyle s : chain) {
            if (s.bundled()) {
                out.builtIn().putAll(builtIn.getOrDefault(s.id, Map.of()));
            } else {
                Map<String, byte[]> own = PackBuilder.overrides(s.folder, FOLDER + "/" + s.id, warnings);
                own.remove(INFO);
                out.owner().putAll(own);
            }
            out.owner().putAll(PackBuilder.overrides(packFolder.resolve(s.overrides()), warnings));
        }
        return out;
    }

    /**
     * What a bundled style has that {@code files} lack: models, item definitions, sounds and texts (textures are
     * the models' own business). Empty for a bundled style and for one with a usable {@code based-on}.
     */
    public Set<String> missing(Map<String, PackStyle> styles, Layers files, Map<String, Map<String, byte[]>> builtIn,
                               ModelMode mode) {
        Set<String> out = new TreeSet<>();
        if (bundled() || styles.containsKey(basedOn)) {
            return out;
        }
        for (Map<String, byte[]> other : builtIn.values()) {
            other.forEach((path, data) -> {
                if (!path.startsWith("assets/") || path.contains("/textures/")
                        || mode == ModelMode.ITEM_MODEL && path.startsWith("assets/minecraft/items/")) {
                    return;
                }
                byte[] mine = files.owner().get(path);
                if (mine == null || path.contains("/lang/") && !keys(mine).containsAll(keys(data))) {
                    out.add(path);
                }
            });
        }
        return out;
    }

    /** The one warning for a style that {@link #missing} found incomplete. */
    public String missingWarning(Set<String> missing) {
        return "resourcepack/" + FOLDER + "/" + id + ": it has no based-on and lacks " + missing.size()
                + " file(s) that a bundled style has (" + String.join(", ", missing.stream().limit(NAMED).toList())
                + (missing.size() > NAMED ? ", …" : "") + "). Players see plain items, miss sounds or read the server's"
                + " text there; add 'based-on: " + DEFAULT + "' to its " + INFO + " to fill them in";
    }

    private static Set<String> keys(byte[] json) {
        try {
            return JsonParser.parseString(new String(json, StandardCharsets.UTF_8)).getAsJsonObject().keySet();
        } catch (RuntimeException e) {
            return Set.of();
        }
    }
}
