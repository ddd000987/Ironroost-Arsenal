package tw.sunlittown.ironroost.gun;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.pack.PackBuilder;
import tw.sunlittown.ironroost.gun.scope.ZoomMethod;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Edge cases of recoil, scopes and the bundled guns. */
class ScopeAndPackEdgeCasesTest {

    @TempDir
    Path dir;
    private GunWorld active;

    @org.junit.jupiter.api.AfterEach
    void stopCore() {
        if (active != null) active.core.stop();
    }

    /**
     * Paper calls PluginDisableEvent before it switches the plugin off, so PacketEvents still says it is enabled there.
     * The zooms must end through it (its API still works), but it must not be picked again: before the fix the method
     * stayed "packetevents" after PacketEvents was gone, and scopes stopped zooming at all until a reload.
     */
    @Test
    void packetEventsInItsDisableEventEndsTheZoomsAndIsNotPickedAgain() {
        ShotWorld s = new ShotWorld(dir);
        active = s.w;
        s.w.port().packetEvents = true;
        s.w.core.turrets().reload();
        assertEquals(ZoomMethod.PACKETEVENTS, s.w.guns().scoping().method());
        s.hold("rifle");
        ScopeTest.scopeKey(s);
        assertEquals(1.5, ScopeTest.view(s));

        s.w.guns().zoomPluginChanged(true); // the disable event: PacketEvents still counts as installed and enabled
        assertEquals(0.0, ScopeTest.view(s), "no view stays zoomed");
        assertEquals("Ann:0.0:packetevents", s.w.port().zoomCalls.getLast(), "ended through PacketEvents while it still works");
        assertEquals(ZoomMethod.ATTRIBUTE, s.w.guns().scoping().method(), "and not chosen again although it still says enabled");

        s.tick();
        ScopeTest.scopeKey(s);
        assertEquals("Ann:1.5:attribute", s.w.port().zoomCalls.getLast(), "the next zoom uses the fallback");

        s.w.guns().zoomPluginChanged(false); // switched on again
        assertEquals(ZoomMethod.PACKETEVENTS, s.w.guns().scoping().method());
        assertEquals("Ann:0.0:attribute", s.w.port().zoomCalls.getLast(), "the slowdown is taken off first");
    }

    @Test
    void theBukkitPortDoesNotKeepPacketEventsWhileItIsLeaving() {
        assertTrue(BukkitGunPort.packetEventsUsable(plugin(true), false));
        assertFalse(BukkitGunPort.packetEventsUsable(plugin(true), true), "in its disable event it is still enabled");
        assertFalse(BukkitGunPort.packetEventsUsable(plugin(false), false));
        assertFalse(BukkitGunPort.packetEventsUsable(null, false));
    }

    /**
     * The resource pack the plugin builds with the bundled guns (the one players install themselves, D7): a 26.4 pack
     * (format 104) whose definitions of the guns' base items pick the gun models by the custom model data string and fall
     * back to the vanilla item, so players without it see that item; every model and texture it names is inside.
     * With {@code -Dironroost.dumpPack=<file>} the zip is also written there (to check the exported copy).
     */
    @Test
    void theBundledPackIsAValid264PackWithEachGunsVanillaItemAsFallback() throws Exception {
        GunWorld w = PackWorld.start(dir, "delivery: none", "theme: modern");
        active = w;
        PackBuilder.Result built = w.guns().pack().built();
        String dump = System.getProperty("ironroost.dumpPack");
        if (dump != null && !dump.isBlank()) {
            Files.write(Path.of(dump), built.bytes());
        }
        Map<String, byte[]> files = built.entries();

        JsonObject pack = json(files, "pack.mcmeta").getAsJsonObject("pack");
        assertEquals(104, pack.get("pack_format").getAsInt());
        assertEquals(104, pack.get("min_format").getAsInt());
        assertEquals(104, pack.get("max_format").getAsInt());

        // the bundled guns have vanilla base items (spears; some are shared); each
        // base item's definition picks the gun model by the custom model data string and falls back to that item
        TreeSet<String> guns = new TreeSet<>();
        List<String> textures = new ArrayList<>();
        int definitions = 0;
        for (String path : files.keySet()) {
            if (!path.startsWith("assets/minecraft/items/")) {
                continue;
            }
            // The unit selectors have special vanilla fallbacks, checked separately by AssetCreditsTest.
            if (List.of("assets/minecraft/items/crossbow.json", "assets/minecraft/items/dispenser.json",
                    "assets/minecraft/items/golden_apple.json", "assets/minecraft/items/blue_ice.json",
                    "assets/minecraft/items/air.json", "assets/minecraft/items/player_head.json",
                    "assets/minecraft/items/lightning_rod.json", "assets/minecraft/items/tnt.json",
                    "assets/minecraft/items/bundle.json", "assets/minecraft/items/green_bundle.json").contains(path)) {
                continue;
            }
            String base = path.substring("assets/minecraft/items/".length(), path.length() - ".json".length());
            JsonObject def = json(files, path);
            JsonObject model = def.getAsJsonObject("model");
            // the pictures of menu buttons are MenuArtTest's
            List<JsonElement> cases = model.getAsJsonArray("cases").asList().stream().filter(c -> !c.getAsJsonObject()
                    .get("when").getAsString().startsWith("ironroost:menu/")).toList();
            if (cases.isEmpty()) {
                continue;
            }
            assertFalse(def.get("hand_animation_on_swap").getAsBoolean());
            assertEquals("minecraft:select", model.get("type").getAsString());
            assertEquals("minecraft:custom_model_data", model.get("property").getAsString());
            JsonObject fallback = model.getAsJsonObject("fallback");
            if (base.endsWith("_spear")) { // the game draws a spear in the hand with another model than its icon
                assertEquals("minecraft:item/" + base + "_in_hand", fallback.getAsJsonObject("fallback").get("model").getAsString());
                fallback = fallback.getAsJsonArray("cases").get(0).getAsJsonObject().getAsJsonObject("model");
            }
            // a chest is drawn by the game itself ("special"), on a base model of its own
            boolean special = fallback.get("type").getAsString().equals("minecraft:special");
            String plain = fallback.get(special ? "base" : "model").getAsString();
            // ammo, turret and drone items have definitions too (InventoryArtTest checks their models)
            if (cases.stream().allMatch(c -> c.getAsJsonObject().get("when")
                    .getAsString().startsWith("ironroost:gear/"))) {
                assertTrue(plain.equals("minecraft:item/" + base) || plain.equals("minecraft:block/" + base),
                        "players without the pack see the plain " + base + ", not " + plain);
                continue;
            }
            definitions++;
            assertEquals("minecraft:model", fallback.get("type").getAsString());
            assertEquals("minecraft:item/" + base, plain, "players without the pack see the plain " + base);
            for (JsonElement c : cases) {
                String when = c.getAsJsonObject().get("when").getAsString();
                if (when.startsWith("ironroost:gear/") || when.startsWith("ironroost:projectile/")) {
                    continue; // an ammo item or a projectile on the same base item as a gun
                }
                JsonObject chosen = c.getAsJsonObject().getAsJsonObject("model");
                if (chosen.get("type").getAsString().equals("minecraft:select")) {
                    // a gun with state models picks one by the second string, its own model without one
                    assertEquals(1, chosen.get("index").getAsInt());
                    assertEquals("minecraft:custom_model_data", chosen.get("property").getAsString());
                    for (JsonElement sc : chosen.getAsJsonArray("cases")) {
                        String stateModel = sc.getAsJsonObject().getAsJsonObject("model").get("model").getAsString();
                        assertTrue(files.containsKey("assets/ironroost/models/" + stateModel.substring("ironroost:".length()) + ".json"),
                                stateModel + " is in the pack");
                    }
                    chosen = chosen.getAsJsonObject("fallback");
                }
                String id = chosen.get("model").getAsString();
                assertEquals("ironroost:item/gun/" + when.substring("ironroost:".length()), id);
                assertTrue(guns.add(when), when + " is on one base item only");
                JsonObject m = json(files, "assets/ironroost/models/" + id.substring("ironroost:".length()) + ".json");
                for (Map.Entry<String, JsonElement> t : m.getAsJsonObject("textures").entrySet()) {
                    textures.add(t.getValue().getAsString());
                }
            }
        }
        assertEquals(14, definitions, "seven spears for ten guns, and one item for each of the other seven");
        assertEquals(new TreeSet<>(List.of("ironroost:lmg", "ironroost:pistol", "ironroost:rifle", "ironroost:shotgun",
                "ironroost:sniper", "ironroost:smg", "ironroost:grenade", "ironroost:rocket-launcher",

                "ironroost:stim", "ironroost:emp-grenade", "ironroost:flashbang", "ironroost:cluster-grenade",
                "ironroost:airstrike", "ironroost:revolver", "ironroost:marksman-rifle", "ironroost:rivet-gun",
                "ironroost:guided-launcher")), guns,
                "every bundled gun, sniper, lmg, grenade and rocket launcher included, and the other weapons");
        for (String t : textures) {
            String path = t.contains(":") ? t.replace(":", "/textures/") : "minecraft/textures/" + t;
            assertTrue(files.containsKey("assets/" + path + ".png"), "texture " + t + " is in the pack");
        }
        JsonObject sounds = json(files, "assets/ironroost/sounds.json");
        for (String gun : List.of("sniper", "lmg")) {
            for (String effect : List.of("shoot", "empty", "reload-start", "reload-finish")) {
                JsonArray list = sounds.getAsJsonObject("gun." + gun + "." + effect).getAsJsonArray("sounds");
                assertFalse(list.isEmpty(), gun + " " + effect);
            }
        }
    }

    static JsonObject json(Map<String, byte[]> files, String path) {
        byte[] b = files.get(path);
        assertTrue(b != null, path + " is in the pack");
        return JsonParser.parseString(new String(b, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    static Plugin plugin(boolean enabled) {
        return (Plugin) Proxy.newProxyInstance(ScopeAndPackEdgeCasesTest.class.getClassLoader(), new Class<?>[] {Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isEnabled" -> enabled;
                    case "getName" -> "packetevents";
                    case "hashCode" -> 0;
                    case "equals" -> proxy == args[0];
                    case "toString" -> "packetevents";
                    default -> null;
                });
    }
}
