package tw.sunlittown.turrets.testkit;

import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.listener.TurretListener;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.TurretType;

import java.nio.file.Path;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;

/** A started plugin core on a fake server, plus shortcuts tests use a lot. */
public final class TestCore {

    public final FakePlatform platform;
    public final TurretsCore core;
    public final TurretListener listener;
    private final tw.sunlittown.turrets.combat.CombatHooks.Pointing turning;

    public TestCore(Path dir) {
        this(dir, new SplittableRandom(1));
    }

    public TestCore(Path dir, RandomGenerator random) {
        platform = new FakePlatform(dir);
        core = new TurretsCore(platform, random);
        core.start();
        turning = core.hooks().pointed;
        core.hooks().pointed = (turret, type, muzzle, target) -> true;
        listener = new TurretListener(core);
    }

    /** From now on turrets turn to their target before they fire, as on a server. Most tests don't wait for that. */
    public void gunsTurnFirst() {
        core.hooks().pointed = turning;
    }

    public TurretType burst() {
        return core.types().get("burst");
    }

    /** Places a burst turret for the player at the position, block included, filled up with ammo. */
    public Turret place(Mocks.TestPlayer owner, BlockPos pos) {
        Turret t = placeNew(owner, pos);
        core.ammo().setByCommand(t, core.ammo().capacity(t, burst()));
        return t;
    }

    /** Places a burst turret as a player would get it (only the starting ammo). */
    public Turret placeNew(Mocks.TestPlayer owner, BlockPos pos) {
        platform.putBlock(pos, burst().block());
        return core.service().place(owner.player, burst(), pos);
    }

    /** Places a turret of any type for the player, block included, filled up with ammo if it uses any. */
    public Turret placeType(Mocks.TestPlayer owner, String typeId, BlockPos pos) {
        TurretType type = core.types().get(typeId);
        platform.putBlock(pos, type.block());
        Turret t = core.service().place(owner.player, type, pos);
        if (core.ammo().needsAmmo(type)) {
            core.ammo().setByCommand(t, core.ammo().capacity(t, type));
        }
        return t;
    }

    /** Lets every turret fire again at once and runs the turret loop one time. */
    public void fire() {
        core.ticker().readyAll();
        core.ticker().run();
    }

    /** Changes text in a file of the plugin's folder (it must be there) and reloads. */
    public void edit(String file, String from, String to) {
        try {
            java.nio.file.Path f = platform.dataFolder.resolve(file);
            String text = java.nio.file.Files.readString(f);
            if (!text.contains(from)) {
                throw new AssertionError(file + " has no '" + from + "'");
            }
            java.nio.file.Files.writeString(f, text.replace(from, to));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        core.reload();
    }

    public static BlockPos pos(int x, int y, int z) {
        return new BlockPos("world", x, y, z);
    }

    /** The text a player sees for a message key (prefix included), to compare with what they got. */
    public String msg(String key, Object... placeholders) {
        tw.sunlittown.turrets.config.Lang l = core.lang();
        return tw.sunlittown.turrets.config.Lang.plain(
                tw.sunlittown.turrets.config.Lang.parse(l.raw("prefix"), placeholders)
                        .append(tw.sunlittown.turrets.config.Lang.parse(l.raw(key), placeholders)));
    }

    /** Runs a block place through the listener the way the server does (HIGH, then MONITOR if not cancelled). */
    public org.bukkit.event.block.BlockPlaceEvent placeBlock(org.bukkit.event.block.BlockPlaceEvent e) {
        listener.onPlace(e);
        if (!e.isCancelled()) {
            listener.onPlaced(e);
        }
        return e;
    }

    /** Runs a block break through the listener the way the server does (HIGH, then MONITOR if not cancelled). */
    /** An explosion as the server sends it: HIGH, then MONITOR unless it was cancelled. */
    public void explode(org.bukkit.event.entity.EntityExplodeEvent e) {
        listener.onEntityExplode(e);
        if (!e.isCancelled()) {
            listener.onEntityExploded(e);
        }
    }

    public org.bukkit.event.block.BlockBreakEvent breakBlock(org.bukkit.event.block.BlockBreakEvent e) {
        listener.onBreak(e);
        if (!e.isCancelled()) {
            listener.onBroken(e);
        }
        return e;
    }
}
