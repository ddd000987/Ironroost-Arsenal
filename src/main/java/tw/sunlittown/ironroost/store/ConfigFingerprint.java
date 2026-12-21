package tw.sunlittown.ironroost.store;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * A short code for the files that must be the same on every server sharing a database (ammo.yml, weapons/,
 * drones/, turrets/, guns/), and one per file, so servers can tell each other apart and say which files differ. Line
 * endings don't count (a file copied between Windows and Linux is the same file). config.yml, languages and
 * menus are each server's own and don't count either.
 */
public record ConfigFingerprint(String hash, Map<String, String> files) {

    public static final List<String> FOLDERS = List.of("weapons", "drones", "turrets", "guns");
    public static final List<String> FILES = List.of("ammo.yml");

    public ConfigFingerprint {
        files = java.util.Collections.unmodifiableMap(new TreeMap<>(files));
    }

    public static ConfigFingerprint compute(Path dataFolder) throws IOException {
        Map<String, String> files = new TreeMap<>();
        for (String f : FILES) {
            Path p = dataFolder.resolve(f);
            if (Files.isRegularFile(p)) {
                files.put(f, hashFile(p));
            }
        }
        for (String folder : FOLDERS) {
            Path d = dataFolder.resolve(folder);
            if (!Files.isDirectory(d)) {
                continue;
            }
            try (Stream<Path> list = Files.list(d)) {
                for (Path p : list.filter(x -> x.toString().endsWith(".yml") && Files.isRegularFile(x)).sorted().toList()) {
                    files.put(folder + "/" + p.getFileName(), hashFile(p));
                }
            }
        }
        return new ConfigFingerprint(hash(encode(files)), files);
    }

    private static String hashFile(Path p) throws IOException {
        String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n');
        return hash(text).substring(0, 16);
    }

    static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** One line per file: {@code path=hash}. */
    public static String encode(Map<String, String> files) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : new TreeMap<>(files).entrySet()) {
            b.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        }
        return b.toString();
    }

    public static Map<String, String> decode(String text) {
        Map<String, String> out = new TreeMap<>();
        if (text != null) {
            for (String line : text.split("\n")) {
                int eq = line.lastIndexOf('=');
                if (eq > 0) {
                    out.put(line.substring(0, eq), line.substring(eq + 1));
                }
            }
        }
        return out;
    }

    /** The files that are different, or only on one side, in name order. */
    public List<String> differences(Map<String, String> other) {
        Set<String> names = new TreeSet<>(files.keySet());
        names.addAll(other.keySet());
        List<String> out = new ArrayList<>();
        for (String n : names) {
            if (!java.util.Objects.equals(files.get(n), other.get(n))) {
                out.add(n);
            }
        }
        return out;
    }
}
