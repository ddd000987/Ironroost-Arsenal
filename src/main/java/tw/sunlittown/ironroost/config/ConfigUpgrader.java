package tw.sunlittown.ironroost.config;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Brings an older plugin folder up to the layout this version reads, using {@code config-version} in
 * config.yml. Each step changes only what moved (a folder, a renamed key); new settings are added later by
 * the usual "add what's missing" pass, which never changes a value the server owner set.
 *
 * <ul>
 *   <li>no {@code config-version}: Ironroost 0.1.0 and 0.2.0 (turret types in {@code types/}, choosing how they
 *       fire with {@code attack:})</li>
 *   <li>1: weapons in {@code weapons/}, turret types in {@code turrets/} naming one with {@code weapon:}</li>
 * </ul>
 */
public final class ConfigUpgrader {

    public static final String KEY = "config-version";
    public static final int CURRENT = 1;

    private static final Pattern ATTACK = Pattern.compile("(?m)^attack:([ \\t]*)(.*)$");

    private ConfigUpgrader() {
    }

    /**
     * Runs the steps from the file's version up to {@link #CURRENT} and sets the version. Returns true when
     * {@code config} changed and must be saved. Notes for the console go to {@code info}; anything the owner
     * should check goes to {@code problems}.
     */
    public static boolean upgrade(Path dataFolder, YamlConfiguration config, List<String> problems, Consumer<String> info) {
        int version;
        if (!config.contains(KEY, true)) {
            version = 0;
        } else if (config.isInt(KEY)) {
            version = config.getInt(KEY);
        } else {
            problems.add(ConfigProblems.format("config.yml", KEY, config.get(KEY),
                    "is not a whole number; it is set to " + CURRENT + ". Leave this value as the plugin writes it"));
            config.set(KEY, CURRENT);
            return true;
        }
        if (version > CURRENT) {
            problems.add(ConfigProblems.format("config.yml", KEY, version,
                    "is from a newer Ironroost (this one reads up to " + CURRENT + "); settings it added may be ignored."
                            + " Use the newer plugin again, or keep a backup before going back"));
            return false;
        }
        if (version == CURRENT) {
            return false;
        }
        if (version < 1) {
            moveTypesToTurrets(dataFolder, problems, info);
        }
        config.set(KEY, CURRENT);
        info.accept("config.yml: updated the layout from version " + Math.max(0, version) + " to " + CURRENT + ".");
        return true;
    }

    /** Step to 1: {@code types/} becomes {@code turrets/}, and {@code attack: x} becomes {@code weapon: x}. */
    static void moveTypesToTurrets(Path dataFolder, List<String> problems, Consumer<String> info) {
        Path types = dataFolder.resolve("types");
        Path turrets = dataFolder.resolve("turrets");
        if (Files.isDirectory(types)) {
            List<String> moved = new ArrayList<>();
            try (Stream<Path> files = Files.list(types)) {
                Files.createDirectories(turrets);
                for (Path f : files.filter(p -> p.toString().endsWith(".yml")).sorted().toList()) {
                    Path target = turrets.resolve(f.getFileName().toString());
                    if (Files.exists(target)) {
                        problems.add(ConfigProblems.format("types/" + f.getFileName(), null, null,
                                "was not moved because turrets/" + f.getFileName() + " already exists; compare the two and delete the one you don't want"));
                        continue;
                    }
                    String text = Files.readString(f, StandardCharsets.UTF_8);
                    Files.writeString(target, renameAttack(text), StandardCharsets.UTF_8);
                    Files.delete(f);
                    moved.add(f.getFileName().toString());
                }
            } catch (IOException e) {
                problems.add("Moving the turret files from types/ to turrets/ failed: " + e.getMessage()
                        + ". Move them by hand and change attack: to weapon: in each");
            }
            try (Stream<Path> left = Files.list(types)) {
                if (left.findAny().isEmpty()) {
                    Files.delete(types);
                }
            } catch (IOException ignored) {
                // a folder with other files in it stays
            }
            if (!moved.isEmpty()) {
                info.accept("Moved " + moved.size() + " turret type file(s) from types/ to turrets/ (" + String.join(", ", moved)
                        + "); attack: is now weapon: and names a file in weapons/.");
            }
        }
        Path oldMarker = dataFolder.resolve("data").resolve("bundled-types.txt");
        Path newMarker = dataFolder.resolve("data").resolve("bundled-turrets.txt");
        try {
            if (Files.exists(oldMarker) && !Files.exists(newMarker)) {
                Files.move(oldMarker, newMarker);
            }
        } catch (IOException e) {
            problems.add("data/bundled-types.txt could not be renamed to bundled-turrets.txt: " + e.getMessage());
        }
    }

    /**
     * {@code attack: burst} becomes {@code weapon: burst}: the bundled weapons have the ids the old attacks had,
     * and the rest of an old type file overrides the weapon's values, so the turret fires as before.
     */
    static String renameAttack(String text) {
        Matcher m = ATTACK.matcher(text);
        if (!m.find() || Pattern.compile("(?m)^weapon:").matcher(text).find()) {
            return text;
        }
        return m.replaceFirst("weapon:" + Matcher.quoteReplacement(m.group(1) + m.group(2)));
    }
}
