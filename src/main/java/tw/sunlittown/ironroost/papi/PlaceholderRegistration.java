package tw.sunlittown.ironroost.papi;

import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

/**
 * Remembers whether the placeholders went into PlaceholderAPI, so they are taken out again exactly once when the
 * plugin is disabled. Names none of PlaceholderAPI's classes, so it works on servers without it.
 */
public final class PlaceholderRegistration {

    private Runnable remover;

    /** Registers; {@code unregister} is kept for {@link #remove} only when PlaceholderAPI accepted. */
    public boolean add(BooleanSupplier register, Runnable unregister) {
        boolean ok = register.getAsBoolean();
        if (ok) {
            remover = unregister;
        }
        return ok;
    }

    /** Takes the placeholders out again; never throws, so disabling carries on. */
    public void remove(Logger logger) {
        Runnable r = remover;
        remover = null;
        if (r == null) {
            return;
        }
        try {
            r.run();
        } catch (LinkageError | RuntimeException e) {
            logger.warning("Could not remove the PlaceholderAPI placeholders (" + e + ")");
        }
    }
}
