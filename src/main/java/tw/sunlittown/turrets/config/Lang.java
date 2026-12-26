package tw.sunlittown.turrets.config;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The texts of one language, read from {@code lang/<code>.yml}. Texts use MiniMessage. Values passed in as
 * placeholders (names, numbers) are inserted as plain text, so a player name can never add colours or click
 * actions; a {@link LocalText} placeholder is turned into text in this language first.
 * <p>
 * A key missing from the server's file is looked up in the bundled file of the same language, then in the
 * fallback language (English), so a half-translated file still works.
 * <p>
 * The names and lore of guns, ammo, turrets, drones and the drone controller are sent as translatable text: a player's resource pack may
 * say what they read, and without one they read the text from the file.
 */
public final class Lang {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    /** The names and lore a resource pack may replace with its own texts. */
    private static final Pattern PACK_TEXT =
            Pattern.compile("((gun-types|ammo-items|turret-types|drone-types)\\.[^.]+|drone\\.controller-item)\\.(name|lore)");
    private static final Pattern SECTION_CODE = Pattern.compile("(?i)§[0-9a-fk-orx]");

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
        Component text = parse(raw(key), resolve(placeholders));
        return PACK_TEXT.matcher(key).matches() && has(key) ? packText(key, text) : text;
    }

    /** Like {@link #get} but without italics, for item names and lore. */
    public Component item(String key, Object... placeholders) {
        return noItalic(get(key, placeholders));
    }

    public List<Component> itemList(String key, Object... placeholders) {
        Object[] ph = resolve(placeholders);
        List<Component> out = new ArrayList<>();
        boolean packed = PACK_TEXT.matcher(key).matches();
        for (String line : rawList(key)) {
            Component text = parse(line, ph);
            out.add(noItalic(packed ? packText(key + "." + (out.size() + 1), text) : text));
        }
        return out;
    }

    /**
     * A text a resource pack may replace: a translatable component with the key {@code ironroost.<key>}, whose
     * fallback (what a player without such a pack reads) is the server's own text. A text of one style keeps it on the
     * component, so a pack's text has it too. A line of several styles carries them as section codes in the fallback,
     * over the style of its first part.
     */
    private static Component packText(String key, Component text) {
        List<TextComponent> parts = new ArrayList<>();
        if (!flatten(text, Style.empty(), parts)) {
            return text; // holds something a fallback string can't carry
        }
        Style base = parts.isEmpty() ? Style.empty() : parts.getFirst().style();
        if (parts.stream().anyMatch(p -> p.color() == null)) {
            base = base.color(null);
        }
        StringBuilder fallback = new StringBuilder();
        Style last = base;
        for (TextComponent part : parts) {
            if (!part.style().equals(last)) {
                last = part.style();
                fallback.append(codes(last, base));
            }
            fallback.append(part.content());
        }
        return Component.translatable("ironroost." + key).fallback(fallback.toString()).style(base);
    }

    /** Adds the pieces of a text with their whole style; false when a part of it is not plain text. */
    private static boolean flatten(Component c, Style inherited, List<TextComponent> out) {
        if (!(c instanceof TextComponent t)) {
            return false;
        }
        Style style = inherited.merge(t.style());
        if (!t.content().isEmpty()) {
            out.add(Component.text(t.content(), style));
        }
        for (Component child : t.children()) {
            if (!flatten(child, style, out)) {
                return false;
            }
        }
        return true;
    }

    /** The section codes that switch a fallback line to {@code style}; {@code §r} goes back to the component's own. */
    private static String codes(Style style, Style base) {
        if (style.equals(base)) {
            return "§r";
        }
        String marked = LegacyComponentSerializer.legacySection().serialize(Component.text("_", style));
        String codes = marked.substring(0, marked.indexOf('_'));
        return style.color() == null ? "§r" + codes : codes;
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
        Object[] ph = plainNames(resolve(placeholders));
        to.sendMessage(parse(raw("prefix"), ph).append(parse(text, ph)));
    }

    /** A text for the chat or the action bar: names in it take the colour the text gives them, not their own. */
    public Component message(String key, Object... placeholders) {
        return parse(raw(key), plainNames(resolve(placeholders)));
    }

    /** Placeholders holding the name of a unit, weapon or item. Others (a price, a state) keep their colours. */
    private static final Set<String> NAMES = Set.of("type", "gun", "item", "ammo", "main", "off", "old", "name");

    private static Object[] plainNames(Object[] placeholders) {
        Object[] out = placeholders;
        for (int i = 1; i < placeholders.length; i += 2) {
            if (placeholders[i] instanceof Component c && NAMES.contains(String.valueOf(placeholders[i - 1]))) {
                if (out == placeholders) {
                    out = placeholders.clone();
                }
                out[i] = uncoloured(c);
            }
        }
        return out;
    }

    private static Component uncoloured(Component c) {
        return c.color(null).children(c.children().stream().map(Lang::uncoloured).toList());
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

    /** Texts read before, the ones used last at the end: numbers over targets show the same few again and again. */
    private static final int KNOWN_TEXTS = 1024;
    private static final Map<List<String>, Component> KNOWN = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<List<String>, Component> eldest) {
            return size() > KNOWN_TEXTS;
        }
    });

    /** MiniMessage text with plain placeholders. {@link LocalText} values must be resolved first. */
    public static Component parse(String text, Object... placeholders) {
        String[] key = new String[placeholders.length + 1];
        key[0] = text;
        for (int i = 0; i < placeholders.length; i++) {
            if (placeholders[i] instanceof Component) {
                return read(text, placeholders);
            }
            key[i + 1] = String.valueOf(placeholders[i]);
        }
        List<String> known = List.of(key);
        Component c = KNOWN.get(known);
        if (c == null) {
            c = read(text, placeholders);
            KNOWN.put(known, c);
        }
        return c;
    }

    private static Component read(String text, Object... placeholders) {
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

    /** Text with all formatting removed, for placeholders, logs and tests. */
    public static String plain(Component c) {
        String text = PlainTextComponentSerializer.plainText().serialize(c);
        return text.indexOf('§') < 0 ? text : SECTION_CODE.matcher(text).replaceAll("");
    }
}
