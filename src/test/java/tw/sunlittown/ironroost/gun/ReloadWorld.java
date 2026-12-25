package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

/**
 * A server with the bundled guns (rifle, pistol, smg, shotgun) and a few test guns, Ann holding a gun in slot 0, and
 * shortcuts for the reload tests: ammo in her inventory (slots 9-35), the reload and switch-ammo keys, what came back.
 */
final class ReloadWorld {

    /** A gun taking two kinds of ammo, with a slide. */
    static final String DUO = """
            shoot: {mode: semi, delay-between-shots: 0, projectile-speed: 100, projectile: {range: 10, trail: ""}}
            reload:
              magazine: 10
              ammo: [rifle-round, pistol-round]
              duration-ticks: 10
            action: {type: slide, open-ticks: 2, close-ticks: 3}
            """;

    /** A gun loaded with money: 5 a round. */
    static final String CASH = """
            shoot: {mode: semi, delay-between-shots: 0, projectile-speed: 100, projectile: {range: 10, trail: ""}}
            reload:
              magazine: 10
              ammo: money
              money-per-round: 5
              duration-ticks: 6
            """;

    /** A gun with a lever worked after every shot. */
    static final String LEVER = """
            shoot: {mode: semi, delay-between-shots: 0, projectile-speed: 100, projectile: {range: 10, trail: ""}}
            reload:
              magazine: 5
              ammo: [rocket]
              duration-ticks: 10
            action: {type: lever, open-ticks: 4, close-ticks: 4}
            """;

    /** A revolver: every reload opens the cylinder. Named {@code wheelgun} so the bundled revolver is not merged into it. */
    static final String REVOLVER = """
            shoot: {mode: semi, delay-between-shots: 0, projectile-speed: 100, projectile: {range: 10, trail: ""}}
            reload:
              magazine: 6
              ammo: [pistol-round]
              duration-ticks: 10
            action: {type: revolver, open-ticks: 5, close-ticks: 5}
            """;

    final ShotWorld s;
    final GunWorld w;
    final Mocks.TestPlayer ann;
    /** Items handed back to Ann already counted by {@link #returned}. */
    private int receivedSeen;

    ReloadWorld(Path dir) {
        this(dir, new String[0][]);
    }

    /** With more gun files ({@code name.yml}, text) next to the test guns above. */
    ReloadWorld(Path dir, String[]... extra) {
        String[][] files = new String[4 + extra.length][];
        files[0] = new String[] {"duo.yml", DUO};
        files[1] = new String[] {"cash.yml", CASH};
        files[2] = new String[] {"lever.yml", LEVER};
        files[3] = new String[] {"wheelgun.yml", REVOLVER};
        System.arraycopy(extra, 0, files, 4, extra.length);
        s = new ShotWorld(dir, files);
        w = s.w;
        ann = s.ann;
    }

    AmmoCatalog catalog() {
        return w.core.turrets().ammo().catalog();
    }

    AmmoItem kind(String id) {
        return catalog().get(id);
    }

    /** Ann takes a new gun of this type in slot 0. */
    void hold(String gun) {
        s.hold(gun);
    }

    /** Puts {@code amount} items of an ammo kind in the first free slot from 9 on. */
    void ammo(String id, int amount) {
        AmmoItem a = kind(id);
        for (int slot = 9; slot <= 35; slot++) {
            if (w.platform.slot(ann.player, slot) == null) {
                w.platform.putItem(ann.player, slot, a.material(), a.id(), amount);
                return;
            }
        }
        throw new IllegalStateException("inventory full");
    }

    /** Items of a kind in Ann's inventory, plus those handed back to her (each handed-back item counted once). */
    int carried(String id) {
        AmmoItem a = kind(id);
        return w.platform.count(ann.player, PlayerItems.ItemMatch.of(a));
    }

    /** Items of a kind handed back to Ann since the last call. */
    long returned(String id) {
        long n = 0;
        List<ItemStack> got = ann.received;
        for (int i = 0; i < got.size(); i++) {
            var st = w.platform.madeItems.get(got.get(i));
            if (st != null && id.equals(st.ammoId())) {
                n += st.amount();
            }
        }
        return n;
    }

    GunsCore.Input reloadKey() {
        return w.guns().keys().input(ann.player, GunTrigger.Key.DROP);
    }

    GunsCore.Input switchKey() {
        ann.sneaking = true;
        try {
            return w.guns().keys().input(ann.player, GunTrigger.Key.SWAP_HANDS);
        } finally {
            ann.sneaking = false;
        }
    }

    GunsCore.Input pull() {
        return s.pull();
    }

    GunHolder holder() {
        return s.holder();
    }

    /** The gun as kept in memory. */
    GunStack memory() {
        return holder().current();
    }

    /** The gun as written on its item (slot 0). */
    GunStack item() {
        return w.inSlot(ann, 0);
    }

    /** Sets the rounds on the gun item in slot 0 (as if fired and written back long ago). */
    void setItemMagazine(int rounds) {
        ItemStack i = w.port().itemAt(ann.player, 0);
        // rounds that were loaded (paid for), not the free magazine a new gun comes with
        w.port().data.put(i, w.port().data.get(i).withMagazine(rounds).withFreeRounds(0));
        w.guns().hands().inHand(ann.player);
    }

    void tick() {
        w.tick();
    }

    void ticks(int n) {
        w.ticks(n);
    }

    String lastBar() {
        return ann.bars.isEmpty() ? "" : ann.bars.getLast();
    }
}
