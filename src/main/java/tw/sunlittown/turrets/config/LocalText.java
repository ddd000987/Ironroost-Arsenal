package tw.sunlittown.turrets.config;

import net.kyori.adventure.text.Component;

/**
 * A placeholder value that comes from the language file, such as a turret type's name. {@link Lang} turns it
 * into text when the message is built.
 */
@FunctionalInterface
public interface LocalText {

    Component in(Lang lang);

    /** A text that reads the same in every language. */
    static LocalText of(Component c) {
        return lang -> c;
    }

    /** A key from the language files, with placeholders. */
    static LocalText key(String key, Object... placeholders) {
        return lang -> lang.get(key, placeholders);
    }
}
