package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.LegacyAmmo;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Drones that break down, lie on the ground, are items, and go in and out of bays. */
class LooseDronesTest {

    @TempDir
    Path dir;
    private DroneWorld w;
    private Mocks.TestPlayer pilot;
    private Mocks.TestPlayer other;

    @BeforeEach
    void setUp() {
        LegacyAmmo.install(dir);
        w = new DroneWorld(dir);
        pilot = w.join("Pilot");
        other = w.join("Other");
    }

    /** A server with the bundled machine-gun drone instead of the tests' own. */
    private void bundled() {
        Path file = dir.resolve("bundled/drones/machine_gun.yml");
        try (var in = LooseDrones.class.getClassLoader().getResourceAsStream("drones/machine_gun.yml")) {
            java.nio.file.Files.createDirectories(file.getParent());
            java.nio.file.Files.copy(in, file);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        w = new DroneWorld(dir.resolve("bundled"));
        pilot = w.join("Pilot");
    }

    private LooseDrones loose() {
        return w.drones().loose();
    }

    private PlayerDrones bay(Mocks.TestPlayer p) {
        return w.drones().player(p.id);
    }

    /** The pilot's drone, broken down; what lies on the ground. */
    private LooseDrones.Lying wreck() {
        Drone d = w.unlock(pilot);
        d.ammo().load(List.of(new AmmoAccount.Entry("light", 50, true)));
        w.drones().hits().destroy(bay(pilot), w.summon(pilot));
        w.ticks(40);
        return loose().all().iterator().next();
    }

    private ItemStack last(Mocks.TestPlayer p) {
        return p.received.getLast();
    }

    private void hold(Mocks.TestPlayer p, ItemStack item) {
        w.platform.handItems.put(p.id + ":main", item);
    }

    private ItemStack held(Mocks.TestPlayer p) {
        return w.platform.held(p.player, false);
    }

    private void take(Mocks.TestPlayer p, LooseDrones.Lying l) {
        w.drones().bodyClicked(new DroneBodies.Tag(l.record.unitId(), LooseDrones.GENERATION, l.spot.by()), p.player);
    }

    // ------------------------------------------------------------------ breaking down

    @Test
    void aBrokenDroneLiesBelowWhereItWasAndLeavesRoomInTheBay() {
        LooseDrones.Lying l = wreck();
        assertTrue(l.broken());
        assertEquals(LooseDrones.How.WRECK, l.spot.how());
        assertEquals(64, l.spot.y());
        assertEquals(1, w.platform.bodies.alive().size());
        assertTrue(w.platform.bodies.broken.contains(w.platform.bodies.alive().getFirst()));
        assertEquals("ironroost:drone/machine_gun_broken", w.platform.bodies.alive().getFirst().look.customModelData());
        assertEquals(64, w.platform.bodies.alive().getFirst().location.getY(), 1e-9, "it has landed");
        assertTrue(pilot.messages.stream().anyMatch(m -> m.contains("broke down") && m.contains("world") && m.contains("64")), pilot.messages.toString());
        assertNull(bay(pilot).drone("machine_gun"));
        assertNotSame(l.record.unitId(), w.unlock(pilot).id(), "there is room for another one");
        assertEquals(1, loose().wrecksOf(pilot.id).size());
    }

    @Test
    void overTheVoidItLandsBesideItsOwner() {
        pilot.at(30, 70, 5);
        w.platform.bodies.ground = l -> null;
        LooseDrones.Lying l = wreck();
        assertEquals(30, l.spot.x());
        assertEquals(70, l.spot.y());
        assertEquals(5, l.spot.z());
    }

    @Test
    void aWreckIsStillThereAfterARestart() {
        LooseDrones.Lying l = wreck();
        w.core.stop();
        assertEquals(0, w.platform.bodies.alive().size());
        DroneWorld again = new DroneWorld(dir);
        again.ticks(20);
        LooseDrones.Lying back = again.drones().loose().all().iterator().next();
        assertEquals(l.record.unitId(), back.record.unitId());
        assertEquals(l.spot, back.spot);
        assertEquals(50, DroneRecords.fromRecord(back.record).ammo().total());
        assertEquals(1, again.platform.bodies.alive().size());
        again.core.stop();
    }

    @Test
    void wrecksGoAwayOnlyWhereTheConfigSaysSo() {
        wreck();
        w.platform.now += 1000L * 3_600_000;
        w.ticks(40);
        assertEquals(1, loose().all().size());
        assertEquals(List.of(), w.edit("config.yml", "wreck-hours: 0", "wreck-hours: 5"));
        w.ticks(40);
        assertEquals(0, loose().all().size());
        assertEquals(0, w.platform.bodies.alive().size());
    }

    // ------------------------------------------------------------------ picking up

    @Test
    void onlyThoseTheConfigAllowsPickItUp() {
        LooseDrones.Lying l = wreck();
        take(other, l);
        assertTrue(other.received.isEmpty());
        assertTrue(other.lastMessage().contains("Pilot"), other.lastMessage());
        w.core.turrets().trust().add(pilot.id, other.id, "Other");
        take(other, l);
        assertEquals(1, other.received.size());
        assertTrue(w.platform.drone(last(other)).broken());
        assertEquals(0, loose().all().size());
        assertEquals(0, w.platform.bodies.alive().size());
        assertTrue(pilot.lastMessage().contains("Other"), "the owner hears who took it");
    }

    @Test
    void ownerAndEveryoneAreTheOtherTwoRules() {
        LooseDrones.Lying l = wreck();
        w.core.turrets().trust().add(pilot.id, other.id, "Other");
        w.edit("config.yml", "who-can-pick-up: trusted", "who-can-pick-up: owner");
        take(other, l);
        assertTrue(other.received.isEmpty());
        w.edit("config.yml", "who-can-pick-up: owner", "who-can-pick-up: everyone");
        take(w.join("Stranger"), l);
        assertEquals(0, loose().all().size());
    }

    @Test
    void anOwnersFriendsAreKnownWhileTheOwnerIsAway() {
        LooseDrones.Lying l = wreck();
        w.core.turrets().trust().add(pilot.id, other.id, "Other");
        w.leave(pilot);
        w.ticks(40);
        Mocks.TestPlayer stranger = w.join("Stranger");
        take(stranger, l);
        assertTrue(stranger.received.isEmpty());
        take(other, l);
        assertEquals(1, other.received.size());
    }

    @Test
    void aFullInventoryPicksNothingUp() {
        LooseDrones.Lying l = wreck();
        for (int i = 0; i < 36; i++) {
            w.platform.putItem(pilot.player, i, "DIRT", null, 1);
        }
        take(pilot, l);
        assertTrue(pilot.received.isEmpty());
        assertEquals(1, loose().all().size());
    }

    // ------------------------------------------------------------------ repairing

    @Test
    void aRepairCostsHalfOfWhatTheDroneCostAndItBelongsToWhoeverPaid() {
        LooseDrones.Lying l = wreck();
        w.core.turrets().trust().add(pilot.id, other.id, "Other");
        take(other, l);
        w.platform.setItem(other.player, 3, last(other));
        DroneItems.Mark mark = loose().carried(other.player).get(3);
        assertNotNull(mark);
        w.platform.wallet.set(other.player, 40);
        assertEquals("repair.cant-afford", loose().mend(other.player, 3, mark.unit(), null, () -> { }).key());
        w.platform.wallet.set(other.player, 200);
        assertTrue(loose().mend(other.player, 3, mark.unit(), null, () -> { }).ok());
        assertEquals(125, w.platform.wallet.balance(other.player), "half of 150");
        assertNull(w.platform.item(other.player, 3));
        ItemStack whole = last(other);
        assertFalse(w.platform.drone(whole).broken());
        assertEquals(mark.unit(), w.platform.drone(whole).unit());
        hold(other, whole);
        loose().putIn(other.player, false);
        Drone d = bay(other).drone("machine_gun");
        assertEquals(mark.unit(), d.id());
        assertEquals(other.id, d.owner());
        assertEquals(0, d.damageTaken());
        assertEquals(50, d.ammo().total(), "with the ammo that was in it");
        assertNull(held(other));
        assertTrue(w.drones().summon(other.player, "machine_gun").ok());
    }

    @Test
    void everyUpgradeMakesTheRepairDearer() {
        bundled();
        Drone d = w.unlock(pilot);
        assertEquals(50, loose().price(d));
        DronesCore.apply(d, w.drones().type("machine_gun").def().upgrades(null), (UpgradeTrack t) -> 3);
        assertEquals(1800, loose().price(d));
    }

    // ------------------------------------------------------------------ in and out of the bay

    @Test
    void aDroneTakenOutKeepsEverythingAndACopyOfItsItemIsWorthless() {
        Drone d = w.unlock(pilot);
        d.setLevel(2);
        d.setDamageTaken(7);
        d.ammo().load(List.of(new AmmoAccount.Entry("light", 20, true)));
        assertTrue(w.drones().takeOut(pilot.player, "machine_gun").ok());
        w.ticks(100);
        assertEquals(1, pilot.received.size(), pilot.messages.toString());
        assertNull(bay(pilot).drone("machine_gun"));
        ItemStack item = last(pilot);
        hold(pilot, item);
        loose().putIn(pilot.player, false);
        Drone back = bay(pilot).drone("machine_gun");
        assertEquals(d.id(), back.id());
        assertEquals(2, back.level());
        assertEquals(7, back.damageTaken());
        assertEquals(20, back.ammo().total());
        hold(other, item); // a copy
        loose().putIn(other.player, false);
        assertNull(bay(other).drone("machine_gun"));
        assertTrue(other.lastMessage().contains("copy"), other.lastMessage());
        assertNull(held(other));
        w.ticks(100);
        w.leave(pilot);
        w.rejoin(pilot);
        assertEquals(d.id(), bay(pilot).drone("machine_gun").id(), "stored in the bay");
    }

    @Test
    void aDroneThatIsOutOrWasJustHitStaysInTheBay() {
        Drone d = w.unlock(pilot);
        ActiveDrone a = w.summon(pilot);
        assertEquals("loose.put-away-first", w.drones().takeOut(pilot.player, "machine_gun").key());
        assertTrue(w.drones().hits().bodyHit(new DroneBodies.Tag(d.id(), a.generation(), pilot.id), other.player, 3));
        w.drones().deactivate(pilot.player);
        assertEquals("loose.just-hit", w.drones().takeOut(pilot.player, "machine_gun").key());
        w.platform.now += 11_000;
        assertTrue(w.drones().takeOut(pilot.player, "machine_gun").ok());
    }

    @Test
    void aBayHoldsOneOfEachTypeAndASecondOneBoughtIsAnItem() {
        w.platform.wallet.set(pilot.player, 1000);
        assertTrue(w.drones().buy(pilot.player, "machine_gun").ok());
        assertTrue(pilot.received.isEmpty());
        assertTrue(w.drones().buy(pilot.player, "machine_gun").ok());
        assertEquals(1, pilot.received.size());
        assertEquals(700, w.platform.wallet.balance(pilot.player));
        ItemStack second = last(pilot);
        hold(pilot, second);
        loose().putIn(pilot.player, false);
        assertSame(second, held(pilot), "refused: it stays in the hand");
        assertTrue(pilot.lastMessage().contains("already"), pilot.lastMessage());
    }

    @Test
    void aDatabaseThatDoesNotAnswerGivesTheItemBack() {
        loose().make(other.player, w.drones().type("laser"), 1, ok -> assertTrue(ok));
        ItemStack item = last(other);
        hold(other, item);
        w.core.turrets().storage().close();
        loose().putIn(other.player, false);
        assertSame(item, other.received.getLast());
        assertNull(bay(other) == null ? null : bay(other).drone("laser"));
    }

    // ------------------------------------------------------------------ standing on the ground

    @Test
    void aDroneStandsWhereItIsPutAndTheMostIsKeptTo() {
        w.edit("config.yml", "placed-per-player: 10", "placed-per-player: 1");
        for (int i = 0; i < 2; i++) {
            loose().make(pilot.player, w.drones().type("laser"), 2, ok -> assertTrue(ok));
            hold(pilot, last(pilot));
            loose().place(pilot.player, false, new Location(Mocks.WORLD, 3 + i, 64, 0, 90, 0));
        }
        assertEquals(1, loose().all().size());
        assertNotNull(held(pilot), "the second one stays in the hand");
        LooseDrones.Lying l = loose().all().iterator().next();
        assertEquals(LooseDrones.How.PLACED, l.spot.how());
        assertFalse(l.broken());
        assertEquals("ironroost:drone/laser", w.platform.bodies.alive().getFirst().look.customModelData());
        int had = pilot.received.size();
        take(pilot, l);
        assertEquals(had + 1, pilot.received.size());
    }

    // ------------------------------------------------------------------ health

    @Test
    void healthComesBackEveryTenSecondsAndTwiceAsFastInTheBay() {
        bundled();
        Drone d = w.unlock(pilot);
        d.setDamageTaken(20);
        w.ticks(20 * 21);
        assertEquals(16, d.damageTaken(), 1.01, "in the bay every 5 s");
        d.setDamageTaken(20);
        w.summon(pilot);
        w.ticks(20 * 41);
        assertEquals(16, d.damageTaken(), 1.01, "out every 10 s");
    }

    // ------------------------------------------------------------------ mobs

    @Test
    void mobsHurtADroneByTheirRealDamageUnlessTheyIgnoreDrones() {
        Drone d = w.unlock(pilot);
        ActiveDrone a = w.summon(pilot);
        DroneBodies.Tag tag = new DroneBodies.Tag(d.id(), a.generation(), pilot.id);
        Zombie z = w.zombie(1, 64, 0);
        assertTrue(w.drones().hits().struck(tag, z, 4.5));
        assertEquals(4.5, d.damageTaken());
        assertFalse(w.drones().hits().struck(tag, z, 4.5), "once every half second");
        w.ticks(10);
        w.edit("config.yml", "  mobs: neutral", "  mobs: ignore");
        assertFalse(w.drones().hits().struck(tag, z, 4.5));
    }

    @Test
    void aMobThatWasShotGoesForTheDrone() {
        LivingEntity stand = Mocks.mob(org.bukkit.entity.ArmorStand.class, EntityType.ARMOR_STAND, 0, 66, 0, 20);
        Drone d = w.unlock(pilot);
        d.ammo().load(List.of(new AmmoAccount.Entry("light", 50, true)));
        ActiveDrone a = w.summon(pilot);
        ((FakePlatform.FakeBody) a.body()).entity = stand;
        Zombie z = w.zombie(6, 64, 0);
        w.ticks(15);
        assertTrue(w.droneShotsAt(z) > 0);
        org.mockito.Mockito.verify(z, org.mockito.Mockito.atLeastOnce()).setTarget(stand);
    }
}
