package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.damage.DamageSpec;
import tw.sunlittown.ironroost.gun.explode.ExplosionSpec;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Overall review of 1.1.0, part 3 (cross-feature interactions): gun bullets, knives and blasts against turrets, where a
 * gun blast counts as fired from for the no-PvP areas, and money reloads following the {@code money} settings.
 */
class R3ReviewTest {

    @TempDir
    Path dir;

    /** A burst turret of {@code owner} at this block (the block is solid for bullets too). */
    static Turret turret(BlastWorld b, Mocks.TestPlayer owner, int x, int y, int z) {
        var type = b.w.core.turrets().types().get("burst");
        BlockPos pos = new BlockPos("world", x, y, z);
        b.w.platform.putBlock(pos, type.block());
        b.w.port().stone(x, y, z);
        Turret t = b.w.core.turrets().service().place(owner.player, type, pos);
        assertNotNull(t);
        return t;
    }

    double damageTaken(BlastWorld b, Turret t) {
        return b.w.core.turrets().health().damageTaken(t);
    }

    /** One explosion of this gun at {@code at}, fired by {@code shooter} from {@code from}. */
    static GunExplosions.Report blast(BlastWorld b, Mocks.TestPlayer shooter, String gun, Vector from, Vector at) {
        GunType type = b.w.type(gun);
        var world = shooter.player.getWorld();
        return b.guns().explosions().explode(new GunFiring.Shot(shooter.id, gun, type.part(DamageSpec.class), world, from),
                type.part(ExplosionSpec.class), world, at);
    }

    @Test
    void aBulletOnATurretBlockTakesHealthOffItInTheShootersName() {
        BlastWorld b = new BlastWorld(dir.resolve("a"), List.of());
        Mocks.TestPlayer bob = b.w.join("Bob");
        Turret t = turret(b, bob, 0, 65, 10);
        b.hold("rifle", 1);
        b.pull();
        b.ticks(2);
        assertTrue(damageTaken(b, t) > 0, "Ann's rifle bullet hurts Bob's turret, as an arrow would");
    }

    @Test
    void theOwnersOwnBulletDoesntHurtTheirTurret() {
        BlastWorld b = new BlastWorld(dir.resolve("b"), List.of());
        Turret t = turret(b, b.ann, 0, 65, 10);
        b.hold("rifle", 1);
        b.pull();
        b.ticks(2);
        assertEquals(0, damageTaken(b, t), "health.who-can-damage.owner is false");
    }

    @Test
    void aGunBlastHurtsNearbyTurretsWithBlockDamageOffAndSparesTheShootersOwn() {
        BlastWorld b = new BlastWorld(dir.resolve("c"), List.of());
        Mocks.TestPlayer bob = b.w.join("Bob");
        Turret bobs = turret(b, bob, 2, 64, 10);
        Turret anns = turret(b, b.ann, -2, 64, 10);
        GunExplosions.Report r = blast(b, b.ann, "rocket-launcher", new Vector(0, 65.6, 0), new Vector(0, 64.5, 10));
        assertEquals("block-damage-off", r.blocksRefusal());
        assertTrue(damageTaken(b, bobs) > 0, "Bob's turret is in the blast");
        assertEquals(0, damageTaken(b, anns), "Ann's own blast doesn't hurt her turret");
    }

    @Test
    void aFlashbangHurtsNoTurret() {
        BlastWorld b = new BlastWorld(dir.resolve("d"), List.of());
        Mocks.TestPlayer bob = b.w.join("Bob");
        Turret t = turret(b, bob, 1, 64, 10);
        blast(b, b.ann, "flashbang", new Vector(0, 65.6, 0), new Vector(0, 64.5, 10));
        assertEquals(0, damageTaken(b, t));
    }

    @Test
    void aBlastFiredFromANoPvpAreaHurtsNoPlayerWhereverItLands() {
        BlastWorld b = new BlastWorld(dir.resolve("e"), List.of());
        Mocks.TestPlayer bob = b.w.join("Bob");
        bob.at(2, 64, 10);
        b.w.port().entities.add(bob.player);
        LivingEntity zombie = b.zombie(-2, 64, 10);
        b.w.platform.regions.installed = true;
        b.w.platform.regions.denyPvp(0, 0); // where Ann stands
        b.w.core.turrets().reload();
        GunExplosions.Report r = blast(b, b.ann, "rocket-launcher", new Vector(0, 65.6, 0), new Vector(0, 64.5, 10));
        GunExplosions.Hurt onBob = r.hurt().stream().filter(h -> h.target() == bob.player).findFirst().orElseThrow();
        assertEquals("worldguard", onBob.refusal(), "thrown out of a safe area, as for a bullet");
        GunExplosions.Hurt onZombie = r.hurt().stream().filter(h -> h.target() == zombie).findFirst().orElseThrow();
        assertNull(onZombie.refusal(), "mobs are still hurt");

        // fired from outside it, the same blast hurts Bob
        GunExplosions.Report outside = blast(b, b.ann, "rocket-launcher", new Vector(5, 65.6, 0), new Vector(0, 64.5, 10));
        assertNull(outside.hurt().stream().filter(h -> h.target() == bob.player).findFirst().orElseThrow().refusal());
    }

    // ------------------------------------------------------------------ money reloads

    static void money(GunWorld w, Path dir, String key, Object value) throws Exception {
        java.io.File f = dir.resolve("config.yml").toFile();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        y.set("money." + key, value);
        y.save(f);
        w.core.turrets().reload();
    }

    @Test
    void moneyPaidForAReloadGoesIntoTheIncomeAccount() throws Exception {
        Path d = dir.resolve("f");
        ReloadWorld r = new ReloadWorld(d);
        money(r.w, d, "income-account", "Bank");
        r.hold("cash");
        r.setItemMagazine(0);
        r.w.platform.wallet.set(r.ann.player, 32);
        double total = r.w.platform.wallet.total();
        r.reloadKey();
        r.ticks(6);
        assertEquals(6, r.memory().magazine());
        assertEquals(30, r.w.platform.wallet.accounts.getOrDefault("Bank", 0.0), 1e-9,
                "the 30 paid went to the treasury, as the shops' money does");
        assertEquals(total, r.w.platform.wallet.total(), 1e-9);
    }

    @Test
    void moneyTurnedOffStopsMoneyReloadsLikeEveryOtherMoneyPrice() throws Exception {
        Path d = dir.resolve("g");
        ReloadWorld r = new ReloadWorld(d);
        money(r.w, d, "enabled", false);
        r.hold("cash");
        r.setItemMagazine(0);
        r.w.platform.wallet.set(r.ann.player, 100);
        assertEquals(GunReloading.Start.NO_ECONOMY,
                r.w.guns().reloading().start(r.ann.player, r.holder(), r.w.type("cash"), r.memory(), r.w.now()));
        assertEquals(List.of("cash"), r.w.guns().reloading().moneyGunsWithoutEconomy());
        assertEquals(100, r.w.platform.wallet.balance(r.ann.player), 1e-9);
    }

    @Test
    void wholeAmountsRoundAReloadsPriceUpAsForEveryOtherPrice() throws Exception {
        Path d = dir.resolve("h");
        ReloadWorld r = new ReloadWorld(d, new String[] {"halfcash.yml", ReloadWorld.CASH.replace("money-per-round: 5",
                "money-per-round: 2.5").replace("magazine: 10", "magazine: 3")});
        money(r.w, d, "whole-amounts", true);
        r.w.platform.wallet.integerOnly = false; // an economy that would take 2.5 as asked
        r.hold("halfcash");
        r.setItemMagazine(0);
        r.w.platform.wallet.set(r.ann.player, 100);
        r.reloadKey();
        r.ticks(6);
        int loaded = r.memory().magazine();
        assertEquals(3, loaded, "it loads");
        double paid = 100 - r.w.platform.wallet.balance(r.ann.player);
        assertEquals(Math.rint(paid), paid, 1e-9, "only whole amounts were taken: " + paid);
        assertEquals(8, paid, 1e-9, "3 rounds at 2.5 = 7.5, rounded up to 8 as every price is");
    }
}
