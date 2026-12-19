package tw.sunlittown.ironroost.hooks;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Small helpers for hooks that call another plugin through reflection. */
final class Reflect {

    private Reflect() {
    }

    /** Calls the method; an exception thrown by the plugin comes out as-is (unwrapped). */
    static Object call(Method m, Object target, Object... args) throws ReflectiveOperationException {
        try {
            return m.invoke(target, args);
        } catch (InvocationTargetException e) {
            Throwable c = e.getCause();
            if (c instanceof RuntimeException r) {
                throw r;
            }
            if (c instanceof Error err) {
                throw err;
            }
            throw e;
        }
    }
}
