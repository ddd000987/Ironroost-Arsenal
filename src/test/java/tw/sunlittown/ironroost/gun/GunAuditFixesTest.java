package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** Small gun fixes from the 0.11.0 audit: money reloads, kept guns, the drop key and switching guns off. */
class GunAuditFixesTest {

    @TempDir
    Path dir;

    /** A rocket that also hurts what it flies into, and a gun quick enough to fire twice in one tick. */
    static final String ROCKET = """
            shoot:
              mode: semi
              projectile-speed: 30
              projectile: {gravity: 0, range: 50, trail: ""}
            reload:
              ammo: none
            damage:
              base: 5
            explosion:
              shape: sphere
              radius: 2
              damage: 4
            """;

    static final String TWIN = """
            shoot:
              mode: auto
              shots-per-second: 40
              projectile-speed: 100
              projectile: {hitscan: true, range: 50, trail: ""}
            reload:
              magazine: 10
              ammo: none
            damage:
              base: 1
            """;

    private BlastWorld kickingWorld() {
        BlastWorld b = new BlastWorld(dir, java.util.List.of("block-damage: false"),
                new String[] {"rocket_test.yml", ROCKET}, new String[] {"twin.yml", TWIN});
        b.ann.at(0.5, 64, 0);
        b.zombie(0.5, 64, 9);
        // as an anti-cheat that kicks from the damage event does
        b.w.platform.eventListeners.add(e -> {
            if (e instanceof tw.sunlittown.ironroost.api.event.GunHitEvent hit && !hit.explosion()) {
                b.guns().playerLeft(b.ann.player);
            }
        });
        return b;
    }

    @Test
    void aShooterKickedByARocketsDirectHitDoesNotStopTheTick() {
        BlastWorld b = kickingWorld();
        b.hold("rocket_test", 1);
        b.pull();
        b.ticks(20);
        assertEquals(1, b.w.platform.events(tw.sunlittown.ironroost.api.event.GunHitEvent.class).size());
        assertEquals(0, b.guns().explosions().flyingCount());
        assertTrue(b.blasts().isEmpty(), "their rocket vanishes without going off");
    }

    @Test
    void aShooterKickedByTheirOwnHitFiresNothingMore() {
        BlastWorld b = kickingWorld();
        ItemStack gun = b.hold("twin", 1);
        b.pull();
        b.ticks(3);
        assertEquals(1, b.w.platform.events(tw.sunlittown.ironroost.api.event.GunHitEvent.class).size());
        assertEquals(9, b.w.port().read(gun).orElseThrow().stack().magazine(), "the one round fired is written");
    }

    private void config(ReloadWorld r, String key, Object value) {
        try {
            java.io.File f = dir.resolve("config.yml").toFile();
            YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
            y.set(key, value);
            y.save(f);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        r.w.core.turrets().reload();
    }

    @Test
    void wholeAmountsLoadAsManyRoundsAsTheMoneyPaysFor() {
        ReloadWorld r = new ReloadWorld(dir, new String[] {"dimes.yml",
                ReloadWorld.CASH.replace("money-per-round: 5", "money-per-round: 0.1").replace("magazine: 10", "magazine: 30")});
        config(r, "money.whole-amounts", true);
        r.hold("dimes");
        r.setItemMagazine(0);
        r.w.platform.wallet.set(r.ann.player, 1.5); // 14 rounds round up to 2; 10 rounds cost exactly 1
        r.reloadKey();
        r.ticks(10);
        assertEquals(10, r.memory().magazine());
        assertEquals(0.5, r.w.platform.wallet.balance(r.ann.player), 1e-9);
    }

    @Test
    void aGunKeptThroughDeathLosesItsStateModel() {
        try {
            Files.writeString(dir.resolve("config.yml"), "config-version: 1\nguns:\n  resource-pack:\n    state-models: true\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("pistol");
        r.ann.sprinting = true;
        r.tick();
        assertEquals(List.of("ironroost:pistol", "sprint"), r.w.port().stringsOf(r.w.port().itemAt(r.ann.player, 0)));
        when(r.ann.player.isDead()).thenReturn(true);
        r.w.guns().hands().died(r.ann.player, new ArrayList<>()); // keepInventory: nothing drops
        assertEquals(List.of("ironroost:pistol"), r.w.port().stringsOf(r.w.port().itemAt(r.ann.player, 0)));
        r.ticks(20);
        assertEquals(List.of("ironroost:pistol"), r.w.port().stringsOf(r.w.port().itemAt(r.ann.player, 0)),
                "nor while still dead");
    }

    @Test
    void theDropKeyReloadsOnlyTheGunItWasPressedOn() {
        ReloadWorld r = new ReloadWorld(dir);
        r.ammo("pistol-round", 20);
        ItemStack other = r.w.guns().newItem(r.w.type("pistol"));
        r.hold("pistol");
        r.setItemMagazine(2);
        r.w.port().put(r.ann.player, 1, other);
        r.w.port().write(r.ann.player, 1, r.w.port().at(r.ann.player, 1).orElseThrow().withMagazine(1)); // room to load
        assertTrue(r.w.guns().keys().dropKey(r.ann.player, r.w.port().itemAt(r.ann.player, 0)), "the drop is cancelled");
        r.w.port().select(r.ann.player, 1); // another slot before the next tick
        r.w.guns().keys().slotChanged(r.ann.player, 1);
        r.ticks(2);
        assertNull(r.w.guns().holderIfAny(r.ann.id).job(), "the gun now in hand is not reloaded");
    }

    @Test
    void switchingGunsOffEndsTheReloadUnderWay() {
        ReloadWorld r = new ReloadWorld(dir);
        r.ammo("pistol-round", 20);
        r.hold("pistol");
        r.setItemMagazine(2);
        r.reloadKey();
        r.ticks(2);
        assertNotNull(r.w.guns().holderIfAny(r.ann.id).job());
        config(r, "guns.enabled", false);
        assertFalse(r.w.guns().settings().enabled());
        assertNull(r.w.guns().holderIfAny(r.ann.id).job());
        assertFalse(r.w.guns().holderIfAny(r.ann.id).reloading());
        config(r, "guns.enabled", true);
        r.ticks(60);
        assertEquals(2, r.item().magazine(), "the old reload does not finish by itself");
    }
}
