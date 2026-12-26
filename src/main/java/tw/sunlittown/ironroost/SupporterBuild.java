package tw.sunlittown.ironroost;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * Tells a supporter build from an open one. Only a supporter build (Maven profile {@code supporter}) carries
 * {@value #LICENSE_FILE}, whose open date says when that version becomes free software at the latest. It is only told to the owner:
 * nothing is checked, locked or sent anywhere.
 */
final class SupporterBuild {

    static final String LICENSE_FILE = "SUPPORTER-LICENSE.txt";
    private static final String OPEN_DATE = "Open date:";

    private SupporterBuild() {
    }

    /** The line for the console, or empty for an open build. {@code license} is the packed license file, or null. */
    static Optional<String> notice(InputStream license) throws IOException {
        if (license == null) {
            return Optional.empty();
        }
        String text;
        try (license) {
            text = new String(license.readAllBytes(), StandardCharsets.UTF_8);
        }
        return Optional.of(notice(text, LocalDate.now(ZoneOffset.UTC)));
    }

    static String notice(String license, LocalDate today) {
        LocalDate open = openDate(license).orElse(null);
        if (open == null) {
            return "Supporter build: please don't share it. Its terms are in " + LICENSE_FILE + " inside the jar.";
        }
        return today.isBefore(open)
                ? "Supporter build: thank you! Please don't share it before the next version is out, or " + open
                        + " at the latest: then this version becomes free software (GPL-3.0-or-later)."
                : "Supporter build: this version has been free software (GPL-3.0-or-later) since " + open + ".";
    }

    static Optional<LocalDate> openDate(String license) {
        return license.lines().filter(l -> l.startsWith(OPEN_DATE)).findFirst().flatMap(l -> {
            try {
                return Optional.of(LocalDate.parse(l.substring(OPEN_DATE.length()).trim()));
            } catch (DateTimeParseException e) {
                return Optional.empty();
            }
        });
    }
}
