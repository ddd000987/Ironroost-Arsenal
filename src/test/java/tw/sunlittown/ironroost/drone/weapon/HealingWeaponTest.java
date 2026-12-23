package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import tw.sunlittown.turrets.testkit.Mocks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** Whom the healing drone picks, and what it is paid for. */
class HealingWeaponTest {

    private final HealingWeapon weapon = new HealingWeapon();
    private final FakeShot shot = new FakeShot();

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
    void onlyARealHealIsPaidFor() {
        shot.targets.add(friend(1, 10).player);
        shot.targets.add(friend(2, 20).player);
        assertEquals(1, weapon.fire(shot));
        assertEquals(1, shot.fired);
        assertEquals(4, shot.heals.get(shot.targets.getFirst()), "the damage roll without a heal number");
        assertEquals(1, shot.shootEffects);
        assertEquals(1, shot.beams);

        shot.extra.put("heal", 7.0);
        weapon.fire(shot);
        assertEquals(7, shot.heals.get(shot.targets.getFirst()));

        FakeShot nobody = new FakeShot();
        nobody.targets.add(shot.targets.get(1));
        assertEquals(0, weapon.fire(nobody));
        assertEquals(0, nobody.fired);
        assertEquals(0, nobody.shootEffects, "nothing happened");
        assertTrue(nobody.strikes.isEmpty() && shot.strikes.isEmpty(), "it never hurts");
    }
}
