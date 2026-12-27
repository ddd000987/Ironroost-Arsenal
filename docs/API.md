# Ironroost-Arsenal API

This is the reference for plugins that use Ironroost-Arsenal: reading turrets, drones and guns, listening to what they do,
changing them, adding protection rules and target rules, and adding drone weapons of their own. Server owners don't need it; see the [guide](GUIDE.md).

- API version: **1.0** (`IronroostApi.VERSION`). Until Ironroost-Arsenal 1.0.0 is released it can still change.
- Everything an addon needs is in the packages `tw.sunlittown.ironroost.api`, `tw.sunlittown.ironroost.api.event`
  and `tw.sunlittown.ironroost.api.weapon`. Every other package is Ironroost-Arsenal's own and can change in any version.
- A new minor version (1.1, 1.2...) only adds things, so code written for 1.0 keeps working with every 1.x. Check
  `api.version().startsWith("1.")` if you want to be sure.
- Every method and every event is for the server's main thread.

## Setting up your plugin

Ironroost-Arsenal isn't published to a Maven repository. Install the jar into your local repository once and depend on it as
`provided` (it must never be shaded into your plugin):

```
mvn install:install-file -Dfile=Ironroost-Arsenal-0.11.0.jar -DgroupId=tw.sunlittown -DartifactId=Ironroost-Arsenal \
    -Dversion=0.11.0 -Dpackaging=jar
```

```xml
<dependency>
    <groupId>tw.sunlittown</groupId>
    <artifactId>Ironroost-Arsenal</artifactId>
    <version>0.11.0</version>
    <scope>provided</scope>
</dependency>
```

In your `plugin.yml`, add Ironroost-Arsenal to `depend` (your plugin needs it) or `softdepend` (your plugin works without it):

```yaml
softdepend: [ Ironroost-Arsenal ]
```

Ironroost-Arsenal is licensed under GPL-3.0-or-later, but a plugin that uses it only through the three API packages above
may have any license you choose (see the additional terms in [NOTICE](../NOTICE)).

## Getting the API

```java
import tw.sunlittown.ironroost.api.IronroostApi;

IronroostApi.get().ifPresent(api -> getLogger().info("Ironroost-Arsenal API " + api.version()));
```

`IronroostApi.get()` is empty when Ironroost-Arsenal isn't enabled. The API is a Bukkit service, so
`Bukkit.getServicesManager().load(IronroostApi.class)` works too.

## Reading turrets and drones

| Method | Returns |
| --- | --- |
| `String version()` | The API version of the running Ironroost-Arsenal |
| `String serverId()` | This server's `storage.server-id` (`standalone` with SQLite) |
| `List<UnitView> turrets(UUID owner)` | The turrets this player owns **on this server** |
| `List<UnitView> drones(UUID owner)` | The drones of a player who is online here and whose data is loaded (empty while it is being read, or when they are on another server) |
| `Optional<UnitView> activeDrone(UUID owner)` | The drone the player has out now |
| `Optional<UnitView> unit(UUID unitId)` | One turret or drone by id, if this server holds it |
| `List<String> droneTypes()` / `turretTypes()` | The type ids in use (file names in `drones/` and `turrets/`) |
| `boolean ready(Player player)` | True when the player's drone data is loaded here (they can summon, buy and upgrade) |

Queries read what the server holds in memory and never wait for the database.

`UnitView` is a read-only record taken at the moment you asked; it doesn't change when the unit changes later:

| Field | Meaning |
| --- | --- |
| `unitId` | The unit's permanent id |
| `owner` | The owning player |
| `kind` | `UnitView.Kind.TURRET` or `DRONE` |
| `type` | Its type id, for example `rapid` or `machine_gun` |
| `level` | Its level (1 or more); for a drone, the level all its upgrades have reached |
| `health`, `maxHealth` | Its health now and its highest health at this level |
| `ammo`, `capacity` | The rounds it holds and the most it can hold |
| `active` | A turret: placed on this server. A drone: out in the world now |
| `server` | The server it belongs to; for a drone, the server its owner is on |

## Events

All events are in `tw.sunlittown.ironroost.api.event`, extend `IronroostEvent` (a Bukkit `Event`) and are called on
the main thread. Listen to them as to any Bukkit event. A cancelled event has no other effect: nothing is paid, given
or changed (a refused `UnitDamageEvent` is the exception: the shot was fired, so its ammo stays paid).

| Event | When | Cancellable | Values |
| --- | --- | --- | --- |
| `TurretPlaceEvent` | A turret was placed (registered and saved) | no (protection plugins cancel the block placing) | `player()`, `turret()` |
| `TurretRemoveEvent` | A turret was removed (see below) | no | `player()` (null when nobody did it, and for an admin's command), `turret()` (as it was, with the ammo it held), `cause()` |
| `TurretDamageEvent` | A turret is about to lose health to a hit (see below) | **yes**; `setDamage(double)` changes the damage | `turret()`, `damager()` (null when no player is known), `cause()` (`MELEE`, `PROJECTILE`, `EXPLOSION` or `OTHER`), `damage()` |
| `UnitFireEvent` | A turret or drone fired; its rounds are paid for | no | `unit()`, `targets()` (empty when somebody who flies a drone by hand fires at nobody in particular, or when an anti-air turret fires at a missile, a shell or a drone) |
| `UnitHitEvent` | Damage from a turret or drone really reached a target, after every plugin had its say | no | `unit()`, `target()`, `damage()` |
| `UnitKillEvent` | A turret or drone killed something, decided once at the hit that killed it | no | `unit()`, `victim()` |
| `DroneBuyEvent` | A player is about to buy (unlock) a drone type | **yes** | `player()`, `type()` |
| `ShopPurchaseEvent` | A player is about to buy something in the shop; a drone purchase calls `DroneBuyEvent` first | **yes** | `player()`, `kind()` (`GUN`, `TURRET`, `DRONE`, `CONTROLLER` or `AMMO`), `item()` (the type id; `controller` for a drone controller), `amount()` (items given), `price()` (the money part after the player's discount, `0` if none), `store()` (the store id, `null` outside a store) |
| `RepairEvent` | A player is about to repair a turret, a drone (hurt or broken) or a gun | **yes** | `player()`, `kind()` (`TURRET`, `DRONE` or `GUN`), `type()` (the type id), `price()` (the money it costs them, `0` if free) |
| `UnitUpgradeEvent` | A player is about to upgrade a turret or a drone | **yes** | `player()`, `unit()`, `upgrade()` (`level` for a turret; `power`, `fire-rate`, `range`, `speed`, `durability` or `ammo` for a drone), `toLevel()` |
| `TurretPrePlaceEvent` | A player is about to place a turret, after every Ironroost-Arsenal rule allowed it | **yes**: the block isn't placed, the item is kept, the player is told | `player()`, `type()`, `level()`, `location()` |
| `DroneSummonEvent` | A drone is about to come out | **yes**: a drone already out stays out and no cooldown starts; the player is told only when they asked | `player()`, `drone()`, `reason()` (`ASKED`: menu, command or hotkey; `RETURNED`: it comes back by itself to a player who arrives) |
| `UnitDamageEvent` | A turret or drone is about to hurt a target (see below) | **yes**; `setDamage(double)` changes the damage | `unit()`, `target()`, `damage()` |
| `DroneDataLoadedEvent` | A player's drone data is loaded on this server (after joining, or after moving from another server) | no | `player()`, `drones()` |

When `DroneBuyEvent`, `ShopPurchaseEvent`, `RepairEvent` or `UnitUpgradeEvent` is cancelled the player is told the
purchase, repair or upgrade was stopped, and nothing is paid, given or written to the trade log.

`TurretPrePlaceEvent` comes while the server's block placing is still open, so another plugin can still cancel that;
`TurretPlaceEvent` says the turret is really there. A drone that is already out and only gets a new body (its owner
teleports or changes world) isn't coming out, and calls no `DroneSummonEvent`. A drone stopped from returning stays put
away until it is asked for.

`UnitDamageEvent` is called once for every hit that would do damage, of every weapon of turrets and drones (bullets,
blasts, missiles, lasers, mortars, drones flown by hand and addon weapons), after `damage-scale` (and a turret's critical
hit) and before armour and the server's own damage event. Cancelled, or with the damage set to 0, the hit does nothing:
no damage, no effects, no kill; its ammo stays paid. Negative numbers and NaN are ignored. It also comes for hits on
somebody's drone (`target()` is its armour stand). It isn't called for healing, or for hits on turrets (a turret is a
block; those call `TurretDamageEvent`). `UnitHitEvent` still tells what really reached its target.

`TurretDamageEvent` is called for every hit that would take health off a turret: blows, arrows, gun bullets (`PROJECTILE`),
the shots of drones flown by hand, rockets and explosions, after the `health` settings said whose hits count and
multiplied them. Cancelled, or with the damage set to 0, the turret loses nothing, there is no hit sound and its owner
isn't told. Negative numbers and NaN are ignored. It isn't called for turrets
without health, or for `/ars turret sethealth`.

`TurretRemoveEvent.cause()` is one of these; a later version may add more, so give a `switch` a `default`:

| Cause | How the turret was removed |
| --- | --- |
| `PICKED_UP` | Taken down with its menu |
| `BROKEN` | A player broke its block |
| `DESTROYED` | Its health ran out, or an explosion took it |
| `ADMIN` | `/ars turret remove` |
| `API` | A plugin called [`removeTurret`](#actions) |
| `BLOCK_GONE` | Its block was gone (WorldEdit, for example), so Ironroost-Arsenal removed it too. |

```java
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import tw.sunlittown.ironroost.api.UnitView;
import tw.sunlittown.ironroost.api.event.UnitKillEvent;
import tw.sunlittown.ironroost.api.event.UnitUpgradeEvent;

public final class IronroostListener implements Listener {

    @EventHandler
    public void onKill(UnitKillEvent e) {
        UnitView unit = e.unit();
        // for example: reward the owner for kills by their drones
    }

    @EventHandler
    public void onUpgrade(UnitUpgradeEvent e) {
        if (e.toLevel() > 3 && !e.player().hasPermission("myplugin.vip")) {
            e.setCancelled(true); // nothing is paid, the level stays
        }
    }
}
```

## Guns

Guns are items in a player's hand, not units: they have no owner record, no level and nothing in the database. Their
state (type, magazine, ammo kind, fire mode, wear) is stored on the item.

| Method | Returns |
| --- | --- |
| `Optional<GunView> gun(ItemStack item)` | The gun an item is, as the item says; empty for anything that isn't a gun of a type this server knows |
| `Optional<GunView> heldGun(Player player)` | The gun in an online player's main hand as Ironroost-Arsenal has it now (rounds fired since the item was last written count), with whether it is being reloaded |
| `List<String> gunTypes()` | The gun type ids in use (file names in `guns/`) |

A gun that is being fired keeps its magazine in memory and writes it onto the item a moment after the player stops
firing, so `gun(item)` can show a few rounds more than `heldGun(player)` for the gun in hand.

`GunView` is a read-only record taken at the moment you asked:

| Field | Meaning |
| --- | --- |
| `type` | Its gun type id, for example `rifle` |
| `gunId` | The gun's own id (a stack of grenades shares one id per type) |
| `magazine`, `magazineSize` | The rounds in its magazine and the most it holds |
| `ammo` | The ammo kind loaded (a code from `ammo.yml`), `""` for a gun that needs none |
| `mode` | `semi`, `burst` or `auto` |
| `durability`, `maxDurability` | The wear left and its wear when new; `maxDurability` 0 = it never wears out |
| `reloading` | True while its holder is reloading it (always false for `gun(item)`) |
| `wears()`, `broken()` | It wears out with use / it is worn out and can't fire until repaired |

### Gun events

| Event | When | Cancellable | Values |
| --- | --- | --- | --- |
| `GunShootEvent` | A player is about to use a weapon: fire a gun (it has a round), throw a grenade, stab with a knife or use an injection | **yes**: nothing is fired or used up (no round, no wear, no grenade or injection) | `shooter()`, `gun()` |
| `GunHitEvent` | A bullet, stab or explosion is about to hurt a creature or player, after Ironroost-Arsenal's protection rules let it (no-PvP areas, friendly fire and claims never get this far); or a bullet or explosion reached someone's drone and is about to count as a hit on it | **yes**: no damage (or no hit on the drone); `setDamage(double)` changes the damage (not a drone's hit, which is always the drone type's `hit-damage`) | `shooter()`, `gunType()`, `target()` (the drone's armour stand for a drone), `damage()`, `zone()` (`head`, `body`, `arms`, `legs`, `feet`, `explosion` or `drone`), `explosion()` |
| `GunKillEvent` | A bullet or explosion killed something, decided once at the hit that killed it | no | `shooter()`, `gunType()`, `victim()`, `explosion()` |
| `GunReloadEvent` | A player is about to start reloading: the magazine has room and they have ammo (or money) for it | **yes**: the reload doesn't start, nothing is taken | `player()`, `gun()`, `ammo()` (the kind it loads, `""` for money or none) |

A flashbang's blast deals no damage, so it calls no `GunHitEvent` and counts as no hit on a drone; its effects are given
only where the protection rules let the thrower hurt that target. The same goes for mobs it dazes. A shooter's bullets fly through their own drone. An automatic gun calls `GunShootEvent` for every shot and stops firing at the first cancelled one, until the key is
pressed again. `GunHitEvent` comes before the server's own damage event, where armour and other plugins still have
their say; `gunType()` is the gun that fired, which may no longer be the one in hand when a slow bullet or a grenade
lands.

A gun in the off hand does nothing; `heldGun(Player)` and the gun events are about the main hand's gun.

An injection that heals (`injection.heal`) also calls the server's own `EntityRegainHealthEvent` (reason `CUSTOM`),
after `GunShootEvent` and before the injection is used up. A plugin that blocks healing (in combat, for example) can
cancel it: the player keeps the injection and gets none of its effects. `setAmount(double)` changes how much it heals.

```java
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import tw.sunlittown.ironroost.api.event.GunHitEvent;
import tw.sunlittown.ironroost.api.event.GunShootEvent;

public final class ArenaGuns implements Listener {

    @EventHandler(ignoreCancelled = true)
    public void onShoot(GunShootEvent e) {
        if (!inArena(e.shooter())) {
            e.setCancelled(true); // no round is used, nothing is fired
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHit(GunHitEvent e) {
        if (e.zone().equals("head")) {
            e.setDamage(e.damage() * 1.2); // headshots hurt a little more in the arena
        }
    }
}
```

The gun shop, prices, repairs and placeholders are set up in Ironroost-Arsenal's files (see the [guide](GUIDE.md)); the API doesn't
change them.

## Actions

These check no permission, take no payment and send no message to anybody: your plugin decides who may do what. Each
throws `IllegalStateException` off the main thread.

| Method | What it does |
| --- | --- |
| `Optional<ItemStack> createGun(String type)` | A new gun as `/ars gun give` makes it (its own id, a full magazine). Empty for an unknown type or with guns switched off |
| `Optional<ItemStack> createTurret(String type, int level)` | A new turret item as `/ars turret give` makes it (it gets its starting ammo when placed). Empty for an unknown type or a level the type doesn't have |
| `Optional<ItemStack> createAmmo(String kind, int amount)` | A stack of an ammo kind, or an ammo bag or the infinite ammo box, as `/ars turret giveammo` makes it, in the default language. Empty for an unknown code or an amount that isn't 1 up to what one stack holds |
| `boolean setTurretLevel(UUID unitId, int level)` | As `/ars turret setlevel`. False for a turret this server doesn't hold or a level its type doesn't have |
| `boolean addAmmo(UUID unitId, String kind, long rounds)` | Adds rounds to a turret or drone this server holds, up to its capacity; `kind` is an ammo code from `ammo.yml` that it takes. They are free rounds, as set by command: they are fired but never come out as items. True if any were added (false while it is firing) |
| `boolean removeTurret(UUID unitId)` | Removes a turret this server holds and its block, loading its chunk if needed. Nothing is given back, neither its item nor its ammo; make a new one with `createTurret` if you want to. False for an unknown turret |
| `boolean putAwayDrone(UUID owner)` | Puts away the drone a player has out here; it stays away until they ask for it. To take it from them, use `lockDrone`. False if none is out, or it is breaking down |
| `boolean repair(UUID unitId)` | Gives a turret or drone this server holds all its health back, without a `RepairEvent`. False if nothing changed: it isn't hurt, it is breaking down, or the turret has no health or its block is gone. Drones that broke down (on the ground, or as items) can't be repaired this way |
| `CompletableFuture<Boolean> unlockDrone(UUID player, String type)` | As `/ars drone unlock` |
| `CompletableFuture<Boolean> lockDrone(UUID player, String type)` | As `/ars drone lock` (a drone that is out is put away) |
| `CompletableFuture<Boolean> setDroneLevel(UUID player, String type, int level)` | As `/ars drone setlevel`: every upgrade at that level. A level above the highest sets the highest; below 1 is refused |

`unlockDrone`, `lockDrone` and `setDroneLevel` work like the admin commands, for players online or offline. The future completes on the main
thread (at once for a player online here, after the database work otherwise), so never wait for it there with `join()`.
It is false when nothing changed: an unknown type, a player this server has never seen, nothing to do (already unlocked,
not unlocked), a player who is online on another server of a shared database or whose data is still loading, or a
database that failed.

```java
api.createTurret("rapid", 2).ifPresent(item -> player.getInventory().addItem(item));

api.unlockDrone(player.getUniqueId(), "laser").thenAccept(done -> {
    if (done) {
        player.sendMessage("You unlocked the laser drone!");
    }
});
```

## Protection providers

A claim, town or arena plugin can have turrets, drones and guns follow its rules, as they follow WorldGuard's and
Towny's: they don't aim where it says no, so no ammo is spent on a shot it would stop.

```java
import java.util.UUID;
import org.bukkit.Location;
import tw.sunlittown.ironroost.api.ProtectionProvider;

public final class ArenaProtection implements ProtectionProvider {

    @Override
    public String name() {
        return "MyArena";
    }

    @Override
    public Answer pvp(UUID owner, Location at) {
        return inArena(at) ? Answer.DENY : Answer.ALLOW;
    }

    @Override
    public Answer build(UUID player, Location at) {
        return inArena(at) ? Answer.DENY : Answer.ALLOW;
    }
}
```

Add it in your `onEnable`:

```java
IronroostApi.get().ifPresent(api -> {
    if (!api.registerProtection(this, new ArenaProtection())) {
        getLogger().warning("The protection name MyArena is already in use");
    }
});
```

| Method | Asked for | Default |
| --- | --- | --- |
| `String name()` | Its name in `required-plugins` and `/ars status` | |
| `Answer pvp(UUID owner, Location at)` | Whether players may be hurt at a spot: where the shot comes from, where it lands, where the player stands | |
| `Answer harmAnimal(UUID owner, LivingEntity animal)` | Claimed animals | `ALLOW` |
| `Answer build(UUID player, Location at)` | Whether this player's gun explosions may break a block there, and their drone item may be set down there | `ALLOW` |
| `Set<String> regionIds(Location at)` | The regions at a spot, for `no-use-regions` and `excluded-regions` (case ignored); they work without WorldGuard | none |
| `Relation relation(UUID a, UUID b)` | `SAME_TOWN`, `SAME_NATION` and `ALLY` are friends: not shot, and not hurting each other's turrets unless `health.who-can-damage.town-friends` allows it. Overriding it also shows the town switches of healing and shield menus | `NONE` |

- `Answer` is `ALLOW`, `DENY` or `UNKNOWN` (you can't tell now: players aren't hurt and nothing is broken). An exception
  thrown by a provider counts as `UNKNOWN`, is logged now and then and never breaks a shot.
- With several protection plugins, any one that refuses refuses.
- The names of WorldGuard, Towny, Lands and GriefPrevention are taken, and so are other providers' names (case ignored):
  `registerProtection` returns false then.
- A provider stays over `/ars reload` and is gone when its plugin is disabled. It has no switches of its own in
  `config.yml`: all its relations protect, and `no-pvp-areas.enabled: false` switches its no-PvP areas off with the
  others'.
- To make players unhurtable until your plugin works, the owner lists its name in `no-pvp-areas.required-plugins`.

## Target rules

A target rule decides whom turrets and drones may attack, beyond the switches in their menus. A peacekeeping mode is the
usual example: only players who struck first are attacked. This one keeps who attacked another player or a turret in the last 30 seconds:

```java
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import tw.sunlittown.ironroost.api.TargetRule;
import tw.sunlittown.ironroost.api.event.TurretDamageEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class Peacekeeping implements TargetRule, Listener {

    private final Map<UUID, Long> until = new HashMap<>();

    @Override
    public boolean mayAttack(Attempt attempt) {
        return !(attempt.target() instanceof Player player)
                || until.getOrDefault(player.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player && event.getDamageSource().getCausingEntity() instanceof Player attacker) {
            remember(attacker);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTurretHit(TurretDamageEvent event) {
        if (event.damager() != null) {
            remember(event.damager());
        }
    }

    private void remember(Player attacker) {
        until.put(attacker.getUniqueId(), System.currentTimeMillis() + 30_000);
    }
}
```

Add it in your `onEnable`:

```java
Peacekeeping peace = new Peacekeeping();
getServer().getPluginManager().registerEvents(peace, this);
IronroostApi.get().ifPresent(api -> api.registerTargetRule(this, peace));
```

`Attempt` tells about one unit and one target:

| Value | What it is |
| --- | --- |
| `unitId()`, `owner()`, `kind()`, `type()` | The turret or drone, as in `UnitView` |
| `target()` | Who would be attacked: a player or any other living entity |
| `from()`, `range()` | Where the unit shoots from (a copy) and how far its weapon reaches, in blocks |
| `ordered()` | `true` if the owner pointed the drone at this very target |

- It is asked before a unit picks a target, again before each shot, and for everyone a blast would reach. A unit doesn't
  aim at somebody who is spared and spends no ammo on them.
- It is asked often: answer from memory, without files or databases.
- A rule can only spare. The menu's switches, the trusted list and protection plugins still apply.
- With several rules, any one that says no spares the target. An exception counts as no and is logged now and then.
- Healing and shielding aren't asked about, nor are hand-held guns.
- A rule stays over `/ars reload` and is gone when its plugin is disabled. `registerTargetRule` returns false when your
  plugin isn't enabled.

## Adding a drone weapon

An addon can add a drone weapon **behavior**. A weapon file in `weapons/` that says `behavior: <your id>` then uses it,
and any drone type that names that weapon fires with it. Ironroost-Arsenal keeps everything around the weapon: it picks the
targets (enemies, by the same rules as its own weapons, including protection plugins and the trusted list), checks
range, cooldown and line of sight, pays for every action the weapon reports and handles its
death. The weapon only acts.

```java
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.api.weapon.CustomDroneWeapon;
import tw.sunlittown.ironroost.api.weapon.WeaponShot;

public final class SparklerWeapon implements CustomDroneWeapon {

    @Override
    public String id() {
        return "sparkler"; // lower case letters, digits, _ or -
    }

    @Override
    public int fire(WeaponShot shot) {
        if (shot.targets().isEmpty()) {
            return 0;
        }
        LivingEntity target = shot.targets().getFirst();
        shot.fired();                                          // one action happened: one is paid for
        shot.strike(target, shot.number("spark-damage", 1.0)); // damage in the owner's name
        return 1;                                              // how many actions were effective
    }
}
```

Register it in your `onEnable`:

```java
IronroostApi.get().ifPresent(api -> {
    if (!api.registerDroneWeapon("sparkler", new SparklerWeapon())) {
        getLogger().warning("The weapon id sparkler is already in use");
    }
});
```

`registerDroneWeapon` returns false when the id is already used by one of Ironroost-Arsenal's weapons or another plugin's. An
id can be registered once per server start. Ironroost-Arsenal reads its weapon files again on the first tick after every
plugin is enabled, so files using your behavior load even though Ironroost-Arsenal starts before your plugin; `/ars reload`
reads them again later.

The server owner then adds the files:

```yaml
# weapons/sparkler.yml
id: sparkler
behavior: sparkler
damage-type: "minecraft:player_attack"
damage:
  min: 2.0
cooldown-ticks: 10
accuracy: 1.0
targeting:
  max-targets: 1
  line-of-sight: true
ammo:
  required: true
  items:
    - light
```

and a drone type in `drones/` with `weapon: sparkler` (copy `drones/machine_gun.yml` and change `id` and `weapon`).
Values your weapon reads with `shot.number("spark-damage", 1.0)` come from the drone level's own value, then
`sparkler.spark-damage` in the drone file, then the fallback.

### What a `WeaponShot` offers

| Method | Use |
| --- | --- |
| `droneId()`, `owner()`, `droneType()`, `level()` | Which drone acts and whose it is |
| `muzzle()` | Where the drone shoots from, as it was when the action started |
| `targets()` | The targets Ironroost-Arsenal chose for this action (never more than the weapon's `max-targets`) |
| `rollDamage()` | One damage roll of the drone's level (its damage, up to its maximum with its bonus chance) |
| `number(key, fallback)` | A number of the weapon (see above) |
| `fired()` | One action really happened: it is paid for. Never more than the targets this shot was given |
| `strike(target, damage)` | Damage in the owner's name; true if the server really dealt it (not cancelled, not blocked, the drone still out) |
| `heal(target, amount)` | Heals up to the maximum health; returns how much it really healed |
| `current()` | True while the drone that started this action is still the one out |
| `shootEffect()`, `beam(target, hit)` | The drone's own firing sound and particles, and a line to a target |

Rules for a weapon:

- Call `fired()` once for each action that really happened, and only then. Ironroost-Arsenal pays for exactly those (a miss
  that was fired still counts) and nothing else; the weapon never takes ammo, wears or destroys anything itself.
- Deal damage only through `strike`, so protection plugins see who is attacking and cancelled hits have no effects.
- An action that continues later (a projectile in flight) should check `current()` before it acts again: when the
  owner switches or puts the drone away, the action is over.

## What the API doesn't do (yet)

- There is no API for adding **turret** weapons or turret behaviors; turrets use the bundled behaviors (`hitscan`,
  `siege`, `freeze`, `healing`) and anything a weapon file can set.
- There is no API for changing a gun that already exists (refilling its magazine, repairing it); use the gun shop.
- Units can't be moved, their ammo can't be taken out, and a single drone upgrade can't be set; use the commands and
  menus.
- Drones that lie on the ground or are items can't be read, removed or repaired.
- Queries and the turret actions only see this server. In a shared database, a player's drones are only listed by the server they are on.
