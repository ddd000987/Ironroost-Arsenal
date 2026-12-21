package tw.sunlittown.ironroost.gun.pack;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import tw.sunlittown.ironroost.gun.ModelMode;

/**
 * Builds {@code Ironroost-pack.zip} (plan 6.6): the built-in files packed in the plugin jar under
 * {@code resourcepack/}, then the server owner's {@code overrides/} folder (a file with the same path replaces the
 * built-in one, others are added), then the generated {@code pack.mcmeta} and item definitions unless an override
 * already has them. Entries are sorted and carry a fixed time, so the same files always give the same zip and the
 * same SHA-1, and players don't download it again after a restart.
 */
public final class PackBuilder {

    /** Where the built-in files are inside the jar. */
    public static final String RESOURCE_ROOT = "resourcepack/";
    /** The list of built-in files (one path per line, relative to {@link #RESOURCE_ROOT}). */
    public static final String INDEX = RESOURCE_ROOT + "index.txt";
    public static final String ZIP_NAME = "Ironroost-pack.zip";
    /** The time on every zip entry: any fixed value works, this one is easy to recognise. */
    static final LocalDateTime ENTRY_TIME = LocalDateTime.of(2026, 1, 1, 0, 0);
    private static final Pattern MODEL_ID = Pattern.compile("[a-z0-9_./-]{1,64}");
    private static final Pattern PACK_PATH = Pattern.compile("[A-Za-z0-9_.\\-/]+");

    private PackBuilder() {
    }

    /** The result of {@link #build}: the zip's content and what went into it. */
    public record Result(byte[] bytes, byte[] sha1, List<PackModel> models, List<String> warnings, Map<String, byte[]> entries) {

        public String sha1Hex() {
            return HexFormat.of().formatHex(sha1);
        }
    }

    /** Reads the built-in files listed in {@link #INDEX} with {@code resource} (a class-path lookup). */
    public static Map<String, byte[]> builtIn(Function<String, InputStream> resource) {
        Map<String, byte[]> out = new TreeMap<>();
        byte[] index = read(resource, INDEX);
        if (index == null) {
            return out;
        }
        for (String line : new String(index, StandardCharsets.UTF_8).split("\n")) {
            String path = line.trim();
            if (path.isEmpty() || path.startsWith("#")) {
                continue;
            }
            byte[] data = read(resource, RESOURCE_ROOT + path);
            if (data != null) {
                out.put(path, data);
            }
        }
        return out;
    }

    private static byte[] read(Function<String, InputStream> resource, String path) {
        try (InputStream in = resource.apply(path)) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The server owner's files under {@code overrides} (none when the folder isn't there), paths with '/'. */
    public static Map<String, byte[]> overrides(Path overrides, List<String> warnings) {
        Map<String, byte[]> out = new TreeMap<>();
        if (overrides == null || !Files.isDirectory(overrides)) {
            return out;
        }
        Path root;
        try {
            root = overrides.toRealPath(); // the folder itself may be a link the owner made on purpose
        } catch (IOException e) {
            warnings.add("resourcepack/overrides could not be read (" + e.getMessage() + "); only the built-in files are used");
            return out;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            // Files.walk doesn't enter linked folders; a linked file is skipped too, so nothing outside overrides/
            // (a config file, a database) can end up in a pack that anyone may download
            for (Path f : walk.filter(f -> !f.equals(root)).sorted().toList()) {
                String path = root.relativize(f).toString().replace('\\', '/');
                if (Files.isSymbolicLink(f)) {
                    warnings.add("resourcepack/overrides/" + path + ": skipped, links are not followed (copy the file in instead)");
                    continue;
                }
                if (!Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                if (hidden(path)) {
                    continue; // .DS_Store, .git/… : never part of a pack
                }
                if (!PACK_PATH.matcher(path).matches()) {
                    warnings.add("resourcepack/overrides/" + path + ": skipped, a pack path may only use letters, digits, _ - . and /");
                    continue;
                }
                out.put(path, Files.readAllBytes(f));
            }
        } catch (IOException e) {
            warnings.add("resourcepack/overrides could not be read (" + e.getMessage() + "); only the built-in files are used");
            return new TreeMap<>();
        }
        return out;
    }

    /** True when a part of the path starts with a dot (system and tool files, never pack files). */
    static boolean hidden(String path) {
        for (String part : path.split("/")) {
            if (part.startsWith(".")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds the pack in memory. {@code models} are the guns' looks (duplicates count once); a gun whose model file
     * isn't in the pack gets a warning and is left out of the item definitions, so it shows as its base item instead
     * of the missing-model cube.
     */
    public static Result build(Map<String, byte[]> builtIn, Map<String, byte[]> overrides, PackSettings settings,
                               ModelMode mode, List<PackModel> models) {
        List<String> warnings = new ArrayList<>();
        Map<String, byte[]> files = new TreeMap<>(builtIn);
        files.putAll(overrides);
        files.remove("index.txt");

        Set<PackModel> wanted = new LinkedHashSet<>();
        for (PackModel m : models) {
            if (m == null || m.model() == null || m.model().isBlank()) {
                continue;
            }
            if (!MODEL_ID.matcher(m.model()).matches()) {
                warnings.add("Gun model '" + m.model() + "': a model id may only use a-z, 0-9, _ - . and / ; the gun keeps its plain look");
                continue;
            }
            String material = m.material() == null ? "" : m.material().toLowerCase(Locale.ROOT).replace("minecraft:", "");
            if (!PackSettings.validMaterial(material)) {
                warnings.add("Gun model '" + m.model() + "': base item '" + m.material() + "' is not an item id; the gun keeps its plain look");
                continue;
            }
            wanted.add(new PackModel(m.model(), material));
        }
        List<PackModel> used = new ArrayList<>();
        Set<String> warned = new java.util.HashSet<>();
        for (PackModel m : wanted) {
            if (files.containsKey(m.modelFile())) {
                used.add(m);
            } else if (warned.add(m.model())) {
                warnings.add("Gun model '" + m.model() + "' has no file " + m.modelFile() + " in the resource pack (add one in "
                        + "plugins/Ironroost/resourcepack/overrides/); guns using it look like their plain item");
            }
        }
        if (mode == ModelMode.CUSTOM_MODEL_DATA) {
            Map<String, List<String>> byMaterial = new TreeMap<>();
            for (PackModel m : used) {
                byMaterial.computeIfAbsent(m.material(), k -> new ArrayList<>()).add(m.model());
            }
            // the same model on two materials is fine; one material for every gun keeps the pack to one replaced item
            if (byMaterial.size() > 1) {
                warnings.add("Guns use " + byMaterial.size() + " base items (" + String.join(", ", byMaterial.keySet())
                        + "): the pack replaces the look of each; another pack that also changes one of them can hide the guns");
            }
        }
        ItemDefinitions.files(mode, used).forEach((path, json) ->
                files.putIfAbsent(path, json.getBytes(StandardCharsets.UTF_8)));
        files.putIfAbsent("pack.mcmeta", mcmeta(settings.packFormat()).getBytes(StandardCharsets.UTF_8));
        byte[] zip = zip(files);
        return new Result(zip, sha1(zip), List.copyOf(used), List.copyOf(warnings), files);
    }

    /**
     * pack.mcmeta. 26.x packs name the range of formats they work with ({@code min_format}/{@code max_format});
     * {@code pack_format} is kept for older clients. 26.4 and 26.4.1 use 104 (plan R10).
     */
    static String mcmeta(int format) {
        return "{\n  \"pack\": {\n    \"description\": \"Ironroost guns\",\n    \"pack_format\": " + format
                + ",\n    \"min_format\": " + format + ",\n    \"max_format\": " + format + "\n  }\n}\n";
    }

    /** Writes the entries sorted by name, each with the same fixed time and compression. */
    static byte[] zip(Map<String, byte[]> files) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            zip.setLevel(Deflater.BEST_COMPRESSION);
            for (Map.Entry<String, byte[]> e : new TreeMap<>(files).entrySet()) {
                ZipEntry entry = new ZipEntry(e.getKey());
                entry.setTimeLocal(ENTRY_TIME);
                zip.putNextEntry(entry);
                zip.write(e.getValue());
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    static byte[] sha1(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Writes {@code bytes} to {@code zip} unless the file there already has exactly these bytes. Returns true when
     * the file was written. Written to a temporary file first and moved, so a client downloading never gets half.
     */
    public static boolean write(Path zip, byte[] bytes) throws IOException {
        if (Files.isRegularFile(zip) && java.util.Arrays.equals(Files.readAllBytes(zip), bytes)) {
            return false;
        }
        Files.createDirectories(zip.getParent());
        Path tmp = zip.resolveSibling(zip.getFileName() + ".tmp");
        Files.write(tmp, bytes);
        try {
            Files.move(tmp, zip, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, zip, StandardCopyOption.REPLACE_EXISTING);
        }
        return true;
    }
}
