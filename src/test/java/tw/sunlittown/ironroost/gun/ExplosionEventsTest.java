package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.api.event.GunHitEvent;
import tw.sunlittown.ironroost.api.event.GunKillEvent;
import tw.sunlittown.ironroost.combat.DamageOutcome;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G06 (plan 7.3, the G05 hand-over): an explosion's damage goes through the same API events as a bullet's:
 * {@link GunHitEvent} (marked as an explosion, its damage changeable, cancellable) before the damage, and
 * {@link GunKillEvent} once for a kill. The protection rules still come first: a hit they refuse never reaches the event.
 */
class ExplosionEventsTest {

    @TempDir
    Path dir;

    static final String POPPER = """
            shoot:
              mode: semi
              projectile-speed: 30
              projectile: {gravity: 0, range: 50, trail: ""}
            reload:
              ammo: none
            explosion:
              shape: sphere
              radius: 4
              exposure: none
              damage: 8
              owner-immune: true
            """;

    BlastWorld world() {
        BlastWorld b = new BlastWorld(dir, List.of("block-damage: false"), new String[] {"popper.yml", POPPER});
        b.stoneWall(10);
        // off the blocks' edges: the test world traces blocks with boxes, which give no point for a ray that starts on a
        // box's side and runs along it (the server's own block trace has no such case)
        b.ann.at(0.5, 64, 0);
        return b;
    }

    @Test
    void anExplosionsHitIsToldAndCanBeChanged() {
        BlastWorld b = world();
        LivingEntity z = b.zombie(2.5, 64, 9);
        b.w.platform.eventListeners.add(e -> {
            if (e instanceof GunHitEvent hit && hit.explosion()) {
                hit.setDamage(hit.damage() / 2);
            }
        });
        b.hold("popper", 1);
        b.pull();
        assertTrue(b.untilBlast(40) > 0);
        GunHitEvent hit = b.w.platform.events(GunHitEvent.class).stream().filter(GunHitEvent::explosion).findFirst().orElseThrow();
        assertSame(z, hit.target());
        assertEquals("popper", hit.gunType());
        assertEquals("explosion", hit.zone());
        assertEquals(b.ann.player, hit.shooter());
        assertEquals(4, b.w.platform.droneHits.stream().filter(h -> h.target() == z).findFirst().orElseThrow().amount(),
                1e-9, "the listener halved it");
    }

    @Test
    void aCancelledExplosionHitDealsNothingAndAKillIsToldOnce() {
        BlastWorld b = world();
        LivingEntity z = b.zombie(2.5, 64, 9);
        b.w.platform.eventListeners.add(e -> {
            if (e instanceof GunHitEvent hit) {
                hit.setCancelled(true);
            }
        });
        b.hold("popper", 1);
        b.pull();
        assertTrue(b.untilBlast(40) > 0);
        assertTrue(b.w.platform.droneHits.stream().noneMatch(h -> h.target() == z));
        assertTrue(b.blasts().getLast().hurt().stream().anyMatch(h -> h.target() == z && "cancelled".equals(h.refusal())));

        b.w.platform.eventListeners.clear();
        b.w.platform.damageOutcome = e -> DamageOutcome.KILLED;
        b.ticks(40);
        b.pull();
        assertTrue(b.untilBlast(40) > 0);
        List<GunKillEvent> kills = b.w.platform.events(GunKillEvent.class);
        assertEquals(1, kills.size());
        assertTrue(kills.getFirst().explosion());
        assertSame(z, kills.getFirst().victim());
    }

    @Test
    void aPlayerTheProtectionRulesSpareNeverReachesTheEvent() {
        BlastWorld b = world();
        var bob = b.w.join("Bob").at(2.5, 64, 9);
        b.w.port().entities.add(bob.player);
        b.w.platform.noPvpWorlds.add(bob.player.getWorld().getName());
        b.hold("popper", 1);
        b.pull();
        assertTrue(b.untilBlast(40) > 0);
        assertTrue(b.w.platform.events(GunHitEvent.class).stream().noneMatch(h -> h.target() == bob.player));
        assertTrue(b.w.platform.droneHits.stream().noneMatch(h -> h.target() == bob.player));
    }
}
