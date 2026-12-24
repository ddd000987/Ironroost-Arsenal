package tw.sunlittown.ironroost.gun.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What every bundled style must hold, whoever makes it (build-support/gun-assets/STYLE_GUIDE.md): the same models,
 * sounds and marks as the default style, every reference leading somewhere, and shapes the plugin can move.
 */
class BundledStylesTest {

    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final Function<String, InputStream> JAR = BundledStylesTest.class.getClassLoader()::getResourceAsStream;
    private static final Map<String, PackStyle> STYLES = PackStyle.bundled(JAR);
    private static final List<String> OURS = List.of("ironroost:", "ironroost_gear:");

    private static Map<String, byte[]> files(PackStyle style) {
        return PackBuilder.builtIn(JAR, style);
    }

    private static Map<String, byte[]> modern() {
        return files(STYLES.get(PackStyle.DEFAULT));
    }

    private static JsonObject json(Map<String, byte[]> files, String path) {
        assertTrue(files.containsKey(path), path);
        return JsonParser.parseString(new String(files.get(path), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static boolean ours(String id) {
        return OURS.stream().anyMatch(id::startsWith);
    }

    /** {@code ironroost:item/x} as a file: {@code assets/ironroost/<kind>/item/x<end>}. */
    private static String file(String id, String kind, String end) {
        int colon = id.indexOf(':');
        return "assets/" + id.substring(0, colon) + "/" + kind + "/" + id.substring(colon + 1) + end;
    }

    /** The marks of an item definition and the models they show. */
    private static Map<String, JsonElement> cases(JsonObject definition) {
        Map<String, JsonElement> out = new TreeMap<>();
        for (JsonElement c : definition.getAsJsonObject("model").getAsJsonArray("cases")) {
            JsonElement when = c.getAsJsonObject().get("when");
            for (JsonElement key : when.isJsonArray() ? when.getAsJsonArray() : List.of(when)) {
                assertNull(out.put(key.getAsString(), c.getAsJsonObject().get("model")), "twice: " + key);
            }
        }
        return out;
    }

    @Test
    void aStyleWithoutAnIndexIsLeftOut() {
        Map<String, String> jar = new HashMap<>(Map.of(PackStyle.LIST,
                "made: { folder: a, title: Made }\nunfinished: { folder: b, title: Unfinished }\n", "a/index.txt", ""));
        Function<String, InputStream> resource = path -> jar.containsKey(path)
                ? new ByteArrayInputStream(jar.get(path).getBytes(StandardCharsets.UTF_8)) : null;
        assertEquals(Set.of("made"), PackStyle.bundled(resource).keySet());
        jar.put("b/index.txt", "");
        assertEquals(List.of("made", "unfinished"), List.copyOf(PackStyle.bundled(resource).keySet()));
    }

    @Test
    void theIndexAndTheCreditsListEveryFile() throws Exception {
        for (PackStyle style : STYLES.values()) {
            Path root = RESOURCES.resolve(style.root());
            Set<String> there;
            try (Stream<Path> walk = Files.walk(root)) {
                there = walk.filter(Files::isRegularFile).map(f -> root.relativize(f).toString().replace('\\', '/'))
                        .filter(f -> !f.equals("index.txt")).collect(TreeSet::new, Set::add, Set::addAll);
            }
            Set<String> index = new TreeSet<>(Files.readAllLines(root.resolve("index.txt")));
            index.removeIf(String::isBlank);
            assertEquals(there, index, style.id() + "'s index.txt");
            String credits = Files.readString(root.resolve("CREDITS.md"));
            assertEquals(List.of(), there.stream().filter(f -> !f.equals("CREDITS.md") && !credits.contains("`" + f + "`")).toList(),
                    style.id() + "'s CREDITS.md");
        }
    }

    @Test
    void everyStyleHasWhatTheDefaultOneHas() {
        Set<String> wanted = new TreeSet<>(modern().keySet());
        wanted.removeIf(path -> path.contains("/textures/") || path.endsWith(".ogg")); // those are the models' and sounds' business
        for (PackStyle style : STYLES.values()) {
            Map<String, byte[]> files = files(style);
            Set<String> missing = new TreeSet<>(wanted);
            missing.removeAll(files.keySet());
            // a style may say that it shows nothing for a gun's empty cases and bullets
            cases(json(files, "assets/minecraft/items/air.json")).forEach((mark, model) -> {
                if (mark.startsWith("ironroost:projectile/")
                        && model.getAsJsonObject().get("type").getAsString().equals("minecraft:empty")) {
                    missing.remove("assets/ironroost/models/item/" + mark.substring("ironroost:".length()) + ".json");
                }
            });
            assertEquals(Set.of(), missing, style.id() + " lacks");
            assertEquals(json(modern(), "assets/ironroost/sounds.json").keySet(),
                    json(files, "assets/ironroost/sounds.json").keySet(), style.id() + "'s sound events");
            for (String path : wanted) {
                if (path.startsWith("assets/minecraft/items/")) {
                    JsonObject theirs = json(files, path), own = json(modern(), path);
                    assertEquals(cases(own).keySet(), cases(theirs).keySet(), style.id() + " " + path);
                    assertEquals(own.getAsJsonObject("model").get("fallback"), theirs.getAsJsonObject("model").get("fallback"),
                            style.id() + " " + path + ": the item's own look must stay");
                }
            }
        }
    }

    @Test
    void everyReferenceLeadsToAFile() {
        for (PackStyle style : STYLES.values()) {
            Map<String, byte[]> files = files(style);
            List<String> broken = new ArrayList<>();
            for (String path : files.keySet()) {
                if (path.contains("/items/") && path.endsWith(".json")) {
                    models(json(files, path), id -> {
                        if (ours(id) && !files.containsKey(file(id, "models", ".json"))) {
                            broken.add(path + " -> " + id);
                        }
                    });
                } else if (path.contains("/models/") && path.endsWith(".json")) {
                    Set<String> atlases = new TreeSet<>();
                    for (String texture : textures(files, path, broken).values()) {
                        if (ours(texture) && !files.containsKey(file(texture, "textures", ".png"))) {
                            broken.add(path + " -> " + texture);
                        }
                        String name = texture.substring(texture.indexOf(':') + 1);
                        atlases.add(name.substring(0, Math.max(0, name.indexOf('/'))));
                    }
                    if (atlases.contains("item") && atlases.contains("block")) {
                        broken.add(path + ": the game refuses a model with both block/ and item/ textures");
                    }
                }
            }
            json(files, "assets/ironroost/sounds.json").entrySet().forEach(event -> {
                for (JsonElement s : event.getValue().getAsJsonObject().getAsJsonArray("sounds")) {
                    String id = s.isJsonPrimitive() ? s.getAsString() : s.getAsJsonObject().get("name").getAsString();
                    if (ours(id) && !files.containsKey(file(id, "sounds", ".ogg"))) {
                        broken.add(event.getKey() + " -> " + id);
                    }
                }
            });
            assertEquals(List.of(), broken, style.id());
        }
    }

    private static void models(JsonElement e, java.util.function.Consumer<String> found) {
        if (e.isJsonArray()) {
            e.getAsJsonArray().forEach(x -> models(x, found));
        } else if (e.isJsonObject()) {
            e.getAsJsonObject().entrySet().forEach(x -> {
                if (x.getKey().equals("model") && x.getValue().isJsonPrimitive()) {
                    found.accept(x.getValue().getAsString());
                } else {
                    models(x.getValue(), found);
                }
            });
        }
    }

    /** The textures of a model, its parents' too. */
    private static Map<String, String> textures(Map<String, byte[]> files, String path, List<String> broken) {
        Map<String, String> out = new TreeMap<>();
        String at = path;
        for (int depth = 0; depth < 10; depth++) {
            JsonObject model = json(files, at);
            if (model.has("textures")) {
                model.getAsJsonObject("textures").entrySet().forEach(t -> {
                    // {"sprite": ..., "force_translucent": true} is the long way to write a texture
                    String id = t.getValue().isJsonObject() ? t.getValue().getAsJsonObject().get("sprite").getAsString()
                            : t.getValue().getAsString();
                    if (!id.startsWith("#")) {
                        out.putIfAbsent(t.getKey(), id);
                    }
                });
            }
            if (!model.has("parent") || !ours(model.get("parent").getAsString())) {
                break;
            }
            at = file(model.get("parent").getAsString(), "models", ".json");
            if (!files.containsKey(at)) {
                broken.add(path + " -> " + at);
                break;
            }
        }
        return out;
    }

    @Test
    void theShapesAreOnesTheGameAndThePluginCanUse() {
        for (PackStyle style : STYLES.values()) {
            Map<String, byte[]> files = files(style);
            for (String path : files.keySet()) {
                if (!path.contains("/models/") || !path.endsWith(".json") || !json(files, path).has("elements")) {
                    continue;
                }
                for (JsonElement e : json(files, path).getAsJsonArray("elements")) {
                    for (String corner : List.of("from", "to")) {
                        JsonArray c = e.getAsJsonObject().getAsJsonArray(corner);
                        for (JsonElement n : c) {
                            assertTrue(n.getAsDouble() >= -16 && n.getAsDouble() <= 32, style.id() + " " + path + ": " + c);
                        }
                    }
                }
            }
            for (String turret : List.of("rapid", "machine_gun", "siege", "slowness", "healing")) {
                for (String part : List.of("_base", "_shell")) { // the plugin shows these small and low; the model undoes it
                    String path = "assets/ironroost/models/item/turret/" + turret + part + ".json";
                    assertEquals(numbers(json(modern(), path)), numbers(json(files, path)), style.id() + " " + path + ": display.fixed");
                }
            }
        }
    }

    private static List<Double> numbers(JsonObject model) {
        JsonObject fixed = model.getAsJsonObject("display").getAsJsonObject("fixed");
        List<Double> out = new ArrayList<>();
        for (String key : List.of("rotation", "translation", "scale")) {
            if (fixed.has(key)) {
                fixed.getAsJsonArray(key).forEach(n -> out.add(n.getAsDouble()));
            }
        }
        return out;
    }
}
