package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.SplittableRandom;

import static org.mockito.Mockito.when;

/** A whole plugin (turrets and drones) on a fake server, with shortcuts for the drone tests. */
final class DroneWorld {

    final FakePlatform platform;
    final IronroostCore core;
    /** Mobs a test made dead. */
    final Set<LivingEntity> dead = new HashSet<>();

    DroneWorld(Path dir) {
        this(new FakePlatform(dir));
    }

    DroneWorld(FakePlatform platform) {
        this.platform = platform;
        this.core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
    }

    DronesCore drones() {
        return core.drones();
    }

    /** A player who joined (with SQLite their data is read at once). */
    Mocks.TestPlayer join(String name) {
        Mocks.TestPlayer p = Mocks.player(platform, name);
        core.playerJoined(p.id);
        return p;
    }

    void rejoin(Mocks.TestPlayer p) {
        platform.players.put(p.id, p.player);
        core.playerJoined(p.id);
    }

    void leave(Mocks.TestPlayer p) {
        core.playerLeft(p.id);
        platform.players.remove(p.id);
    }

    /** One server tick: every repeating task once (the clock, both loops, autosave, storage). */
    void tick() {
        platform.runRepeating();
    }

    void ticks(int n) {
        for (int i = 0; i < n; i++) {
            tick();
        }
    }

    Zombie zombie(double x, double y, double z) {
        Zombie e = Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, y, z, 20);
        when(e.isDead()).thenAnswer(i -> dead.contains(e));
        when(e.isValid()).thenAnswer(i -> !dead.contains(e));
        when(e.getName()).thenReturn("Zombie");
        platform.entities.add(e);
        return e;
    }

    AmmoItem light() {
        return core.turrets().ammo().catalog().get("light");
    }

    void giveLight(Mocks.TestPlayer p, int slot, int amount) {
        platform.putItem(p.player, slot, "IRON_NUGGET", "light", amount);
    }

    Turret burst(Mocks.TestPlayer owner, BlockPos pos) {
        var type = core.turrets().types().get("burst");
        platform.putBlock(pos, type.block());
        Turret t = core.turrets().service().place(owner.player, type, pos);
        core.turrets().ammo().setByCommand(t, 0);
        return t;
    }

    /** The player's machine-gun drone (unlocked for them by an admin first). */
    Drone unlock(Mocks.TestPlayer p) {
        DronesCore.Answer a = drones().unlock(p.player, "machine_gun");
        if (!a.ok()) {
            throw new AssertionError("unlock refused: " + a.key());
        }
        return drones().player(p.id).drone("machine_gun");
    }

    ActiveDrone summon(Mocks.TestPlayer p) {
        DronesCore.Answer a = drones().summon(p.player, "machine_gun");
        if (!a.ok()) {
            throw new AssertionError("summon refused: " + a.key());
        }
        return drones().activeOf(p.player);
    }

    long droneShotsAt(LivingEntity target) {
        return platform.droneHits.stream().filter(h -> h.target() == target).count();
    }

    long turretShotsAt(LivingEntity target) {
        return platform.hits.stream().filter(h -> h.target() == target).count();
    }

    static Location at(double x, double y, double z) {
        return new Location(Mocks.WORLD, x, y, z);
    }
}
