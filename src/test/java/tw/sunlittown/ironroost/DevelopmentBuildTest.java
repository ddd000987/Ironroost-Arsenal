package tw.sunlittown.ironroost;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DevelopmentBuildTest {

    @Test
    void aFinalVersionSaysNothing() {
        assertEquals(Optional.empty(), DevelopmentBuild.notice("1.1.0"));
        assertNull(DevelopmentBuild.class.getClassLoader().getResource("MEMBER-LICENSE.txt"), "only the member profile packs it");
    }

    @Test
    void aDevelopmentBuildNamesTheVersionThatMakesItFree() {
        String notice = DevelopmentBuild.notice("1.1.0-dev.2").orElseThrow();
        assertTrue(notice.contains("Development build 1.1.0-dev.2"), notice);
        assertTrue(notice.contains("before 1.1.0 is released"), notice);
        assertTrue(notice.contains("backup"), notice);
    }
}
