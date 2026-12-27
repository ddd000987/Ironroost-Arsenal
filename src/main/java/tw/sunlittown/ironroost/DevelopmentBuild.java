package tw.sunlittown.ironroost;

import java.util.Optional;

/**
 * Tells a development build (version 1.1.0-dev.1) from a final version. Members get development builds under
 * MEMBER-LICENSE.txt until the final version is out. It is only told to the owner: nothing is checked, locked or sent
 * anywhere.
 */
final class DevelopmentBuild {

    private static final String MARK = "-dev.";

    private DevelopmentBuild() {
    }

    /** The line for the console, or empty for a final version. */
    static Optional<String> notice(String version) {
        int mark = version.indexOf(MARK);
        if (mark < 0) {
            return Optional.empty();
        }
        String finalVersion = version.substring(0, mark);
        return Optional.of("Development build " + version + " for members: thank you! It can have bugs, so keep a backup. "
                + "Please don't share it before " + finalVersion + " is released: then it becomes free software (GPL-3.0-or-later).");
    }
}
