package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Tests the magazine durability bar ({@link AmmoBar}): full/half/empty scaling, live updates during fire without
 * fighting write-back, per-shell reload updates, infinite ammo, no bar on throwables/knife/stim, throttling and
 * disabling via config, moving the gun mid-fire, and vanilla interaction protection.
 */
class AmmoBarTest {

    @TempDir
    Path dir;

    @Test
    void barAtFullHalfEmptyAndNeverReachesMaxDamage() {
        assertEquals(1, AmmoBar.damage(30, 30), "full magazine shows full green bar (damage 1, not hidden at 0)");
        assertEquals(500, AmmoBar.damage(15, 30), "half magazine shows half bar");
        assertEquals(AmmoBar.MAX_DAMAGE - 1, AmmoBar.damage(0, 30), "empty magazine shows empty bar");
        assertEquals(1, AmmoBar.damage(1, 1), "single-shot magazine full");
        assertEquals(AmmoBar.MAX_DAMAGE - 1, AmmoBar.damage(0, 1), "single-shot magazine empty");
        assertEquals(0, AmmoBar.damage(0, 0), "no magazine -> no bar");

        for (int mag = 1; mag <= 100; mag++) {
            for (int rounds = 0; rounds <= mag; rounds++) {
                int dmg = AmmoBar.damage(rounds, mag);
                assertTrue(dmg >= 1 && dmg < AmmoBar.MAX_DAMAGE,
                        "damage must stay in [1, MAX_DAMAGE - 1] for " + rounds + "/" + mag + ", got " + dmg);
            }
        }
    }

    @Test
    void barUpdatesLiveDuringFireWithoutFightingWriteBack() throws IOException {
        ReloadWorld r = new ReloadWorld(dir);
        everyoneHasThePack(r);
        r.hold("pistol"); // magazine 7
        ItemStack pistol = r.w.port().itemAt(r.ann.player, 0);
        int[] initial = r.w.port().ammoBars.get(pistol);
        assertNotNull(initial);
        assertEquals(AmmoBar.MAX_DAMAGE, initial[0]);
        assertEquals(1, initial[1], "full magazine starts at damage 1");

        // fire one shot: bar updates on the tick, BEFORE idle write-back (20 ticks)
        r.pull();
        r.tick();
        assertEquals(6, r.memory().magazine());
        assertEquals(7, r.item().magazine(), "PDC is still unwritten before idle write-back");
        int[] afterShot = r.w.port().ammoBars.get(pistol);
        assertEquals(AmmoBar.damage(6, 7), afterShot[1], "bar updated live while firing");
        assertFalse(r.w.port().ammoBarUpdates.isEmpty());

        // empty the magazine
        for (int i = 0; i < 6; i++) {
            r.ticks(8);
            r.pull();
            r.tick();
        }
        assertEquals(0, r.memory().magazine());
        assertEquals(AmmoBar.MAX_DAMAGE - 1, r.w.port().ammoBars.get(pistol)[1], "empty bar at 0 rounds");
        assertTrue(r.w.port().ammoBars.get(pistol)[1] < r.w.port().ammoBars.get(pistol)[0], "never reaches max damage");
    }

    @Test
    void shellByShellReloadUpdatesBarStepByStep() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("shotgun"); // bundled shotgun: magazine 8, stepwise reload (1 shell per load)
        ItemStack shotgun = r.w.port().itemAt(r.ann.player, 0);
        r.ammo("shotgun-shell", 10);

        // fire 3 shells
        for (int i = 0; i < 3; i++) {
            r.pull();
            r.ticks(25);
        }
        assertEquals(5, r.memory().magazine());
        int dmgAt5 = r.w.port().ammoBars.get(shotgun)[1];
        assertEquals(AmmoBar.damage(5, 8), dmgAt5);

        // start stepwise reload and watch bar step up shell by shell
        r.reloadKey();
        int prevRounds = 5;
        int prevDmg = dmgAt5;
        int stepsObserved = 0;
        for (int t = 0; t < 120 && r.memory().magazine() < 8; t++) {
            r.tick();
            int cur = r.memory().magazine();
            if (cur > prevRounds) {
                int curDmg = r.w.port().ammoBars.get(shotgun)[1];
                assertEquals(AmmoBar.damage(cur, 8), curDmg, "bar matches shell count " + cur);
                assertTrue(curDmg < prevDmg, "damage decreases as shells load");
                prevRounds = cur;
                prevDmg = curDmg;
                stepsObserved++;
            }
        }
        assertEquals(3, stepsObserved, "shotgun loaded 3 shells step by step");
        assertEquals(8, r.memory().magazine());
        assertEquals(1, r.w.port().ammoBars.get(shotgun)[1], "back to full green bar");
    }

    @Test
    void infiniteAmmoShowsBarTheSameWay() {
        ReloadWorld r = new ReloadWorld(dir);
        r.ann.with(GunsCore.PERM_INFINITE);
        r.hold("pistol");
        ItemStack pistol = r.w.port().itemAt(r.ann.player, 0);
        assertEquals(1, r.w.port().ammoBars.get(pistol)[1]);
        r.pull();
        r.tick();
        assertEquals(7, r.memory().magazine());
        assertEquals(1, r.w.port().ammoBars.get(pistol)[1], "still shows full green bar with infinite ammo");
    }

    @Test
    void itemsWithoutMagazineShowNoBar() {
        tw.sunlittown.turrets.testkit.RetiredUnits.guns(dir);
        GunWorld w = new GunWorld(dir, java.util.List.of(), true);
        var ann = w.join("Ann");
        for (String id : new String[] {"grenade", "cluster-grenade", "flashbang", "semtex", "airstrike", "knife", "stim"}) {
            ItemStack item = w.hold(ann, id, 0);
            w.tick();
            assertNull(w.port().ammoBars.get(item), id + " must show no durability bar");
        }
    }

    private void everyoneHasThePack(ReloadWorld r) throws IOException {
        GunShopTest.edit(dir, "config.yml", "    assume-loaded: false", "    assume-loaded: true");
        r.w.core.turrets().reload();
    }

    @Test
    void playersNotKnownToHaveThePackGetFewerUpdates() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.tick();
        r.pull();
        r.tick();
        r.w.port().ammoBarUpdates.clear();
        for (int i = 0; i < 3; i++) { // three more shots within the 20 ticks
            r.ticks(3);
            r.pull();
            r.tick();
        }
        assertEquals(0, r.w.port().ammoBarUpdates.size(), "their hand would bob at every shot");
        r.ticks(20);
        ItemStack rifle = r.w.port().itemAt(r.ann.player, 0);
        assertEquals(AmmoBar.damage(r.memory().magazine(), 30), r.w.port().ammoBars.get(rifle)[1], "right in the end");
    }

    @Test
    void updateTicksThrottlesAndDisabledHidesBar() throws IOException {
        ReloadWorld r = new ReloadWorld(dir);
        GunShopTest.edit(dir, "config.yml", "    update-ticks: 1", "    update-ticks: 10");
        everyoneHasThePack(r);
        r.hold("rifle"); // auto 10 shots/s
        ItemStack rifle = r.w.port().itemAt(r.ann.player, 0);
        r.tick(); // sync initial bar
        r.w.port().ammoBarUpdates.clear();

        // fire 2 shots within 5 ticks: first updates, second waits for throttle window
        r.pull();
        r.tick();
        int updatesAfterFirst = r.w.port().ammoBarUpdates.size();
        assertEquals(1, updatesAfterFirst);
        r.ticks(3);
        r.pull();
        r.tick();
        assertEquals(1, r.w.port().ammoBarUpdates.size(), "throttled within update-ticks window");
        r.ticks(10);
        assertTrue(r.w.port().ammoBarUpdates.size() >= 2, "catches up once update-ticks elapses");

        // disable ammo-bar: bar is cleared on held gun
        GunShopTest.edit(dir, "config.yml", "  ammo-bar:\n    enabled: true", "  ammo-bar:\n    enabled: false");
        r.w.core.turrets().reload();
        r.tick();
        assertNull(r.w.port().ammoBars.get(rifle), "bar hidden when guns.ammo-bar.enabled is false");
    }

    @Test
    void movingGunMidFireDoesNotDuplicateRoundsOrCorruptOtherSlots() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("pistol"); // 7 rounds in slot 0
        ItemStack pistol = r.w.port().itemAt(r.ann.player, 0);
        ItemStack other = r.w.port().item(r.w.type("rifle").newStack(java.util.UUID.randomUUID()));

        // fire 2 shots
        r.pull();
        r.ticks(7);
        r.pull();
        r.tick();
        assertEquals(5, r.memory().magazine());

        // player clicks inventory and moves pistol from slot 0 to slot 3, puts rifle in slot 0
        r.w.guns().keys().inventoryClicked(r.ann.player);
        assertEquals(5, r.w.port().data.get(pistol).magazine(), "inventory click wrote back 5 rounds");
        r.w.port().put(r.ann.player, 0, other);
        r.w.port().put(r.ann.player, 3, pistol);
        r.w.port().select(r.ann.player, 3);
        r.w.guns().keys().slotChanged(r.ann.player, 3);
        r.ticks(25);

        assertEquals(5, r.w.inSlot(r.ann, 3).magazine(), "no duplicated rounds after moving mid-fire");
        assertEquals(AmmoBar.damage(5, 7), r.w.port().ammoBars.get(pistol)[1], "bar matches 5 rounds");
        assertEquals(30, r.w.inSlot(r.ann, 0).magazine(), "other gun untouched");
    }

    @Test
    void vanillaInteractionsDoNotChangeBar() {
        ItemStack gun = mock(ItemStack.class);
        ItemStack other = mock(ItemStack.class);
        java.util.function.Predicate<ItemStack> isGun = i -> i == gun;
        // grindstone (non-anvil) blocked
        assertTrue(GunIngredients.blocksResult(false, new ItemStack[] {gun, null}, isGun));
        // anvil repair/combine blocked, rename allowed
        assertFalse(GunIngredients.blocksResult(true, new ItemStack[] {gun, null}, isGun));
        assertTrue(GunIngredients.blocksResult(true, new ItemStack[] {gun, other}, isGun));
        assertTrue(GunIngredients.blocksResult(true, new ItemStack[] {other, gun}, isGun));
        // crafting table combine blocked
        assertTrue(GunIngredients.anyGun(isGun, gun, gun));
    }
}
