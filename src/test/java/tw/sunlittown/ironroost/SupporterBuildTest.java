package tw.sunlittown.ironroost;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class SupporterBuildTest {

    private static String license(String openDate) throws Exception {
        return Files.readString(Path.of("build-support/supporter/SUPPORTER-LICENSE.txt")).replace("${open.date}", openDate);
    }

    @Test
    void anOpenBuildSaysNothing() throws Exception {
        assertEquals(Optional.empty(), SupporterBuild.notice(null));
        assertNull(SupporterBuild.class.getClassLoader().getResource(SupporterBuild.LICENSE_FILE), "only the supporter profile packs it");
    }

    @Test
    void aSupporterBuildNamesTheDayItBecomesFree() throws Exception {
        String text = license("2027-03-27");
        assertEquals(Optional.of(LocalDate.of(2027, 3, 27)), SupporterBuild.openDate(text));
        assertTrue(SupporterBuild.notice(text, LocalDate.of(2027, 3, 26)).contains("next version is out, or 2027-03-27 at the latest"));
        assertTrue(SupporterBuild.notice(text, LocalDate.of(2027, 3, 27)).contains("free software (GPL-3.0-or-later) since 2027-03-27"));
    }

    /** A jar built by hand without a date must still start. */
    @Test
    void aMissingDateIsNoError() throws Exception {
        assertTrue(SupporterBuild.notice(license("${open.date}"), LocalDate.of(2027, 1, 1)).contains("don't share it"));
    }
}
