package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.entity.Zombie;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.DragType;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tw.sunlittown.turrets.listener.TurretListener;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.MenuEvents;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Plan 10.1, asset conservation: random sequences of putting in, taking out, firing, restarting, rejoining and taking
 * a turret down, with one player, one turret and one drone sharing one kind of ammo. After every step the rounds the
 * player owns (inventory, items handed over or dropped, the turret and the drone) are counted:
 *
 * <ul>
 *   <li>putting in, taking out, restarting and rejoining never change the count;</li>
 *   <li>firing only lowers it, by at least one round per hit, and never hands out items;</li>
 *   <li>taking a turret down loses at most the part of an item it held.</li>
 * </ul>
 *
 * A failure prints the seed and the steps so far, so it can be run again.
 */
class AmmoConservationSequenceTest {

    static final int ROUNDS_PER_BOX = 32;
    static final BlockPos TURRET_AT = TestCore.pos(1, 64, -2);

    @TempDir
    Path dir;

    static LongStream seeds() {
        return LongStream.rangeClosed(1, 30);
    }

    @ParameterizedTest
    @MethodSource("seeds")
    void theRoundsAPlayerOwnsAreNeverCreated(long seed) {
        new Run(dir.resolve("s" + seed), seed).go(100);
    }

    @ParameterizedTest
    @MethodSource("seeds")
    void theAmmoBaysNeverCreateOrLoseAmmo(long seed) {
        new Run(dir.resolve("bay" + seed), seed).bays(150);
    }

    /** One random sequence. */
    private static final class Run {
        final SplittableRandom random;
        final long seed;
        final List<String> steps = new ArrayList<>();
        DroneWorld w;
        Mocks.TestPlayer p;
        UUID turretId;
        UUID droneId;
        /** Received items already moved back into the inventory, and dropped items already counted. */
        int receivedSeen;
        long dropped;
        /** Items dropped on the ground of servers that were stopped (still the player's to pick up). */
        long droppedBefore;
        long externallyGiven;

        Run(Path dir, long seed) {
            this.seed = seed;
            this.random = new SplittableRandom(seed);
            LegacyAmmo.install(dir);
            w = new DroneWorld(dir);
            p = w.join("Pilot");
            droneId = w.unlock(p).id();
            turretId = w.burst(p, TURRET_AT).id();
            w.tick();
        }

        void go(int count) {
            sweep();
            long owned = owned();
            for (int i = 0; i < count; i++) {
                int op = random.nextInt(11);
                long hitsBefore = w.platform.hits.size() + w.platform.droneHits.size();
                long inventoryBefore = boxes();
                long turretHeld = turret() == null ? 0 : turret().ammo();
                long givenBefore = externallyGiven;
                String before = parts();
                String step = step(op);
                steps.add(step + "   [" + before + " -> " + parts() + "]");
                for (int t = 0; t < 3; t++) {
                    w.tick();
                }
                sweep();
                long now = owned();
                switch (op) {
                    case 0 -> { // more ammo from outside
                        long gift = (externallyGiven - givenBefore) * ROUNDS_PER_BOX;
                        check(now == owned + gift, "a gift of " + gift + " rounds changed the count by " + (now - owned));
                    }
                    case 7 -> { // firing
                        long hits = w.platform.hits.size() + w.platform.droneHits.size() - hitsBefore;
                        check(now <= owned - hits, "firing " + hits + " hits used only " + (owned - now) + " rounds");
                        check(boxes() == inventoryBefore, "firing changed the inventory");
                    }
                    case 9 -> { // the turret is picked up and a new one placed
                        long lost = owned - now;
                        check(lost >= 0 && lost <= turretHeld % ROUNDS_PER_BOX,
                                "picking up a turret with " + turretHeld + " rounds changed the count by " + (now - owned));
                    }
                    default -> check(now == owned, step + " changed the count by " + (now - owned));
                }
                owned = now;
            }
            w.core.stop();
        }

        /** Random clicks, drags and shift-clicks on the turret's and the drone's bay: the count never changes. */
        void bays(int count) {
            put(12);
            sweep();
            MenuEvents menu = new MenuEvents(w.platform, new TurretListener(w.core.turrets()), p);
            long owned = owned();
            for (int i = 0; i < count; i++) {
                String before = parts();
                long given = externallyGiven;
                long beforeBoxes = boxes() + w.platform.onCursor(p.player);
                String step = bayStep(menu);
                if (externallyGiven != given) {
                    owned += (boxes() + w.platform.onCursor(p.player) - beforeBoxes) * ROUNDS_PER_BOX;
                }
                steps.add(step + "   [" + before + " -> " + parts() + "]");
                w.platform.runNextTick();
                for (int t = 0; t < 3; t++) {
                    w.tick();
                }
                sweep();
                long now = owned() + (long) w.platform.onCursor(p.player) * ROUNDS_PER_BOX;
                check(now == owned, step + " changed the count by " + (now - owned));
                owned = now;
            }
            w.core.stop();
        }

        private String bayStep(MenuEvents menu) {
            int op = random.nextInt(12);
            if (menu.view() == null || op == 0) {
                if (random.nextBoolean() && turret() != null) {
                    w.core.turrets().menus().open(p.player, turret(), "ammo");
                    return "open the turret's bay";
                }
                w.drones().menus().openDrone(p.player, "machine_gun");
                menu.click(12, ClickType.LEFT);
                return "open the drone's bay";
            }
            String page = menu.view().page();
            int bay = 9 + random.nextInt(2);
            int slot = random.nextInt(2);
            // most of the time something is on the cursor, as after picking it up in the inventory
            String took = op >= 2 && op <= 6 && random.nextInt(3) > 0 ? pickUp() : "";
            switch (op) {
                case 1 -> {
                    if (w.platform.onCursor(p.player) > 0) {
                        int n = w.platform.onCursor(p.player);
                        w.platform.cursors.remove(p.id);
                        put(n);
                        return page + ": put the cursor down";
                    }
                    if (boxes() < 200) {
                        put(1 + random.nextInt(4));
                        externallyGiven++;
                    }
                    return "more ammo from outside";
                }
                case 2 -> {
                    menu.click(bay, ClickType.LEFT);
                    return page + ": " + took + "left on " + bay;
                }
                case 3 -> {
                    menu.click(bay, ClickType.RIGHT);
                    return page + ": " + took + "right on " + bay;
                }
                case 4 -> {
                    menu.drag(random.nextBoolean() ? DragType.SINGLE : DragType.EVEN, bay);
                    return page + ": " + took + "drag over " + bay;
                }
                case 5 -> {
                    menu.click(bay, ClickType.DOUBLE_CLICK);
                    menu.clickOwn(slot, ClickType.DOUBLE_CLICK);
                    return page + ": " + took + "double clicks";
                }
                case 6 -> {
                    // the same click twice before the page is drawn again, as a fast clicker sends it
                    MenuView open = menu.view();
                    menu.click(bay, ClickType.LEFT);
                    w.platform.openMenus.put(p.player, open);
                    menu.click(bay, ClickType.LEFT);
                    return page + ": " + took + "two clicks on " + bay;
                }
                case 7 -> {
                    menu.clickOwn(slot, ClickType.SHIFT_LEFT);
                    return page + ": shift-click " + slot;
                }
                case 8 -> {
                    menu.click(bay, ClickType.SHIFT_LEFT);
                    return page + ": shift on " + bay;
                }
                case 9 -> {
                    menu.click(26, ClickType.LEFT);
                    return page + ": put all in";
                }
                default -> {
                    menu.click(25, ClickType.LEFT);
                    return page + ": take all out";
                }
            }
        }

        /** Moves a few items from the inventory to the cursor, if it is empty. */
        private String pickUp() {
            for (int slot = 0; slot <= 35 && w.platform.onCursor(p.player) == 0; slot++) {
                PlayerItems.Stack s = w.platform.slot(p.player, slot);
                if (s != null) {
                    int n = 1 + random.nextInt(Math.min(6, s.amount()));
                    w.platform.takeSlot(p.player, slot, n);
                    w.platform.putCursor(p.player, s.material(), s.ammoId(), n);
                    return "pick up " + n + ", ";
                }
            }
            return "";
        }

        String step(int op) {
            switch (op) {
                case 0 -> {
                    int n = 1 + random.nextInt(4);
                    put(n);
                    externallyGiven += n;
                    return "give " + n;
                }
                case 1, 2 -> {
                    int n = 1 + random.nextInt(5);
                    Turret t = turret();
                    int done = t == null ? 0 : w.core.turrets().ammo().deposit(p.player, t, w.light(), n, -1);
                    return "turret deposit " + n + " -> " + done;
                }
                case 3 -> {
                    int n = 1 + random.nextInt(5);
                    Turret t = turret();
                    int done = t == null ? 0 : w.core.turrets().ammo().withdraw(p.player, t, w.light(), n);
                    return "turret withdraw " + n + " -> " + done;
                }
                case 4 -> {
                    Turret t = turret();
                    int done = t == null ? 0 : w.core.turrets().ammo().withdrawAll(p.player, t);
                    return "turret withdraw all -> " + done;
                }
                case 5 -> {
                    return "drone load -> " + w.drones().ammo().load(p.player, null).key();
                }
                case 6 -> {
                    return "drone unload -> " + w.drones().ammo().unload(p.player, null).key();
                }
                case 7 -> {
                    String summon = w.drones().activeOf(p.player) == null ? w.drones().summon(p.player, "machine_gun").key() : "out";
                    Zombie a = w.zombie(5, 64, 0);
                    Zombie b = w.zombie(6, 64, 0);
                    w.platform.onDamage = () -> {
                        if (!w.platform.hits.isEmpty()) w.dead.add(w.platform.hits.getLast().target());
                        if (!w.platform.droneHits.isEmpty()) w.dead.add(w.platform.droneHits.getLast().target());
                    };
                    int ticks = 5 + random.nextInt(30);
                    w.ticks(ticks);
                    w.dead.add(a);
                    w.dead.add(b);
                    return "fire " + ticks + " ticks (drone " + summon + ")";
                }
                case 8 -> {
                    w.core.stop();
                    sweep();
                    long carried = boxes();
                    FakePlatform next = new FakePlatform(w.platform.dataFolder);
                    // the world is kept across the restart: the turret's block is still there
                    next.putBlock(TURRET_AT, w.core.turrets().types().get("burst").block());
                    w = new DroneWorld(next);
                    receivedSeen = p.received.size();
                    droppedBefore += dropped;
                    dropped = 0;
                    w.rejoin(p);
                    put((int) carried);
                    return "restart";
                }
                case 9 -> {
                    Turret t = turret();
                    if (t != null) {
                        w.core.turrets().service().pickUp(p.player, t);
                    }
                    w.platform.putBlock(TURRET_AT, w.core.turrets().types().get("burst").block());
                    var type = w.core.turrets().types().get("burst");
                    turretId = w.core.turrets().service().place(p.player, type, TURRET_AT).id();
                    // a new turret: its starting rounds are not the player's
                    w.core.turrets().ammo().setByCommand(turret(), 0);
                    return "pick up turret, place a new one";
                }
                default -> {
                    w.leave(p);
                    w.tick();
                    w.rejoin(p);
                    return "leave and rejoin";
                }
            }
        }

        /** Items handed over go back into the inventory (as a player would keep them); drops are counted. */
        void sweep() {
            int light = 0;
            for (; receivedSeen < p.received.size(); receivedSeen++) {
                light += lightIn(p.received.get(receivedSeen));
            }
            put(light);
            long d = w.platform.droppedTotals().getOrDefault("ammo:light", 0);
            dropped = Math.max(dropped, d);
        }

        int lightIn(org.bukkit.inventory.ItemStack item) {
            PlayerItems.Stack s = w.platform.madeItems.get(item);
            return s != null && "light".equals(s.ammoId()) ? s.amount() : 0;
        }

        void put(int boxes) {
            int left = boxes;
            for (int slot = 0; slot <= 35 && left > 0; slot++) {
                PlayerItems.Stack s = w.platform.slot(p.player, slot);
                if (s == null) {
                    int n = Math.min(64, left);
                    w.giveLight(p, slot, n);
                    left -= n;
                } else if ("light".equals(s.ammoId()) && s.amount() < 64) {
                    int n = Math.min(64 - s.amount(), left);
                    w.giveLight(p, slot, s.amount() + n);
                    left -= n;
                }
            }
            check(left == 0, "the test inventory is full");
        }

        long boxes() {
            return w.platform.carried(p.player, "IRON_NUGGET", "light");
        }

        Turret turret() {
            return w.core.turrets().turrets().byId(turretId);
        }

        long owned() {
            Turret t = turret();
            long turretRounds = t == null ? 0 : t.ammo();
            PlayerDrones s = w.drones().player(p.id);
            Drone d = s == null || !s.ready() ? null : s.drone("machine_gun");
            long droneRounds = d == null ? 0 : d.ammo().total();
            return (boxes() + droppedBefore + dropped) * ROUNDS_PER_BOX + turretRounds + droneRounds;
        }

        String parts() {
            Turret t = turret();
            PlayerDrones s = w.drones().player(p.id);
            Drone d = s == null || !s.ready() ? null : s.drone("machine_gun");
            return "inv " + boxes() + " dropped " + (droppedBefore + dropped) + " turret " + (t == null ? "-" : t.ammo())
                    + " drone " + (d == null ? "-" : d.ammo().total() + (d.ammo().busy() ? "*" : ""));
        }

        void check(boolean ok, String what) {
            if (!ok) {
                fail("seed " + seed + ": " + what + "\nsteps:\n  " + String.join("\n  ", steps));
            }
        }
    }
}
