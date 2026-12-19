package tw.sunlittown.ironroost.config;

import java.util.ArrayList;
import java.util.List;

/**
 * The problems found while reading the plugin's files. Every problem is a line for the server owner; some are
 * also <em>errors</em>: something in a file could not be used as written (a file that can't be read, a file
 * that is skipped, a missing reference). A reload with errors is refused and the running settings stay
 * (see {@code TurretsCore#reload}). The rest are warnings: a value was out of range and a safe one is used.
 *
 * <p>It is a plain {@code List<String>} so the many readers that only add warnings need no change; readers
 * that find an error call {@link #error(List, String)}.
 */
public final class ConfigProblems extends ArrayList<String> {

    private final List<String> errors = new ArrayList<>();

    /** Adds an error: to {@code problems}, and to its error list when it is a {@link ConfigProblems}. */
    public static void error(List<String> problems, String message) {
        if (problems instanceof ConfigProblems c) {
            c.errors.add(message);
        }
        problems.add(message);
    }

    /**
     * A problem in the format every new reader uses: the file, the key path, the wrong value and how to fix it,
     * for example {@code turrets/sniper.yml weapon: 'lazer' is not a weapon in weapons/ (use one of: burst, siege)}.
     */
    public static String format(String file, String path, Object value, String fix) {
        StringBuilder sb = new StringBuilder(file);
        if (path != null && !path.isEmpty()) {
            sb.append(' ').append(path);
        }
        sb.append(": ");
        if (value != null) {
            sb.append('\'').append(value).append("' ");
        }
        return sb.append(fix).toString();
    }

    public boolean hasErrors() {
        return !errors.isEmpty();
    }

    public List<String> errors() {
        return List.copyOf(errors);
    }
}
