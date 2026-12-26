package tw.sunlittown.ironroost;

import tw.sunlittown.ironroost.core.GameClock;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.core.UnitPorts;
import tw.sunlittown.ironroost.drone.DronesCore;
import tw.sunlittown.ironroost.store.PlayerLeases;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.turret.TurretAdapter;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.ironroost.api.event.TurretDamageEvent;
import tw.sunlittown.ironroost.api.event.TurretRemoveEvent;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.platform.Platform;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * The whole plugin without the server, and its one place to start and stop. It owns the shared clock, the turret
 * part ({@link TurretsCore}) and the drone part ({@link DronesCore}), which uses the turret part's shared services.
 * Nothing else schedules repeating work on its own. Shared code reaches units of either kind through {@link #units()}.
 */
public final class IronroostCore {

    /** Plugins Ironroost-Arsenal replaces. Running one of them next to Ironroost-Arsenal would place turrets or drones twice. */
    public static final List<String> REPLACED_PLUGINS = List.of("SunlitTurrets", "BattleDrones");

    private final Platform platform;
    private final GameClock clock = new GameClock();
    private final TurretsCore turrets;
    private final DronesCore drones;
    private final tw.sunlittown.ironroost.gun.GunsCore guns;
    private final tw.sunlittown.ironroost.shop.TurretShop turretShop;
    private final tw.sunlittown.ironroost.shop.ShopMenus shopMenus;
    private final tw.sunlittown.ironroost.menu.MainMenus mainMenus;
    private final tw.sunlittown.ironroost.gun.GunHitFeedback gunHitFeedback;
    private final tw.sunlittown.ironroost.companion.CompanionService companion;
    private final UnitPorts units = new UnitPorts();
    private Runnable clockTask;
    private Runnable feedbackTask;
    private Runnable companionTask;
    private boolean running;
    private long joins;

    public IronroostCore(Platform platform, RandomGenerator random) {
        this.platform = platform;
        this.turrets = new TurretsCore(platform, random, clock, false);
        this.drones = new DronesCore(platform, turrets, clock, random);
        this.guns = new tw.sunlittown.ironroost.gun.GunsCore(platform, turrets, clock, random);
        this.gunHitFeedback = new tw.sunlittown.ironroost.gun.GunHitFeedback(platform, guns.soundRouter(),
                () -> guns.settings().hitSounds());
        this.companion = new tw.sunlittown.ironroost.companion.CompanionService(this);
        guns.scoping().clientZoom(companion::connected);
        guns.locks().firesOnRelease(companion::firesOnRelease);
        guns.firing().companionRecoil(companion::sendRecoil);
        guns.onReload(companion::onReload);
        gunHitFeedback.onConfirmed(companion::sendHitmarker);
        if (platform instanceof tw.sunlittown.turrets.platform.BukkitPlatform bp) {
            bp.unitSounds(guns.soundRouter(), this::catalog);
            bp.inventoryArt(() -> guns.pack().settings().enabled() ? guns.settings().modelMode() : null);
            bp.damageByObserver(gunHitFeedback::onDamageResult);
        }
        guns.pack().choices(new tw.sunlittown.ironroost.gun.pack.PackChoices() {
            public tw.sunlittown.ironroost.store.PackChoice of(java.util.UUID player) {
                return drones.packChoice(player);
            }

            public boolean set(java.util.UUID player, tw.sunlittown.ironroost.store.PackChoice choice) {
                return drones.setPackChoice(player, choice);
            }
        });
        guns.friends(turrets.trust()::trusts);
        turrets.trust().keeper(drones.sessions());
        guns.daze().onDaze(mob -> drones.grudges().forget(mob.getUniqueId()));
        guns.pilots(drones.pilots()::flies);
        drones.pilots().sounds(guns.soundRouter());
        drones.rotors().router(guns.soundRouter());
        turrets.menus().sounds().router(guns.soundRouter());
        guns.droneHits(new tw.sunlittown.ironroost.gun.GunsCore.DroneHits() {
            public boolean hit(tw.sunlittown.ironroost.drone.DroneBodies.Tag body, org.bukkit.entity.Player shooter, double damage, boolean shot) {
                boolean counted = shot ? drones.hits().shot(body, shooter, damage) : drones.hits().bodyHit(body, shooter, damage);
                if (counted) {
                    gunHitFeedback.onDroneHit(shooter.getUniqueId());
                }
                return counted;
            }

            public boolean wouldCount(tw.sunlittown.ironroost.drone.DroneBodies.Tag body, org.bukkit.entity.Player shooter, boolean shot) {
                return shot ? drones.hits().shotWouldCount(body, shooter) : drones.hits().bodyHitWouldCount(body, shooter);
            }

            public double bulletShare() {
                return drones.settings().bulletDamage();
            }

            public void daze(tw.sunlittown.ironroost.drone.DroneBodies.Tag body, int ticks) {
                drones.hits().daze(body, ticks);
            }

            public void shutDown(tw.sunlittown.ironroost.drone.DroneBodies.Tag body, org.bukkit.entity.Player by, int ticks) {
                drones.outages().shutDown(body, by, ticks);
            }
        }); // guns can shoot drones down, counted as the drones count any hit
        turrets.outages().onPower(guns.pulses()::power);
        drones.outages().onPower(guns.pulses()::power);
        this.turretShop = new tw.sunlittown.ironroost.shop.TurretShop(turrets);
        this.shopMenus = new tw.sunlittown.ironroost.shop.ShopMenus(turrets, drones, guns, turretShop);
        this.mainMenus = new tw.sunlittown.ironroost.menu.MainMenus(this);
        turrets.threats().add(drones.projectiles()::each);
        turrets.threats().add(drones.hits()::airThreats);
        turrets.threats().add(guns.explosions()::each);
        units.register(new TurretAdapter(turrets));
        units.register(new tw.sunlittown.ironroost.drone.DroneAdapter(drones));
        apiEvents();
    }

    /** The public API's turret events (the drone part calls its own). */
    private void apiEvents() {
        turrets.service().placeListeners.add(t -> platform.callEvent(new tw.sunlittown.ironroost.api.event.TurretPlaceEvent(
                platform.player(t.owner()), IronroostApiImpl.view(turrets, t))));
        // first of all, while the turret still has the ammo it held
        turrets.service().removalHooks.addFirst((t, how, by) -> platform.callEvent(
                new TurretRemoveEvent(by, IronroostApiImpl.view(turrets, t), switch (how) {
                    case PICKED_UP -> TurretRemoveEvent.Cause.PICKED_UP;
                    case BROKEN -> TurretRemoveEvent.Cause.BROKEN;
                    case DESTROYED -> TurretRemoveEvent.Cause.DESTROYED;
                    case ADMIN -> TurretRemoveEvent.Cause.ADMIN;
                    case API -> TurretRemoveEvent.Cause.API;
                    case BLOCK_GONE -> TurretRemoveEvent.Cause.BLOCK_GONE;
                })));
        turrets.health().beforeDamage = this::askDamage;
        turrets.hooks().afterFire.add(new tw.sunlittown.turrets.combat.CombatHooks.AfterFire() {
            public String id() { return "api-events"; }
            public void afterFire(tw.sunlittown.turrets.combat.FireContext ctx, int shots, int hits) {
                if (shots > 0) {
                    platform.callEvent(new tw.sunlittown.ironroost.api.event.UnitFireEvent(IronroostApiImpl.view(turrets, ctx.turret()),
                            List.copyOf(ctx.targets().subList(0, Math.min(shots, ctx.targets().size())))));
                }
            }
        });
        turrets.upgrades().beforeUpgrade = (p, t) -> !platform.callEvent(new tw.sunlittown.ironroost.api.event.UnitUpgradeEvent(
                p, IronroostApiImpl.view(turrets, t), t.level() + 1)).isCancelled();
        turrets.hooks().strikeListeners.add((ctx, target, result) -> {
            var view = IronroostApiImpl.view(turrets, ctx.turret());
            platform.callEvent(new tw.sunlittown.ironroost.api.event.UnitHitEvent(view, target, result.finalDamage()));
            if (result.outcome() == tw.sunlittown.ironroost.combat.DamageOutcome.KILLED) {
                platform.callEvent(new tw.sunlittown.ironroost.api.event.UnitKillEvent(view, target));
            }
        });
    }

    /** Another plugin's say on a hit on a turret ({@link TurretDamageEvent}): the damage to deal, or NaN if refused. */
    private double askDamage(tw.sunlittown.turrets.model.Turret t, double amount, TurretHealth.Cause cause, org.bukkit.entity.Player by) {
        if (!platform.listening(TurretDamageEvent.getHandlerList())) {
            return amount;
        }
        TurretDamageEvent e = platform.callEvent(new TurretDamageEvent(IronroostApiImpl.view(turrets, t), by, switch (cause) {
            case PLAYER -> TurretDamageEvent.Cause.MELEE;
            case PROJECTILE -> TurretDamageEvent.Cause.PROJECTILE;
            case EXPLOSION -> TurretDamageEvent.Cause.EXPLOSION;
            case OTHER -> TurretDamageEvent.Cause.OTHER;
        }, amount));
        return e.isCancelled() ? Double.NaN : e.damage();
    }

    /**
     * Starts everything. Calling it while already running does nothing. Throws {@link IllegalStateException} with a
     * message for the server owner when the storage can't be used (nothing is left running then).
     */
    public void start() {
        if (running) {
            return;
        }
        clockTask = platform.repeat(clock::advance, 1);
        try {
            turrets.start();
            startRest();
        } catch (RuntimeException | Error e) {
            running = false;
            if (companionTask != null) {
                cleanUp(companionTask);
                companionTask = null;
            }
            companion.clear();
            if (feedbackTask != null) {
                cleanUp(feedbackTask);
                feedbackTask = null;
            }
            gunHitFeedback.clear();
            cleanUp(guns::abortStart);
            cleanUp(drones::stop);
            cleanUp(turrets::abortStart);
            clockTask.run();
            clockTask = null;
            throw e;
        }
    }

    /** One step of undoing a failed start: the next ones still run, and the first error stays the one reported. */
    private void cleanUp(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException | Error e) {
            platform.logger().log(java.util.logging.Level.WARNING, "Cleaning up after the failed start failed", e);
        }
    }

    private void startRest() {
        drones.start();
        guns.start();
        shopMenus.register();
        mainMenus.register();
        feedbackTask = platform.repeat(gunHitFeedback::flush, 1);
        companionTask = platform.repeat(companion::tick, 1);
        running = true;
        StorageService storage = turrets.storage();
        storage.leases().addListener(new PlayerLeases.Listener() {
            @Override
            public void ready(UUID player) {
                drones.sessions().leaseReady(player);
            }

            @Override
            public void stillWaiting(UUID player) {
                Player p = platform.player(player);
                if (p != null) {
                    turrets.lang().send(p, "storage.syncing");
                }
            }

            @Override
            public void lost(UUID player) {
                drones.sessions().leaseLost(player);
                Player p = platform.player(player);
                if (p != null) {
                    turrets.lang().send(p, "storage.lease-lost");
                }
            }
        });
        for (Player p : platform.onlinePlayers()) {
            drones.sessions().playerJoined(p);
            storage.leases().joined(p.getUniqueId());
        }
    }

    /** How many times a player has joined since the start (main thread). */
    public long joins() {
        return joins;
    }

    /**
     * A player joined: their drone data waits (LOADING) while, in a shared database, this server asks for their data
     * lease; with SQLite it is read at once.
     */
    public void playerJoined(UUID player) {
        joins++;
        StorageService storage = turrets.storage();
        if (running && storage != null) {
            Player p = platform.player(player);
            if (p != null) {
                drones.sessions().playerJoined(p);
            }
            storage.leases().joined(player);
        }
    }

    /**
     * A player left (or moved to another server): their drone is put away and their changes queued, the waiting writes
     * are saved, then their lease is given up. If their own writes could not all reach the database, the lease is kept
     * until it runs out, so the next server waits for them as long as it can.
     */
    public void playerLeft(UUID player) {
        companion.playerLeft(player);
        gunHitFeedback.playerLeft(player);
        StorageService storage = turrets.storage();
        if (running && storage != null) {
            var s = drones.player(player);
            List<UUID> ids = s == null ? List.of() : s.drones().stream().map(tw.sunlittown.ironroost.drone.Drone::id).toList();
            List<String> keys = drones.sessions().writeKeys(player, ids);
            drones.sessions().playerLeft(player);
            storage.leases().left(player, () -> {
                storage.queue().drain(true);
                for (String k : keys) {
                    if (storage.queue().unsaved(k)) {
                        return false;
                    }
                }
                return true;
            });
        }
    }

    /** The storage (null while stopped). */
    public StorageService storage() {
        return turrets.storage();
    }

    /** Stops everything and saves. Calling it while stopped does nothing. */
    public void stop() {
        if (!running) {
            return;
        }
        running = false;
        if (companionTask != null) {
            companionTask.run();
            companionTask = null;
        }
        companion.clear();
        if (feedbackTask != null) {
            feedbackTask.run();
            feedbackTask = null;
        }
        gunHitFeedback.clear();
        guns.stop(); // magazines onto the items while the players are still here
        drones.stop();
        turrets.stop();
        drones.finishHandOvers(); // after the drones' last writes reached the database or data/pending-writes.dat
        if (clockTask != null) {
            clockTask.run();
            clockTask = null;
        }
    }

    public boolean running() {
        return running;
    }

    public GameClock clock() {
        return clock;
    }

    public TurretsCore turrets() {
        return turrets;
    }

    /** The drone part. */
    public DronesCore drones() {
        return drones;
    }

    /** The hand-held guns (Ironroost-Arsenal 1.1). */
    public tw.sunlittown.ironroost.gun.GunsCore guns() {
        return guns;
    }

    /** The turret tab's prices and purchases. */
    public tw.sunlittown.ironroost.shop.TurretShop turretShop() {
        return turretShop;
    }

    /** The shop with its tabs. */
    public tw.sunlittown.ironroost.shop.ShopMenus shopMenus() {
        return shopMenus;
    }

    /** The first page's lists, settings and admin pages. */
    public tw.sunlittown.ironroost.menu.MainMenus mainMenus() {
        return mainMenus;
    }

    /** Private attacker hit, headshot, and kill feedback for hand-held guns. */
    public tw.sunlittown.ironroost.gun.GunHitFeedback gunHitFeedback() {
        return gunHitFeedback;
    }

    /** Optional Fabric companion mod integration (pack handshake, smooth recoil, native zoom, HUD). */
    public tw.sunlittown.ironroost.companion.CompanionService companion() {
        return companion;
    }

    /** Every kind of unit through one contract (turrets; drones reach the shared services directly). */
    public UnitPorts units() {
        return units;
    }

    /** The weapons and unit types in use, with every level's numbers worked out (replaced whole on each reload). */
    public UnitCatalog catalog() {
        return turrets.catalog();
    }

    public Platform platform() {
        return platform;
    }

    /** The names from {@code enabledPlugins} that Ironroost-Arsenal replaces (compared without case). */
    public static List<String> replacedPluginsAmong(Collection<String> enabledPlugins) {
        return enabledPlugins.stream()
                .filter(name -> REPLACED_PLUGINS.stream().anyMatch(r -> r.toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))))
                .sorted()
                .toList();
    }
}
