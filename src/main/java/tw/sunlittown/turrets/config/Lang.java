package tw.sunlittown.turrets.config;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.List;

/**
 * The texts of one language, read from {@code lang/<code>.yml}. Texts use MiniMessage. Values passed in as
 * placeholders (names, numbers) are inserted as plain text, so a player name can never add colours or click
 * actions; a {@link LocalText} placeholder is turned into text in this language first.
 * <p>
 * A key missing from the server's file is looked up in the bundled file of the same language, then in the
 * fallback language (English), so a half-translated file still works.
 */
public final class Lang {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final String code;
    private final List<YamlConfiguration> chain;

    /** A language made from a file and its bundled defaults, for tests and emergencies. */
    public Lang(YamlConfiguration file, YamlConfiguration bundled) {
        this("custom", List.of(file, bundled));
    }

    Lang(String code, List<YamlConfiguration> chain) {
        this.code = code;
        this.chain = List.copyOf(chain);
    }

    /** The language code, as the file is named (for example "en_us"). */
    public String code() { return code; }

    /** The raw MiniMessage text of a key, or the key itself in red if no file has it. */
    public String raw(String key) {
        for (YamlConfiguration y : chain) {
            String s = y.isList(key) ? null : y.getString(key);
            if (s != null) {
                return s;
            }
        }
        return "<red>" + key;
    }

    public List<String> rawList(String key) {
        for (YamlConfiguration y : chain) {
            if (y.isList(key)) {
                return y.getStringList(key);
            }
            String single = y.getString(key);
            if (single != null) {
                return single.isEmpty() ? List.of() : List.of(single);
            }
        }
        return List.of();
    }

    public boolean has(String key) {
        for (YamlConfiguration y : chain) {
            if (y.contains(key)) {
                return true;
            }
        }
        return false;
    }

    /** A text with placeholders given as name, value, name, value… */
    public Component get(String key, Object... placeholders) {
        return parse(raw(key), resolve(placeholders));
    }

    /** Like {@link #get} but without italics, for item names and lore. */
    public Component item(String key, Object... placeholders) {
        return noItalic(get(key, placeholders));
    }

    public List<Component> itemList(String key, Object... placeholders) {
        Object[] ph = resolve(placeholders);
        List<Component> out = new ArrayList<>();
        for (String line : rawList(key)) {
            out.add(noItalic(parse(line, ph)));
        }
        return out;
    }

    /** One line of MiniMessage text (for example from {@link #rawList}) with this language's placeholders. */
    public Component line(String text, Object... placeholders) {
        return parse(text, resolve(placeholders));
    }

    /**
     * Sends {@code prefix} + the text. An empty text sends nothing, so a server can switch a message off.
     */
    public void send(Audience to, String key, Object... placeholders) {
        String text = raw(key);
        if (text.isEmpty()) {
            return;
        }
        Object[] ph = resolve(placeholders);
        to.sendMessage(parse(raw("prefix"), ph).append(parse(text, ph)));
    }

    /** The name of a turret type: its own display-name if the type file sets one, else this language's. */
    public Component typeName(TurretType type) {
        if (type == null) {
            return Component.empty();
        }
        if (type.displayName() != null && !type.displayName().isBlank()) {
            return parse(type.displayName());
        }
        String key = "turret-types." + type.id() + ".name";
        return has(key) ? get(key) : Component.text(type.id());
    }

    /** The description of a turret type: its own lore if the type file sets one, else this language's. */
    public List<Component> typeLore(TurretType type) {
        if (type.lore() != null) {
            return type.lore().stream().map(l -> noItalic(parse(l))).toList();
        }
        return itemList("turret-types." + type.id() + ".lore");
    }

    /** A turret type's name as a placeholder, turned into text when the message is built. */
    public static LocalText typeLabel(TurretType type) {
        return l -> l.typeName(type);
    }

    private Object[] resolve(Object[] placeholders) {
        Object[] out = placeholders;
        for (int i = 1; i < placeholders.length; i += 2) {
            if (placeholders[i] instanceof LocalText t) {
                if (out == placeholders) {
                    out = placeholders.clone();
                }
                out[i] = t.in(this);
            }
        }
        return out;
    }

    /** MiniMessage text with plain placeholders. {@link LocalText} values must be resolved first. */
    public static Component parse(String text, Object... placeholders) {
        if (placeholders.length == 0) {
            return MM.deserialize(text);
        }
        TagResolver.Builder b = TagResolver.builder();
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            Object value = placeholders[i + 1];
            String name = String.valueOf(placeholders[i]);
            if (value instanceof Component c) {
                b.resolver(Placeholder.component(name, c));
            } else {
                b.resolver(Placeholder.unparsed(name, String.valueOf(value)));
            }
        }
        return MM.deserialize(text, b.build());
    }

    public static Component noItalic(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /** Text with all formatting removed, for logs and tests. */
    public static String plain(Component c) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(c);
    }
}
