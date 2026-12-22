package tw.sunlittown.ironroost.papi;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** The placeholders come out of PlaceholderAPI again when the plugin is disabled, once and only if they went in. */
class PlaceholderRegistrationTest {

    private final Logger logger = Logger.getAnonymousLogger();

    @Test
    void acceptedPlaceholdersAreRemovedOnce() {
        PlaceholderRegistration r = new PlaceholderRegistration();
        AtomicInteger removed = new AtomicInteger();
        assertTrue(r.add(() -> true, removed::incrementAndGet));
        r.remove(logger);
        r.remove(logger);
        assertEquals(1, removed.get());
    }

    @Test
    void refusedPlaceholdersAreLeftAlone() {
        PlaceholderRegistration r = new PlaceholderRegistration();
        AtomicInteger removed = new AtomicInteger();
        assertFalse(r.add(() -> false, removed::incrementAndGet));
        r.remove(logger);
        assertEquals(0, removed.get());
    }

    @Test
    void aFailingRemovalDoesNotStopTheDisable() {
        PlaceholderRegistration r = new PlaceholderRegistration();
        r.add(() -> true, () -> {
            throw new NoClassDefFoundError("me/clip/placeholderapi/PlaceholderAPIPlugin");
        });
        assertDoesNotThrow(() -> r.remove(logger));
    }
}
