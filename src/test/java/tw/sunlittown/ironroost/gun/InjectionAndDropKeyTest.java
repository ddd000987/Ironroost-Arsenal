package tw.sunlittown.ironroost.gun;

import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An injection asks other plugins before it heals, the drop key only reloads a gun that uses it, and a misspelt effect is
 * warned about when the files are read.
 */
class InjectionAndDropKeyTest {

    @TempDir
    Path dir;

    // ------------------------------------------------------------------ the injection's heal event

    @Test
    void aStimAsksBeforeItHealsAndHealsTheAmountTheEventLeaves() {
        BlastWorld b = new BlastWorld(dir, List.of());
        b.ann.health = 10;
        List<EntityRegainHealthEvent> seen = new ArrayList<>();
        List<Double> asked = new ArrayList<>();
        b.w.platform.eventListeners.add(e -> {
            if (e instanceof EntityRegainHealthEvent r) {
                assertEquals(3, b.w.port().amountAt(b.ann.player, 0), "asked before the stim is used up");
                seen.add(r);
                asked.add(r.getAmount());
                r.setAmount(3);
            }
        });
        b.hold("stim", 3);
        assertTrue(b.pull().handled());
        assertEquals(1, seen.size());
        assertSame(b.ann.player, seen.getFirst().getEntity());
        assertEquals(8, asked.getFirst(), 1e-9, "asked for injection.heal: 8");
        assertEquals(EntityRegainHealthEvent.RegainReason.CUSTOM, seen.getFirst().getRegainReason());
        assertEquals(3, b.w.port().healed.get(b.ann.id), 1e-9, "the amount another plugin set is what is healed");
        assertEquals(2, b.w.port().amountAt(b.ann.player, 0));
    }

    @Test
    void aStimWhoseHealIsBlockedIsNotUsedUpAndGivesNothing() {
        BlastWorld b = new BlastWorld(dir, List.of());
        b.ann.health = 10;
        b.w.platform.eventListeners.add(e -> {
            if (e instanceof EntityRegainHealthEvent r) {
                r.setCancelled(true); // a plugin that blocks healing in combat
            }
        });
        b.hold("stim", 3);
        b.pull();
        assertEquals(3, b.w.port().amountAt(b.ann.player, 0), "the player keeps the stim");
        assertNull(b.w.port().healed.get(b.ann.id));
        assertTrue(b.w.port().effects.isEmpty(), "no effect either: the stim wasn't used");
        assertFalse(b.ann.bars.isEmpty());
        assertTrue(b.ann.bars.getLast().contains("heal"), b.ann.bars.toString());
    }

    @Test
    void aStimWithOnlyEffectsAsksNothing() {
        BlastWorld b = new BlastWorld(dir, List.of());
        b.w.platform.eventListeners.add(e -> {
            if (e instanceof EntityRegainHealthEvent r) {
                r.setCancelled(true);
            }
        });
        b.w.port().entities.add(b.ann.player);
        b.hold("flashbang", 1);
        b.pull();
        assertTrue(b.w.platform.events(EntityRegainHealthEvent.class).isEmpty(), "a weapon that heals nothing");
    }

    // ------------------------------------------------------------------ the drop key

    /** A gun whose reload is on sneak + Q only, so a plain Q does nothing with it. */
    static final String QUIET = """
            shoot: {mode: semi, delay-between-shots: 0, projectile-speed: 100, projectile: {range: 10, trail: ""}}
            reload:
              trigger: sneak-drop
              magazine: 10
              ammo: [pistol-round]
              duration-ticks: 10
            """;

    private ReloadWorld quiet() {
        ReloadWorld r = new ReloadWorld(dir, new String[] {"quiet.yml", QUIET});
        r.hold("quiet");
        r.ammo("pistol-round", 64);
        return r;
    }

    @Test
    void withNothingOnTheDropKeyQDropsTheGun() {
        ReloadWorld r = quiet();
        assertFalse(r.w.guns().keys().dropKey(r.ann.player, r.w.port().itemAt(r.ann.player, 0)), "Q is the server's");
    }

    @Test
    void sneakingWithASneakReloadReloads() {
        ReloadWorld r = quiet();
        r.pull();
        r.tick();
        r.ann.sneaking = true;
        assertTrue(r.w.guns().keys().dropKey(r.ann.player, r.w.port().itemAt(r.ann.player, 0)));
        r.tick();
        assertNotNull(r.holder().job(), "sneak + Q is the gun's reload");
    }

    // ------------------------------------------------------------------ misspelt effects

    @Test
    void anEffectTheServerDoesntKnowIsWarnedAboutWhenTheFilesAreRead() {
        BlastWorld b = new BlastWorld(dir, List.of());
        Map<String, GunType> types = Map.of("stim", b.w.type("stim"), "flashbang", b.w.type("flashbang"),
                "rifle", b.w.type("rifle"));
        List<String> all = new ArrayList<>();
        GunFileChecks.warnUnknownEffects(types, k -> true, all);
        assertTrue(all.isEmpty(), "the bundled weapons' effects are all real: " + all);

        List<String> found = new ArrayList<>();
        GunFileChecks.warnUnknownEffects(types, k -> !k.equals("minecraft:speed") && !k.equals("minecraft:blindness"),
                found);
        assertEquals(2, found.size(), found.toString());
        assertTrue(found.stream().anyMatch(s -> s.contains("injection.effects") && s.contains("minecraft:speed")), found.toString());
        assertTrue(found.stream().anyMatch(s -> s.contains("explosion.sight.effects") && s.contains("minecraft:blindness")),
                found.toString());
    }
}
