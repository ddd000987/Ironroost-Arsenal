package tw.sunlittown.turrets.combat;

import org.bukkit.entity.Cow;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.ProjectileLook;
import tw.sunlittown.turrets.testkit.FakeActions;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/** The siege, freeze and healing turrets. */
class NewAttacksTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir, new SplittableRandom(7));
        owner = Mocks.player(t.platform, "Owner");
    }

    void accurate(String type) {
        t.edit("weapons/" + type + ".yml", "accuracy: 0.85\n", "accuracy: 1.0\n");
    }

    double damageTo(Object target) {
        return t.platform.hits.stream().filter(h -> h.target() == target).mapToDouble(FakePlatform.Hit::amount).sum();
    }

    // ------------------------------------------------------------------ rapid fire and machine gun

    @Test
    void rapidFireShellsFlyStraightAtTheTargetAndExplodeInASmallArea() {
        t.edit("weapons/rapid.yml", "accuracy: 0.95\n", "accuracy: 1.0\n");
        Turret turret = t.placeType(owner, "rapid", TestCore.pos(0, 64, 0));
        Zombie aimed = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 10, 64, 0, 20);
        Zombie near = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 11, 64, 0, 20);
        Zombie far = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 13, 64, 0, 20);
        java.util.Collections.addAll(t.platform.entities, aimed, near, far);
        t.fire();
        var shell = t.platform.visuals.lobs.getFirst();
        assertTrue(shell.ticks() <= 6, "a fast shell: " + shell.ticks());
        assertTrue(shell.arc() < 0.5, "nearly straight");
        assertEquals(ProjectileLook.RAPID, shell.style().look(), "a pack can give it a model");
        assertTrue(shell.to().getY() > 64.5, "at the middle of the target, not at its feet");
        assertEquals(149, turret.ammo(), "one light shell");
        t.platform.visuals.landAll();
        assertTrue(damageTo(aimed) > 0 && damageTo(near) > 0);
        assertEquals(0, damageTo(far));
        assertEquals(t.platform.hits.size(), t.platform.steadyHits, "every hit counts though it fires faster than a hurt lasts");
    }

    @Test
    void theMachineGunHitsWithEveryShot() {
        t.edit("turrets/machine_gun.yml", "    accuracy: 0.85\n", "    accuracy: 1.0\n");
        t.placeType(owner, "machine_gun", TestCore.pos(0, 64, 0));
        Zombie zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 8, 64, 0, 20);
        t.platform.entities.add(zombie);
        t.fire();
        t.fire();
        assertEquals(2, t.platform.hits.size());
        assertEquals(2, t.platform.steadyHits);
        assertEquals(java.util.Set.of("minecraft:arrow"), java.util.Set.copyOf(t.platform.damageTypes));
    }

    @Test
    void theSiegeTurretsBlastKeepsTheHurtCooldown() {
        accurate("siege");
        t.placeType(owner, "siege", TestCore.pos(0, 64, 0));
        t.platform.entities.add(Mocks.mob(Zombie.class, EntityType.ZOMBIE, 8, 64, 0, 20));
        t.fire();
        t.platform.visuals.landAll();
        assertEquals(1, t.platform.hits.size());
        assertEquals(0, t.platform.steadyHits, "a slow weapon hits as anything else does");
    }

    // ------------------------------------------------------------------ siege

    @Test
    void siegeShellsFlyThenBlastEveryoneNearTheLandingPoint() {
        accurate("siege");
        Turret turret = t.placeType(owner, "siege", TestCore.pos(0, 64, 0));
        Zombie aimed = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 10, 64, 0, 20);
        Zombie near = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 12, 64, 0, 20);
        Zombie far = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 16, 64, 0, 20);
        t.platform.entities.add(aimed);
        t.platform.entities.add(near);
        t.platform.entities.add(far);
        t.fire();
        assertTrue(t.platform.hits.isEmpty(), "nothing is hurt while the shell is in the air");
        assertEquals(1, t.platform.visuals.lobs.size());
        assertTrue(t.platform.visuals.lobs.getFirst().ticks() >= 8);
        assertEquals(ProjectileLook.SIEGE, t.platform.visuals.lobs.getFirst().style().look());
        assertEquals(59, turret.ammo(), "one round used"); // starts full at 60
        t.platform.visuals.landAll();
        assertEquals(1, t.platform.visuals.blasts.size());
        assertEquals(20.0, damageTo(aimed), 1e-9, "full damage in the middle");
        // 2 blocks out of a 3 block radius with half falloff: 20 * (1 - 0.5 * 2/3)
        assertEquals(20.0 * (1 - 0.5 * 2.0 / 3), damageTo(near), 1e-6);
        assertEquals(0, damageTo(far), "outside the blast");
        assertEquals("minecraft:explosion", t.platform.damageTypes.getFirst());
        assertTrue(t.platform.visuals.explosions.isEmpty(), "no blocks are broken by default");
    }

    @Test
    void siegeSplashSparesWhatTheTurretMayNotShoot() {
        accurate("siege");
        t.placeType(owner, "siege", TestCore.pos(0, 64, 0));
        Zombie aimed = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 10, 64, 0, 20);
        Cow cow = Mocks.mob(Cow.class, EntityType.COW, 11, 64, 0, 10);
        owner.at(10, 64, 1);
        t.platform.entities.add(aimed);
        t.platform.entities.add(cow);
        t.platform.entities.add(owner.player);
        t.fire();
        t.platform.visuals.landAll();
        assertTrue(damageTo(aimed) > 0);
        assertEquals(0, damageTo(cow), "animals are off in this turret's settings");
        assertEquals(0, damageTo(owner.player), "the owner is never a valid target");

        t.edit("weapons/siege.yml", "splash-hits: VALID_TARGETS", "splash-hits: EVERYONE_EXCEPT_FRIENDS");
        t.platform.hits.clear();
        t.fire();
        t.platform.visuals.landAll();
        assertTrue(damageTo(cow) > 0, "everyone but friends");
        assertEquals(0, damageTo(owner.player));

        t.edit("weapons/siege.yml", "splash-hits: EVERYONE_EXCEPT_FRIENDS", "splash-hits: TARGET_ONLY");
        t.platform.hits.clear();
        t.fire();
        t.platform.visuals.landAll();
        assertTrue(damageTo(aimed) > 0);
        assertEquals(0, damageTo(cow));
    }

    @Test
    void siegeCanBreakBlocksWhenAllowed() {
        accurate("siege");
        t.edit("weapons/siege.yml", "  break-blocks: false", "  break-blocks: true");
        t.placeType(owner, "siege", TestCore.pos(0, 64, 0));
        t.platform.entities.add(Mocks.mob(Zombie.class, EntityType.ZOMBIE, 10, 64, 0, 20));
        t.fire();
        t.platform.visuals.landAll();
        assertEquals(1, t.platform.visuals.explosions.size());
        var e = t.platform.visuals.explosions.getFirst();
        assertTrue(e.breakBlocks());
        assertFalse(e.fire());
        assertTrue(e.whileActive(), "listeners can tell the plugin's own blast apart");
        assertFalse(e.damagesTurrets());
        assertFalse(TurretExplosion.active(), "over afterwards");
    }

    @Test
    void aSiegeShellBreaksNothingWhereNoChunkIsLoaded() {
        accurate("siege");
        t.edit("weapons/siege.yml", "  break-blocks: false", "  break-blocks: true");
        t.edit("weapons/siege.yml", "  set-fire: false", "  set-fire: true");
        t.placeType(owner, "siege", TestCore.pos(0, 64, 0));
        t.platform.entities.add(Mocks.mob(Zombie.class, EntityType.ZOMBIE, 17, 64, 0, 20));
        t.fire();
        assertFalse(t.platform.visuals.lobs.isEmpty());
        t.platform.unloadedChunks.add("world:1:0"); // while it is in the air
        t.platform.visuals.landAll();
        assertTrue(t.platform.visuals.explosions.isEmpty(), "a real explosion would load the chunk");
    }

    @Test
    void siegeMissesLandBesideTheTarget() {
        t.edit("weapons/siege.yml", "accuracy: 0.85\n", "accuracy: 0.0\n");
        t.edit("weapons/siege.yml", "  miss-distance: 3", "  miss-distance: 16");
        t.placeType(owner, "siege", TestCore.pos(0, 64, 0));
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 10, 64, 0, 20);
        t.platform.entities.add(z);
        t.fire();
        var lob = t.platform.visuals.lobs.getFirst();
        assertTrue(lob.to().distance(z.getLocation()) >= 8, "lands at least half the miss distance away");
        t.platform.visuals.landAll();
        assertEquals(0, damageTo(z));
        assertTrue(t.platform.visuals.numberTexts().contains("miss"));
    }

    @Test
    void onlyABundledTurretsOwnShellIsMarkedForThePack() {
        assertEquals(ProjectileLook.RAPID, ProjectileLook.ofTurret("rapid", "minecraft:LIGHTNING_ROD", null));
        assertNull(ProjectileLook.ofTurret("my-cannon", "LIGHTNING_ROD", null), "a custom weapon");
        assertNull(ProjectileLook.ofTurret("siege", "TNT", ""), "another item is shown as it is");
        assertNull(ProjectileLook.ofTurret("siege", "LIGHTNING_ROD", "my:bomb"), "so is an item-model");
    }

    // ------------------------------------------------------------------ freeze

    @Test
    void freezeBurstsAroundOneTargetAndPrefersTargetsNotYetSlowed() {
        Turret turret = t.placeType(owner, "freeze", TestCore.pos(0, 64, 0));
        Zombie a = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 3, 64, 0, 20);
        Zombie b = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 8, 64, 0, 20);
        Zombie near = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 4, 64, 0, 20);
        t.platform.entities.add(a);
        t.platform.entities.add(b);
        t.platform.entities.add(near);
        t.fire();
        FakeActions.Potion p = t.platform.actions.potions.getFirst();
        assertEquals(a, p.target(), "the closest first");
        assertEquals("SLOWNESS", p.effect());
        assertEquals(60, p.ticks(), "3 seconds");
        assertEquals(1, p.amplifier());
        assertEquals("FREEZING", t.platform.actions.potions.get(1).effect());
        assertEquals(1.0, damageTo(a));
        assertEquals(0.75, damageTo(near), 1e-6, "one block away, half of the way to the edge");
        assertEquals(4, t.platform.actions.potions.size(), "both effects on the target and the one next to it, none on the one far off");
        t.platform.actions.potions.clear();
        t.fire();
        assertEquals(b, t.platform.actions.potions.getFirst().target(), "the ones already slowed wait");
        t.core.upgrades().setLevel(turret, 2);
        t.platform.actions.potions.clear();
        t.platform.actions.effectLevels.clear();
        t.fire();
        assertEquals(4, t.platform.actions.potions.size(), "still one target, and what stands next to it");
        assertEquals(2, t.platform.actions.potions.getFirst().amplifier(), "slowness III at level 2");
        assertEquals(80, t.platform.actions.potions.getFirst().ticks(), "4 seconds at level 2");
    }

    @Test
    void freezeCanGiveAnotherEffect() {
        t.edit("weapons/freeze.yml", "  effect: SLOWNESS", "  effect: WEAKNESS");
        t.placeType(owner, "freeze", TestCore.pos(0, 64, 0));
        t.platform.entities.add(Mocks.mob(Zombie.class, EntityType.ZOMBIE, 3, 64, 0, 20));
        t.fire();
        assertEquals("WEAKNESS", t.platform.actions.potions.getFirst().effect());
    }

    // ------------------------------------------------------------------ healing

    @Test
    void theHealingBeamHelpsTheMostHurtFriendAndThoseAroundThemAndNeedsNoAmmo() {
        Turret turret = t.placeType(owner, "healing", TestCore.pos(0, 64, 0));
        assertEquals(0, turret.ammo());
        Mocks.TestPlayer friend = Mocks.player(t.platform, "Friend").at(2, 64, 0);
        Mocks.TestPlayer stranger = Mocks.player(t.platform, "Stranger").at(3, 64, 0);
        owner.at(1, 64, 1);
        owner.health = 15;
        friend.health = 6;
        stranger.health = 2;
        t.core.trust().add(turret.owner(), friend.id, "Friend");
        t.platform.entities.add(owner.player);
        t.platform.entities.add(friend.player);
        t.platform.entities.add(stranger.player);
        Zombie zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 2, 64, 2, 5);
        t.platform.entities.add(zombie);
        t.fire();
        assertEquals(6.5, t.platform.actions.healed.get(friend.player), "a quarter of 2, for 10 of 40 ticks");
        assertEquals(15.25, t.platform.actions.healed.get(owner.player), "half of that, in the circle");
        assertNull(t.platform.actions.healed.get(stranger.player), "strangers aren't healed");
        assertNull(t.platform.actions.healed.get(zombie));
        assertTrue(t.platform.hits.isEmpty(), "healing never hurts");
        assertTrue(t.platform.visuals.numberTexts().isEmpty());
        for (int i = 0; i < 20; i++) {
            t.core.healBeams().tick();
        }
        assertEquals(java.util.List.of("+0.5", "+0.3"), java.util.List.copyOf(t.platform.visuals.numberTexts()), "added up");
        assertEquals(1, t.platform.effects.stream().filter("shoot healing"::equals).count());
    }

    @Test
    void theOwnerChoosesWhomToHealAndWhoGoesFirst() {
        Turret turret = t.placeType(owner, "healing", TestCore.pos(0, 64, 0));
        t.edit("weapons/healing.yml", "circle-share: 0.5", "circle-share: 0");
        Mocks.TestPlayer friend = Mocks.player(t.platform, "Friend").at(2, 64, 0);
        owner.at(1, 64, 1);
        owner.health = 15;
        friend.health = 6;
        t.core.trust().add(turret.owner(), friend.id, "Friend");
        t.platform.entities.add(owner.player);
        t.platform.entities.add(friend.player);
        turret.data().put("heal-owner-first", "true");
        t.fire();
        assertEquals(java.util.Set.of(owner.player), t.platform.actions.healed.keySet(), "the owner first, though hurt less");
        t.platform.actions.healed.clear();
        turret.data().put("heal-owner", "false");
        t.fire();
        assertEquals(java.util.Set.of(friend.player), t.platform.actions.healed.keySet());
        t.platform.actions.healed.clear();
        turret.data().put("heal-trusted", "false");
        t.fire();
        assertTrue(t.platform.actions.healed.isEmpty());
    }

    @Test
    void healingLeavesFullHealthAndHiddenPeopleAlone() {
        t.placeType(owner, "healing", TestCore.pos(0, 64, 0));
        owner.at(2, 64, 0);
        t.platform.entities.add(owner.player);
        t.fire();
        assertTrue(t.platform.actions.healed.isEmpty(), "full health");
        owner.health = 10;
        t.platform.behindWalls.add(owner.player);
        t.fire();
        assertTrue(t.platform.actions.healed.isEmpty(), "behind a wall");
        t.platform.behindWalls.clear();
        t.fire();
        assertEquals(10.5, t.platform.actions.healed.get(owner.player));
    }

    @Test
    void healingHealsTheOwnersPets() {
        t.placeType(owner, "healing", TestCore.pos(0, 64, 0));
        Wolf wolf = Mocks.mob(Wolf.class, EntityType.WOLF, 2, 64, 0, 4);
        Wolf other = Mocks.mob(Wolf.class, EntityType.WOLF, 3, 64, 0, 4);
        t.platform.actions.tamedBy.put(wolf, owner.id);
        t.platform.entities.add(wolf);
        t.platform.entities.add(other);
        t.fire();
        assertEquals(4.5, t.platform.actions.healed.get(wolf));
        assertNull(t.platform.actions.healed.get(other));
    }

    // ------------------------------------------------------------------ landing checks

    @Test
    void aShellChecksTheRulesAgainWhereItLands() {
        accurate("siege");
        Turret turret = t.placeType(owner, "siege", TestCore.pos(0, 64, 0));
        turret.settings().setTargets(tw.sunlittown.ironroost.target.TargetCategory.PLAYERS, true);
        t.platform.regions.installed = true;
        for (String mode : new String[] {"TARGET_ONLY", "VALID_TARGETS", "EVERYONE_EXCEPT_FRIENDS"}) {
            t.edit("weapons/siege.yml", currentSplash(), "splash-hits: " + mode);
            Mocks.TestPlayer p = Mocks.player(t.platform, "P" + mode).at(10, 64, 0);
            t.platform.entities.add(p.player);
            t.platform.hits.clear();
            t.fire();
            assertEquals(1, t.platform.visuals.lobs.size(), mode);
            // while the shell flies, the player walks into a region where PvP is denied
            t.platform.regions.denyPvp(10, 0);
            t.platform.visuals.landAll();
            assertEquals(0, damageTo(p.player), mode + ": even the aimed-at target is spared where it lands");
            t.platform.regions.pvpOffColumns.clear();
            t.platform.entities.remove(p.player);
        }
    }

    String currentSplash() {
        try {
            String text = java.nio.file.Files.readString(dir.resolve("weapons/siege.yml"));
            var m = java.util.regex.Pattern.compile("splash-hits: [A-Z_]+").matcher(text);
            assertTrue(m.find());
            return m.group();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @Test
    void theWidestSplashKeepsEverySafetyRule() {
        accurate("siege");
        t.placeType(owner, "siege", TestCore.pos(0, 64, 0));
        t.edit("weapons/siege.yml", "splash-hits: VALID_TARGETS", "splash-hits: EVERYONE_EXCEPT_FRIENDS");
        Zombie aimed = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 10, 64, 0, 20);
        Cow cow = Mocks.mob(Cow.class, EntityType.COW, 11, 64, 0, 10);
        Mocks.TestPlayer protectedOne = Mocks.player(t.platform, "Safe").at(11, 64, 1);
        Mocks.TestPlayer creative = Mocks.player(t.platform, "Creative").at(10, 64, 1);
        creative.gameMode = org.bukkit.GameMode.CREATIVE;
        Mocks.TestPlayer open = Mocks.player(t.platform, "Open").at(9, 64, 1);
        for (Object e : new Object[] {aimed, cow, protectedOne.player, creative.player, open.player}) {
            t.platform.entities.add((org.bukkit.entity.LivingEntity) e);
        }
        tw.sunlittown.turrets.testkit.FakeHook lands = new tw.sunlittown.turrets.testkit.FakeHook("Lands").denyPvp(11, 1);
        t.platform.extraHooks.add(lands);
        t.core.reload();
        t.fire();
        t.platform.visuals.landAll();
        assertTrue(damageTo(cow) > 0, "everyone but friends: the owner's own choices are relaxed");
        assertTrue(damageTo(open.player) > 0);
        assertEquals(0, damageTo(protectedOne.player), "a protection plugin's no-PvP land is never relaxed");
        assertEquals(0, damageTo(creative.player), "nor the game-mode rule");
    }

    @Test
    void aShellLandsOnceAndHurtsEachVictimOnce() {
        accurate("siege");
        t.placeType(owner, "siege", TestCore.pos(0, 64, 0));
        Zombie aimed = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 10, 64, 0, 20);
        t.platform.entities.add(aimed);
        t.platform.entities.add(aimed); // the server lists it twice
        t.fire();
        var lob = t.platform.visuals.lobs.getFirst();
        lob.onLand().run();
        lob.onLand().run(); // and calls back twice
        assertEquals(20.0, damageTo(aimed), 1e-9);
        assertEquals(1, t.platform.visuals.blasts.size());
    }

    @Test
    void shellsOfARemovedTurretLandWithoutEffectAndLandingCostsNothing() {
        accurate("siege");
        Turret turret = t.placeType(owner, "siege", TestCore.pos(0, 64, 0));
        Zombie aimed = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 10, 64, 0, 20);
        t.platform.entities.add(aimed);
        t.fire();
        long afterLaunch = turret.ammo();
        t.platform.visuals.landAll();
        assertEquals(afterLaunch, turret.ammo(), "paid at launch; landing and splash cost nothing and give nothing back");
        assertTrue(damageTo(aimed) > 0);

        t.platform.hits.clear();
        t.fire();
        t.core.service().forget(turret);
        t.platform.visuals.landAll();
        assertTrue(t.platform.hits.isEmpty(), "its turret is gone: no damage");
        assertEquals(1, t.platform.visuals.blasts.size(), "and no blast");
    }

    @Test
    void aCancelledFreezeHitDoesntFreeze() {
        t.placeType(owner, "freeze", TestCore.pos(0, 64, 0));
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 4, 64, 0, 20);
        t.platform.entities.add(z);
        t.platform.damageOutcome = e -> tw.sunlittown.ironroost.combat.DamageOutcome.CANCELLED;
        t.fire();
        assertTrue(t.platform.actions.potions.isEmpty(), "the hit was cancelled, so no freezing");
        t.platform.damageOutcome = e -> tw.sunlittown.ironroost.combat.DamageOutcome.DEALT;
        t.fire();
        assertEquals(2, t.platform.actions.potions.size(), "slowed and frozen");
    }
}
