package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import tw.sunlittown.turrets.combat.HealBeams;
import tw.sunlittown.turrets.testkit.Mocks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Whom the healing drone picks, and what it is paid for. */
class HealingWeaponTest {

    private final FakeShot shot = new FakeShot();
    private final HealBeams beams = new HealBeams(shot.visuals, shot.actions);
    private final HealingWeapon weapon = new HealingWeapon(beams);

    private Mocks.TestPlayer friend(double x, double health) {
        Mocks.TestPlayer p = new Mocks.TestPlayer("Friend", UUID.randomUUID()).at(x, 64, 0);
        p.health = health;
        shot.world.add(p.player);
        shot.friends.add(p.player);
        return p;
    }

    @Test
    void theMostHurtByShareComeFirst() {
        Mocks.TestPlayer half = friend(1, 10);
        Mocks.TestPlayer quarter = friend(2, 25);
        shot.actions.maxHealth.put(quarter.player, 100.0);
        Mocks.TestPlayer most = friend(3, 18);
        assertEquals(List.of(quarter.player, half.player, most.player), weapon.choose(shot, 5));
        assertEquals(List.of(quarter.player, half.player), weapon.choose(shot, 2));
    }

    @Test
    void equallyHurtFriendsKeepTheirOrder() {
        List<LivingEntity> all = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            all.add(friend(i, 10).player);
        }
        all.sort(Comparator.comparing(LivingEntity::getUniqueId));
        assertEquals(all, weapon.choose(shot, 6));
        Collections.reverse(shot.world);
        assertEquals(all, weapon.choose(shot, 6));
    }

    @Test
    void whoIsLeftOut() {
        friend(1, 20);
        friend(1, 19.5); // misses less than min-missing-health
        Mocks.TestPlayer creative = friend(1, 5);
        creative.gameMode = GameMode.CREATIVE;
        friend(1, 5).gameMode = GameMode.SPECTATOR;
        friend(17, 5);
        friend(1, 5).location = new Location(mock(World.class), 1, 64, 0);
        Mocks.TestPlayer stranger = friend(1, 5);
        shot.friends.remove(stranger.player);
        Mocks.TestPlayer walled = friend(1, 5);
        shot.hidden.add(walled.player);
        assertEquals(List.of(), weapon.choose(shot, 10));

        shot.settings.set("healing.heal-creative", true);
        assertEquals(List.of(creative.player), weapon.choose(shot, 10), "never a spectator");
        shot.settings.set("healing.heal-creative", false);
        shot.settings.set("healing.line-of-sight", false);
        assertEquals(List.of(walled.player), weapon.choose(shot, 10));
    }

    @Test
    void theOwnerIsAFriendToo() {
        shot.pilot.health = 5;
        shot.world.add(shot.pilot.player);
        shot.friends.add(shot.pilot.player);
        assertEquals(List.of(shot.pilot.player), weapon.choose(shot, 1));
    }

    @Test
    void wallsAreOnlyLookedForAsOftenAsNeeded() {
        for (int i = 0; i < 6; i++) {
            friend(i, 5 + i);
        }
        shot.hidden.add(shot.world.getFirst());
        assertEquals(List.of(shot.world.get(1)), weapon.choose(shot, 1));
        assertEquals(2, shot.sightChecks);
    }

    @Test
    void whyAPickedFriendIsRefused() {
        Mocks.TestPlayer p = friend(2, 5);
        assertNull(weapon.refusal(shot, p.player));
        shot.hidden.add(p.player);
        assertEquals("line-of-sight", weapon.refusal(shot, p.player));
        shot.settings.set("healing.line-of-sight", false);
        assertNull(weapon.refusal(shot, p.player));
        shot.friends.clear();
        assertEquals("not-friend", weapon.refusal(shot, p.player));
    }

    @Test
    void aCooldownOfHealingIsGivenBackALittleAtATimeAndPaidForOnce() {
        LivingEntity hurt = friend(1, 10).player;
        shot.targets.add(hurt);
        assertEquals(10, weapon.actionTicks(20));
        assertEquals(1, weapon.fire(shot));
        assertEquals(2, shot.heals.get(hurt), "half of the damage roll of 4: the cooldown is 20 ticks");
        assertEquals(0, shot.fired, "half a cooldown");
        weapon.fire(shot);
        assertEquals(1, shot.fired);
        assertEquals(1, shot.shootEffects, "the sound of the beam coming on, once");
        assertTrue(shot.strikes.isEmpty(), "it never hurts");

        shot.extra.put("heal", 7.0);
        weapon.fire(shot);
        assertEquals(3.5, shot.heals.get(hurt));
    }

    @Test
    void nobodyHealedIsNothing() {
        shot.targets.add(friend(2, 20).player);
        for (int i = 0; i < 10; i++) {
            assertEquals(0, weapon.fire(shot));
        }
        assertEquals(0, shot.fired);
        assertEquals(0, shot.shootEffects);
        assertFalse(beams.on(shot.unitId()));
    }

    @Test
    void theOthersInTheCircleGetHalf() {
        LivingEntity patient = friend(6, 5).player;
        LivingEntity near = friend(7.5, 19.8).player; // any wound counts once the circle is there
        LivingEntity also = friend(5, 10).player;
        LivingEntity far = friend(9, 10).player;
        LivingEntity full = friend(6, 20).player;
        LivingEntity stranger = friend(6, 10).player;
        shot.friends.remove(stranger);
        shot.targets.add(patient);
        assertEquals(3, weapon.fire(shot));
        assertEquals(2, shot.heals.get(patient));
        assertEquals(1, shot.heals.get(also));
        assertEquals(0.2, shot.heals.get(near), 1e-6);
        assertEquals(Set.of(patient, near, also), shot.heals.keySet());
        shot.heals.clear();
        shot.blocked = (a, b) -> true;
        assertEquals(1, weapon.fire(shot), "a wall between them");
        shot.blocked = (a, b) -> false;
        shot.extra.put("heal-radius", 0.0);
        assertEquals(1, weapon.fire(shot), "no circle");
        assertNull(shot.heals.get(far));
        assertNull(shot.heals.get(full));
    }

    @Test
    void theBeamStaysOnItsFriendUntilTheyAreWell() {
        Mocks.TestPlayer first = friend(1, 19.5);
        Mocks.TestPlayer worse = friend(2, 5);
        shot.held.add(first.player);
        assertEquals(List.of(first.player), weapon.choose(shot, 1), "though they miss less than would start it");
        first.health = 20;
        assertEquals(List.of(worse.player), weapon.choose(shot, 1));
    }

    @Test
    void theBeamIsSeenBetweenPortionsAndGoesOutAfterTheLast() {
        shot.particle = "tracer #00FF00";
        LivingEntity hurt = friend(4, 10).player;
        when(Mocks.WORLD.getPlayers()).thenReturn(List.of(shot.pilot.player));
        try {
            shot.targets.add(hurt);
            weapon.fire(shot);
            for (int i = 0; i < 10; i++) {
                beams.tick();
                int seen = shot.visuals.shots.size();
                assertTrue(seen > 0, "on every tick: " + i);
                assertTrue(shot.visuals.shots.stream().allMatch(x -> x.particle().endsWith("00FF00")));
                shot.visuals.shots.clear();
            }
            for (int i = 0; i < 5; i++) {
                beams.tick();
            }
            assertFalse(beams.on(shot.unitId()));
            assertTrue(shot.visuals.particles.contains("HEART"));
            shot.visuals.shots.clear();
            beams.tick();
            assertTrue(shot.visuals.shots.isEmpty());

            weapon.fire(shot);
            shot.current = false;
            beams.tick();
            assertTrue(shot.visuals.shots.isEmpty(), "its drone is gone");
        } finally {
            when(Mocks.WORLD.getPlayers()).thenReturn(List.of());
        }
    }

    @Test
    void onlyTheBundledLookIsABeamOfLight() {
        assertTrue(HealBeams.modelled("tracer #5CFF8A") && HealBeams.modelled(" TRACER #5cff8a"));
        assertFalse(HealBeams.modelled("tracer") || HealBeams.modelled("tracer #00FF00") || HealBeams.modelled("NONE")
                || HealBeams.modelled(null));
    }

    /** Fires every ten ticks for so long, then lets the beam go out. */
    private void shine(int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (i % 10 == 0) {
                weapon.fire(shot);
            }
            beams.tick();
        }
        for (int i = 0; i < 10; i++) {
            beams.tick();
        }
    }

    @Test
    void aBeamHumsAllTheTimeItIsOnAndIsHeardGoingOut() {
        shot.targets.add(friend(4, 1).player);
        shine(70);
        assertEquals(List.of("hum 0", "hum 1", "hum 2", "chime", "hum 3", "stop"), shot.heard);
        assertEquals(1, shot.shootEffects);
    }

    @Test
    void aBeamThatOnlyFlashesUpHasNoSoundOfGoingOut() {
        shot.targets.add(friend(4, 1).player);
        shine(10);
        assertEquals(List.of("hum 0"), shot.heard);
        shot.heard.clear();
        shine(30);
        assertEquals(List.of("hum 0", "hum 1", "stop"), shot.heard, "the hum starts from its first piece again");
        assertEquals(1, shot.shootEffects, "it came back at once");
    }
}
