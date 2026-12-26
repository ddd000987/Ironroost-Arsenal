package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.api.event.GunHitEvent;
import tw.sunlittown.ironroost.companion.CompanionProtocol;
import tw.sunlittown.ironroost.gun.pack.PackState;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** What the guns do for a player with the companion mod. */
class CompanionGunsTest {

    @TempDir
    Path dir;
    BlastWorld b;
    final List<Object> sent = new ArrayList<>();

    private void start(String... config) {
        b = new BlastWorld(dir, List.of(config));
        b.w.core.companion().transport((p, payload) -> sent.add(CompanionProtocol.decodeS2C(payload)));
        hello("modern");
    }

    private void hello(String style) {
        send(CompanionProtocol.encodeHello(new CompanionProtocol.Hello(CompanionProtocol.PROTOCOL_VERSION, "test", style,
                style.isEmpty() ? "" : b.guns().pack().built().sha1Hex())));
    }

    private void action(int type, int arg) {
        send(CompanionProtocol.encodeAction(new CompanionProtocol.Action(type, arg)));
    }

    private void send(byte[] payload) {
        b.w.core.companion().onMessage(b.ann.player, payload);
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) {
            b.ticks(1);
            b.w.core.companion().tick();
        }
    }

    private CompanionProtocol.HudState hud() {
        return sent.stream().filter(CompanionProtocol.HudState.class::isInstance).map(CompanionProtocol.HudState.class::cast)
                .reduce((a, z) -> z).orElseThrow();
    }

    @Test
    void workingThePumpIsNotShownAsAReload() {
        start();
        b.hold("shotgun", 1);
        ticks(1);
        b.pull();
        ticks(1);
        assertNotNull(b.guns().holder(b.ann.player).job(), "the pump is being worked");
        assertFalse(hud().reloading());
        ticks(40);
        AmmoItem shell = b.w.core.turrets().ammo().catalog().get("shotgun-shell");
        b.w.platform.putItem(b.ann.player, 9, shell.material(), shell.id(), 8);
        action(CompanionProtocol.ACTION_RELOAD, 0);
        ticks(1);
        assertTrue(hud().reloading());
        assertTrue(hud().reloadProgress() < 0.5f, "it has only just begun");
    }

    private boolean locking() {
        return b.guns().locks().locking(b.ann.id);
    }

    private int flying() {
        return b.guns().explosions().flying().size();
    }

    private void launcher() {
        start();
        b.hold("guided-launcher", 1);
        b.zombie(0, 64, 30);
    }

    @Test
    void theHeldShootButtonLocksOnAndLettingGoFires() {
        launcher();
        action(CompanionProtocol.ACTION_FIRE_START, 0);
        ticks(70);
        assertTrue(locking());
        assertEquals(0, flying());
        action(CompanionProtocol.ACTION_FIRE_STOP, 0);
        assertEquals(1, flying(), "at once");
        ticks(3);
        assertFalse(locking());
        assertFalse(b.guns().holder(b.ann.player).zooming(), "lowered again");
    }

    @Test
    void lettingGoOfTheShootButtonTooEarlyFiresNothing() {
        launcher();
        action(CompanionProtocol.ACTION_FIRE_START, 0);
        ticks(20);
        assertTrue(locking());
        action(CompanionProtocol.ACTION_FIRE_STOP, 0);
        ticks(3);
        assertFalse(locking());
        assertEquals(0, flying());
    }

    @Test
    void theAimButtonCallsTheLockOffUntilTheShootButtonIsPressedAgain() {
        for (int step : new int[] {0, -1}) { // held and let go, or a toggle
            launcher();
            action(CompanionProtocol.ACTION_FIRE_START, 0);
            ticks(70);
            assertTrue(locking());
            action(CompanionProtocol.ACTION_SCOPE_SET, step);
            ticks(20);
            assertFalse(locking(), "the shoot button is still held from before");
            action(CompanionProtocol.ACTION_FIRE_STOP, 0);
            ticks(3);
            assertEquals(0, flying());
            action(CompanionProtocol.ACTION_FIRE_START, 0);
            ticks(20);
            assertTrue(locking());
        }
    }

    @Test
    void theAimButtonAloneOnlyLooksAround() {
        launcher();
        for (int off : new int[] {0, -1}) {
            action(CompanionProtocol.ACTION_SCOPE_SET, off == 0 ? 1 : -1);
            ticks(70);
            assertTrue(b.guns().holder(b.ann.player).zooming());
            assertFalse(locking());
            action(CompanionProtocol.ACTION_SCOPE_SET, off);
            ticks(1);
            assertFalse(b.guns().holder(b.ann.player).zooming());
        }
        assertEquals(0, flying());
    }

    @Test
    void withTheGamesOwnButtonsLettingGoEndsTheLockAtOnce() {
        launcher();
        for (int i = 0; i < 70; i++) {
            if (i % 4 == 0) {
                b.pull();
            }
            ticks(1);
        }
        assertTrue(locking());
        action(CompanionProtocol.ACTION_FIRE_STOP, 0);
        ticks(1);
        assertFalse(locking());
        assertEquals(0, flying());
    }

    @Test
    void hitmarkersComeWithoutHitSounds() {
        start("hit-sounds: false");
        assertFalse(b.guns().settings().hitSounds());
        LivingEntity mob = b.zombie(0, 64, 10);
        GunHitFeedback feedback = b.w.core.gunHitFeedback();
        feedback.onGunHit(new GunHitEvent(b.ann.player, "rifle", mob, 5.0, "body", false));
        feedback.onDamageResult(b.ann.id, mob.getUniqueId(), tw.sunlittown.ironroost.combat.DamageResult.dealt(5.0));
        feedback.flush();
        assertEquals(CompanionProtocol.HIT_NORMAL, sent.getLast());
    }

    @Test
    void withoutABundledPackThePlayerCountsAsHavingNone() {
        start();
        assertTrue(b.guns().pack().usesPackSounds(b.ann.id));
        ticks(10);
        hello("");
        assertTrue(b.w.core.companion().connected(b.ann.id));
        assertFalse(b.guns().pack().usesPackSounds(b.ann.id));
        assertEquals(PackState.NOT_SENT, b.guns().pack().state(b.ann.id));
        ticks(10);
        hello("modern");
        assertTrue(b.guns().pack().usesPackSounds(b.ann.id));
    }

    @Test
    void anotherProtocolVersionIsToldOnceAndPlaysWithoutTheMod() {
        b = new BlastWorld(dir, List.of());
        b.w.core.companion().transport((p, payload) -> sent.add(CompanionProtocol.decodeS2C(payload)));
        for (int i = 0; i < 3; i++) {
            send(CompanionProtocol.encodeHello(new CompanionProtocol.Hello(CompanionProtocol.PROTOCOL_VERSION - 1, "old", "modern", "")));
        }
        assertEquals(List.of(new CompanionProtocol.Incompatible(CompanionProtocol.PROTOCOL_VERSION)), sent);
        assertFalse(b.w.core.companion().connected(b.ann.id));
    }

    @Test
    void theHudShowsTheAmmoKindAndSoonWhatIsCarried() {
        start();
        b.hold("rifle", 1);
        ticks(1);
        assertTrue(hud().ammoKey().endsWith("ammo-items.rifle-round.name") || !hud().ammoName().isEmpty(), hud().toString());
        assertEquals(0, hud().mainReserve());
        AmmoItem round = b.w.core.turrets().ammo().catalog().get("rifle-round");
        b.w.platform.putItem(b.ann.player, 9, round.material(), round.id(), 8);
        ticks(10);
        assertEquals(8, hud().mainReserve());
    }

    @Test
    void floodedActionsAreDroppedButLettingGoAlwaysCounts() {
        start();
        b.hold("rifle", 1);
        ticks(1);
        action(CompanionProtocol.ACTION_FIRE_START, 0);
        assertTrue(b.guns().holder(b.ann.player).firing());
        for (int i = 0; i < 200; i++) {
            action(99, 0);
        }
        action(CompanionProtocol.ACTION_SCOPE_SET, 1);
        assertFalse(b.guns().holder(b.ann.player).zooming());
        action(CompanionProtocol.ACTION_FIRE_STOP, 0);
        assertFalse(b.guns().holder(b.ann.player).firing());
        ticks(21);
        action(CompanionProtocol.ACTION_SCOPE_SET, 1);
        assertTrue(b.guns().holder(b.ann.player).zooming(), "a second later it works again");
    }

    @Test
    void anAnnouncedBlockUseIsTakenOnceAndRunsOut() {
        start();
        GunHolder h = b.guns().holder(b.ann.player);
        action(CompanionProtocol.ACTION_INTERACT, 0);
        long now = b.w.core.clock().now();
        assertTrue(h.takeBlockUse(now));
        assertFalse(h.takeBlockUse(now), "the next click shoots again");
        action(CompanionProtocol.ACTION_INTERACT, 0);
        assertFalse(h.takeBlockUse(now + 4));
    }

    @Test
    void droneHitsShowAHitmarkerButPlayNoHitSound() {
        start();
        b.w.core.gunHitFeedback().onDroneHit(b.ann.id);
        b.w.core.gunHitFeedback().flush();
        assertEquals(CompanionProtocol.HIT_NORMAL, sent.getLast());
        org.mockito.Mockito.verify(b.ann.player, org.mockito.Mockito.never()).playSound(
                org.mockito.ArgumentMatchers.any(org.bukkit.Location.class), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyFloat(), org.mockito.ArgumentMatchers.anyFloat());
    }

    @Test
    void switchedOffTheServerTakesZoomRecoilAndHeldKeysBack() {
        start();
        b.hold("rifle", 1);
        ticks(1);
        GunHolder h = b.guns().holder(b.ann.player);
        action(CompanionProtocol.ACTION_FIRE_START, 0);
        ticks(3);
        assertTrue(h.firing());
        action(CompanionProtocol.ACTION_SCOPE_SET, 1);
        assertTrue(h.zooming());

        action(CompanionProtocol.ACTION_GOODBYE, 0);
        assertFalse(b.w.core.companion().connected(b.ann.id));
        assertFalse(h.firing());
        assertFalse(h.zooming());
        assertFalse(b.guns().pack().usesPackSounds(b.ann.id));
        sent.clear();
        ticks(20);
        b.pull();
        ticks(5);
        assertEquals(List.of(), sent, "nothing more is sent to the mod, no recoil either");

        hello("modern");
        assertTrue(b.w.core.companion().connected(b.ann.id));
        assertFalse(sent.isEmpty());
    }
}
