package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tw.sunlittown.ironroost.api.event.GunHitEvent;
import tw.sunlittown.ironroost.api.event.GunShootEvent;
import tw.sunlittown.turrets.testkit.FakePlatform;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every bundled weapon, one row each. Each loads cleanly, has its model, sounds, names in both bundled
 * languages, its own vanilla look and a shop entry; each use goes through the one shared use path (another plugin can
 * stop it before anything is used up) and takes exactly what that weapon uses (a round, one item of the stack, or
 * nothing for a knife); and every damage it deals goes through the shared hit path ({@code GunHitEvent} before the
 * server's damage). No weapon has an ammo or damage path of its own: the source check at the end makes sure only the
 * shared classes take items, take rounds, deal damage or give effects.
 */
class WeaponMatrixGunTest {

    @TempDir
    Path dir;

    /** The bundled weapons, from the list the plugin writes. */
    static Stream<String> weapons() {
        return GunsCore.BUNDLED_GUNS.stream().map(f -> f.substring(0, f.length() - ".yml".length()));
    }

    /** Those that fire at once; a guided launcher has to lock on first (see {@link GuidedLauncherTest}). */
    static Stream<String> used() {
        return weapons().filter(id -> !id.equals("guided-launcher"));
    }

    BlastWorld world() {
        return new BlastWorld(dir, List.of());
    }

    // ------------------------------------------------------------------ files, pack, languages, shop

    @ParameterizedTest
    @MethodSource("weapons")
    void loadsCleanlyWithItsModelSoundsNamesAndShopEntry(String id) throws IOException {
        BlastWorld b = world();
        GunType type = b.w.type(id);
        assertNotNull(type, id + " is loaded");
        assertTrue(b.w.platform.warnings.stream().noneMatch(w -> w.contains(id + ".yml")),
                "no problem with " + id + ".yml: " + b.w.platform.warnings);
        assertEquals(id, type.item().model(), "its model in the pack has its name");
        assertTrue(b.guns().pack().built().models().stream().anyMatch(m -> m.model().equals(id)),
                id + "'s model is in the built pack");
        assertNotNull(resource("resourcepack/assets/ironroost/models/item/gun/" + id + ".json"), "model file");
        assertNotNull(resource("resourcepack/assets/ironroost/textures/item/gun/" + id + ".png"), "texture file");
        PackSounds ps = type.part(PackSounds.class);
        String sounds = text("resourcepack/assets/ironroost/sounds.json");
        if (ps != null) {
            for (List<ShotEffects.Sound> list : ps.byEffect().values()) {
                for (ShotEffects.Sound s : list) {
                    assertTrue(s.name().startsWith("ironroost:"), s.name());
                    assertTrue(sounds.contains("\"" + s.name().substring("ironroost:".length()) + "\""),
                            s.name() + " is in the pack's sounds.json");
                }
            }
        }
        for (String lang : List.of("en_us", "zh_tw")) {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                    resource("lang/" + lang + ".yml"), StandardCharsets.UTF_8));
            assertTrue(y.isString("gun-types." + id + ".name"), lang + " names " + id);
            assertTrue(y.isList("gun-types." + id + ".lore"), lang + " describes " + id);
        }
        assertTrue(b.guns().shop().guns().containsKey(id), id + " is in the gun shop");
    }

    @Test
    void theGunsAreSpearsWhichTheGameHoldsForwardAndTheOtherWeaponsDifferWithoutThePack() {
        BlastWorld b = world();
        Set<String> spears = new HashSet<>();
        Set<String> others = new HashSet<>();
        weapons().forEach(id -> {
            String material = b.w.type(id).item().material().toLowerCase();
            if (b.w.type(id).reload().magazine() > 1 || id.equals("rocket-launcher")) {
                assertTrue(material.endsWith("_spear"), id + " is held with the arm down: " + material);
                spears.add(material);
            } else {
                assertTrue(others.add(material), id + " shares its base item " + material + " with another weapon");
            }
        });
        assertEquals(7, spears.size(), "ten guns, and the game has seven spears; the guided launcher is carried low");
        assertEquals(GunsCore.BUNDLED_GUNS.size() - 10, others.size());
    }

    // ------------------------------------------------------------------ one use, through the shared path

    /** What a player can see of a weapon in hand: the rounds in memory and the items in the stack. */
    record Held(int magazine, int amount) {
    }

    Held held(BlastWorld b) {
        GunStack s = b.guns().holder(b.ann.player).current();
        return new Held(s == null ? -1 : s.magazine(), b.w.port().amountAt(b.ann.player, 0));
    }

    /** Uses the weapon in hand once, with the key its file binds to using it. */
    void use(BlastWorld b, GunType type) {
        GunTrigger t = type.keys().trigger(GunAction.SHOOT);
        assertNotEquals(GunTrigger.NONE, t, type.id() + " has a use key");
        b.guns().keys().input(b.ann.player, t.key());
    }

    @ParameterizedTest
    @MethodSource("used")
    void aUseAnotherPluginStopsTakesNothingAndDoesNothing(String id) {
        BlastWorld b = world();
        b.ann.health = 10;
        LivingEntity zombie = b.zombie(0, 64, 2);
        GunType type = b.w.type(id);
        b.hold(id, 3);
        boolean thrown = GunsCore.consumed(type) && !InjectionSpec.of(type).enabled();
        if (thrown) {
            b.w.port().look(b.ann.player, 0, 90);
        }
        b.w.platform.eventListeners.add(e -> {
            if (e instanceof GunShootEvent s) {
                s.setCancelled(true);
            }
        });
        Held before = held(b);
        use(b, type);
        b.ticks(200);
        assertEquals(1, b.w.platform.events(GunShootEvent.class).size(), "asked once, before anything is used up");
        assertEquals(before, held(b), "nothing is used up");
        assertTrue(b.guns().firing().recentHits().isEmpty(), "nothing is hit");
        assertTrue(b.blasts().isEmpty() && b.guns().explosions().flying().isEmpty(), "nothing is thrown");
        assertTrue(b.w.port().effects.isEmpty() && b.w.port().healed.isEmpty(), "nobody is healed or affected");
        assertTrue(b.w.platform.droneHits.stream().noneMatch(h -> h.target() == zombie), "nobody is hurt");
    }

    @ParameterizedTest
    @MethodSource("used")
    void aUseTakesExactlyWhatTheWeaponUsesAndEveryHitGoesThroughTheSharedHitPath(String id) {
        BlastWorld b = world();
        b.ann.health = 10;
        LivingEntity zombie = b.zombie(0, 64, 2);
        GunType type = b.w.type(id);
        b.hold(id, 3);
        boolean consumed = GunsCore.consumed(type);
        boolean injection = InjectionSpec.of(type).enabled();
        boolean melee = MeleeSpec.of(type).enabled();
        if (consumed && !injection) {
            b.w.port().look(b.ann.player, 0, 90); // thrown at the feet, next to the zombie
        }
        Held before = held(b);
        use(b, type);
        assertEquals(1, b.w.platform.events(GunShootEvent.class).size(), "one use, one GunShootEvent");
        Held after = held(b);
        if (consumed) {
            assertEquals(before.amount() - 1, after.amount(), id + ": one item of the stack is used up");
        } else if (melee) {
            assertEquals(before, after, id + ": a melee weapon uses no rounds");
        } else {
            assertEquals(before.magazine() - 1, after.magazine(), id + ": one round a shot");
            assertEquals(before.amount(), after.amount());
        }
        b.ticks(300); // everything thrown has gone off, every airstrike wave has fallen
        if (injection) {
            assertTrue(b.w.port().healed.getOrDefault(b.ann.id, 0.0) > 0, id + " heals");
        } else if (consumed) {
            assertFalse(b.blasts().isEmpty(), id + " went off");
        } else {
            assertFalse(b.guns().firing().recentHits().isEmpty(), id + " hit the zombie in front");
        }
        // the shared hit path: every damage dealt in Ann's name was first a GunHitEvent for that target
        List<GunHitEvent> events = b.w.platform.events(GunHitEvent.class);
        for (FakePlatform.DroneHit h : b.w.platform.droneHits) {
            if (h.attacker() == b.ann.player) {
                assertTrue(events.stream().anyMatch(e -> e.target() == h.target()),
                        id + ": damage to " + h.target() + " went past the shared hit path");
            }
        }
    }

    // ------------------------------------------------------------------ no weapon has a path of its own

    @Test
    void onlyTheSharedClassesTakeItemsTakeRoundsDealDamageOrGiveEffects() throws IOException {
        Path gun = Path.of("src/main/java/tw/sunlittown/ironroost/gun");
        assertTrue(Files.isDirectory(gun), "run from the project folder");
        check(gun, "damager().damageBy(", Set.of("GunFiring.java", "GunExplosions.java"));
        check(gun, ".takeOne(", Set.of("GunFiring.java"));
        check(gun, "stack.magazine() - 1", Set.of("GunFiring.java"));
        check(gun, ".addEffect(", Set.of("EffectSpec.java"));
        check(gun, "port().heal(", Set.of("GunFiring.java"));
        check(gun, "droneHits().hit(", Set.of("GunFiring.java"));
    }

    /** Fails if {@code code} appears in a file under {@code root} other than the allowed ones. */
    private static void check(Path root, String code, Set<String> allowed) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                if (Files.readString(f).contains(code)) {
                    assertTrue(allowed.contains(f.getFileName().toString()), code + " in " + f + ": only " + allowed);
                }
            }
        }
    }

    private static InputStream resource(String path) {
        return WeaponMatrixGunTest.class.getClassLoader().getResourceAsStream(path);
    }

    private static String text(String path) throws IOException {
        try (InputStream in = resource(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
