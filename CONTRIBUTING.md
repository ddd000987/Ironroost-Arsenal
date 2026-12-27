# Contributing to Ironroost-Arsenal

This file is for people changing the code. Server owners: see [README.md](README.md) and the
[guide](docs/GUIDE.md).

## Building

You need JDK 25 and Maven.

```
mvn package
```

If `repo.papermc.io`, PlaceholderAPI's or PacketEvents' repository can't be reached, run `build-support/build-deps.sh`
first. It builds `paper-api 26.4` from Paper's public source, PlaceholderAPI 2.12.4 (as
`me.clip:placeholderapi:2.12.4-local`, the same commit BattleDrones used) and the PacketEvents 2.15.1 API (as
`com.github.retrooper:packetevents-api:2.15.1-local`, only for the optional scope zoom hook) from their sources, into
your local Maven repository; then run `mvn package`. All three are `provided` dependencies, never packed in the jar.
Some machines default to an older JDK: point `JAVA_HOME` at JDK 25 before running the script and Maven. The result is
`target/Ironroost-Arsenal-<version>.jar`.

## The companion mod

`companion-fabric/` is the optional client mod, a separate Gradle project (JDK 25 or newer, Gradle 9.8 or newer). It embeds
the resource packs exactly as the plugin builds them, so build the plugin first, then export the packs, then the mod:

```
mvn package
powershell -File companion-fabric/sync-packs.ps1
cd companion-fabric
gradle build
```

The result is `companion-fabric/build/libs/ironroost-companion-<version>.jar`. `sync-packs.ps1` writes to
`src/main/generated/`, which isn't in Git; run it again after every change to the packs, or their SHA-1 no longer matches
the server's and players download the pack after all.

- The two sides talk over the plugin channel `ironroost:companion`. The format is `CompanionProtocol` in the plugin, and
  the mod compiles that same file, so it may only use the JDK. Raise `PROTOCOL_VERSION` with every change of the layout;
  the sides then refuse each other and tell the player which one is too old.
- Server side: `companion/CompanionService` keeps one session per player with the mod, reads their actions (limited per
  second) and sends the HUD when it changed.
- Client side: `CompanionNetwork` shakes hands from the client tick, not from the join event: the server names its
  channels only after the login packet.
- Code outside the mixin package may not name a mixin class. Private methods are called through the interface
  `MinecraftInvoker`.

## Tests

`mvn test` runs only the tests (1,796 at the time of writing). They run on a simulated server
(`testkit/FakePlatform`), not a real Paper server, with SQLite in a temporary folder.

The tests tagged `mysql` (63 at the time of writing) need a real MySQL or MariaDB server and only run with
`mvn -Pmysql test`. They read the server from environment variables and make their own tables with a random prefix,
dropping them afterwards:

```
export IR_TEST_MYSQL_HOST=127.0.0.1 IR_TEST_MYSQL_PORT=3306 IR_TEST_MYSQL_DATABASE=irtest \
       IR_TEST_MYSQL_USER=ir IR_TEST_MYSQL_PASSWORD=secret
mvn -Pmysql test
```

For 0.10.0 they were run against MariaDB 10.11.14 (Ubuntu package) and MySQL 8.0.46 (the Ubuntu
`mysql-server-core-8.0` package unpacked into a folder and started on port 3307 next to MariaDB). The database
drivers are not packed in the jar: Paper ships sqlite-jdbc and mysql-connector-j (see the `paper-server` build file);
the tests use the same versions.

## Where Ironroost-Arsenal is going

Ironroost-Arsenal began as a merge of SunlitTurrets and BattleDrones; the drone code has since been written anew. The work goes in milestones, each with its
own tests:

| Milestone | Content |
| --- | --- |
| M00 | Baseline: both original test suites run (SunlitTurrets 296, BattleDrones 22) |
| M01 | One plugin started from SunlitTurrets: one entry point, `/arsenal` (`/ars`), `ironroost.arsenal.*` permissions, GPL-3.0 |
| M02 | Unit contract: turrets and drones behind one interface (`UnitRef`, `UnitSnapshot`, `UnitPort`) |
| M03 | Turret types and weapons: a `WeaponRegistry`, config versions that fill in new keys |
| M04 | Storage: SQLite by default, optional MySQL/MariaDB shared by several servers, player leases for server switching |
| M05 | One ammo ledger for turrets and drones |
| M06 | Targeting, protection hooks (WorldGuard, Towny, Lands, GriefPrevention) and hit resolution |
| M07 | Machine gun drone, end to end |
| M08 | The other nine drones of the original (laser, healing, mortar, F&F missile and shield; flamethrower, lightning, rocket and teleport were removed later) |
| M09 | Shop, upgrades, menus, commands, Vault costs, PlaceholderAPI, public API |
| M10 | Integration, documentation and the 0.10.0 release |

Version 0.11 adds hand-held guns, merged from WeaponMechanics 4.3.1 (MIT), in phases with their own tests and an
independent review after each one:

| Phase | Content |
| --- | --- |
| G00 | Baseline and probes: the file-by-file inventory of WeaponMechanics (`docs/gun-inventory.md`), view rotation, zoom and resource pack API probes, MIT notice |
| G01 | Gun skeleton: gun types from `guns/*.yml`, gun items and identity, keys and situations, `/ars gun give` and `list` |
| G02 | Shooting and damage: fire modes, spread, instant and flying bullets, hit zones, dropoff, armour wear, protection |
| G03 | Magazines and reloading, the action (slide, pump, lever, revolver), shared ammo, money ammo, write-back, dupe safety |
| G04 | Recoil, view kick, scopes (attribute, walk speed or PacketEvents zoom), night vision |
| G04R | The resource pack: original models, item definitions, pack sounds, three ways of delivery, pack state |
| G05 | Explosions, throwables, block damage with regeneration, rockets |
| G06 | Gun shop, money and item prices, durability and repair, placeholders, the gun part of the API and the four gun events |
| G07a / G07b | Knife, stim, flashbang, cluster grenade, airstrike, sticky grenade, piercing and glancing bullets, guns hitting drones; state models |
| G08 | Leftovers from the reviews, the 0.11 acceptance matrix, documentation, the 0.11.0 release |

## Project structure

Source: `src/main/java/`.

- `tw/sunlittown/ironroost/`: new code. `IronroostPlugin` is the only entry point (the only class that
  extends `JavaPlugin`) and refuses to start while BattleDrones is installed (enabled or
  not); `IronroostCore` starts and stops everything and owns the one `core/GameClock`; `command/IronroostCommand` is `/arsenal`
  (`/ars`), which hands `/ars turret ...` to the turret commands. New shared code goes under this package.
- `tw/sunlittown/ironroost/core/`: the unit contract shared by turrets and drones. `UnitRef` is a unit's
  permanent identity (`kind` tells a turret from a drone of the same type id; look things up by `typeKey()`),
  `UnitSnapshot` is its read-only state at one `revision`, and `UnitPort` is how shared code reads a unit and
  writes back (`applyChange(unitId, expectedRevision, change)`, refused as `STALE` when the unit changed
  since, applied whole or not at all, never touching ammo). `IronroostCore.units()` holds one port per kind.
  Nothing in `core/` may use turret classes or server classes (`CoreIndependenceTest`).
- `tw/sunlittown/ironroost/turret/TurretAdapter`: turrets as a `UnitPort`. It reads and writes the `Turret`
  objects and numbers its revisions by comparing each snapshot with the last one seen (separate from the stored
  revision, which `TurretStore` keeps).
  Values with a feature of their own (health, ammo stock, trusted list…) are never traits. Drones are a `UnitPort`
  too since M09 (`drone/DroneAdapter`: the drones of players loaded on this server; a player leaving takes theirs
  away). `UnitPortContractTest` runs every case against turrets, `testkit/FakeDronePort` and the real drones.
- `tw/sunlittown/ironroost/gun/`: hand-held guns (0.11, rewritten from WeaponMechanics, see NOTICE and the gun plan's
  phases G01 to G08). A gun is an item, not a unit. `GunsCore` owns the gun types (`GunRegistry`, read from `guns/*.yml`
  by `GunTypeLoader` together with every other file through `TurretsCore.extraFiles`, so a broken gun file refuses the
  reload like any other) and each player's `GunHolder`; `GunHands` takes guns in hand and writes them back to their items,
  `GunStates` shows a gun's state model and ammo bar, `GunSounds` plays sounds, and `GunInput` routes the keys (`GunKeys`: one key per action, a sneaking key wins
  while sneaking, a key no action uses stays free for the drone hotkey). Each action is a
  `GunActionHandler` set in `GunsCore#registerHandlers`; sections of the gun files added by later phases are `GunPart`s
  (`GunsCore#registerParts`). Gun items keep their `GunStack` in persistent data (`GunItemData`); `GunIdentities` gives a
  copied gun a new id so two guns never share a magazine. Everything from the server goes through `GunPort`
  (`BukkitGunPort`; tests use `testkit/FakeGunPort`), and `GunListener` turns server events into keys.
  - One path for every weapon: `GunFiring` fires, throws, stabs and injects (it alone calls `GunShootEvent`, takes the
    round and the wear, and heals), `GunReloading` runs reloads and the action, `GunScoping` zooms. A weapon has no
    damage or ammo code of its own; `WeaponMatrixGunTest` checks this in the source.
  - Sub-packages: `shoot/` (fire rate, spread, recoil), `reload/` (reload plan and phases, the action, `AmmoPouch` over
    the shared ammo catalogue), `scope/` (`ZoomDriver` with the attribute, walk speed and PacketEvents methods;
    `hooks/PacketEventsZoom` is the only class that touches PacketEvents, after checking it is installed),
    `projectile/` (`Bullet`, `BulletFlights` with the `max-projectiles-in-air` cap, piercing and glancing), `damage/`
    (hit zones and `GunDamage`, through the same protection filters and `DamageSource` as units), `explode/`
    (explosion shape, exposure, throwables, sticky and bouncing things, block damage and regeneration) and `pack/`.
  - Gun file sections: `GunType` holds the parsed specs (`ShootSpec`, `ReloadSpec`, `ScopeSpec`, `MeleeSpec`,
    `InjectionSpec`...). Bundled gun files have their own `config-version` (`GunFiles` adds
    the settings a newer version brought and leaves every value there) and are written once (`data/bundled-guns.txt`).
  - State on the item: the magazine is kept in `GunHolder` while firing and written onto the item
    (`write-back-idle-ticks`, slot change, inventory, drop, death, quit). The quit listener runs at `LOWEST` and
    `plugin.yml` has `loadbefore: [HuskSync]`, so the rounds are written before an inventory sync plugin saves.
  - State models (`GunStates` picks reload > aim > empty >
    sprint; `ModelMode`) were added in G07b. A gun in the off hand does nothing (`Hand`). `AimPose` (`guns.aim-pose`) shows clients an unseen loaded crossbow in the
    off hand, which makes the game hold both arms out; it is never a real item. The guns' base items are
    spears (but the guided launcher's, which is carried low), which the game holds with the arm half raised; `SpearHold` takes their attacks off. `AmmoBar` maps magazine rounds onto the item's durability bar
    (`guns.ammo-bar`), `GunRepair` handles `guns.durability.enabled` and `guns.repair.price-share`, and
    `AmmoLot` handles `reload.ammo-per-shot`.
- `tw/sunlittown/ironroost/gun/pack/`: the gun resource pack. `PackBuilder` builds `Ironroost-Arsenal-pack-<style>.zip` for
  each `PackStyle`: the bundled ones are listed in `pack-styles.yml` (a folder such as `resourcepack/` with its
  `index.txt`; one without it is left out), the owner's are folders under `resourcepack/styles/`. On top come the server's `overrides/`, then the
  generated `pack.mcmeta` and item definitions (`ItemDefinitions`, every one with `hand_animation_on_swap: false`).
  `UnitSounds` maps the 13 bundled turret and drone weapons' shoot, hit and blast sounds to the pack's, and
  `PackSoundRouter` plays each player the pack's sound or the vanilla one.
  Entries are sorted with a fixed time, so the same files always give the same SHA-1. `GunPackService` builds them on
  start and reload, sends the one `theme` names (`url`, or `self-host` through `SelfHostServer`, which only answers
  `GET /Ironroost-Arsenal-pack.zip`) and tracks each player's answer for `/ars gun pack status` and their sounds. With
  `delivery: none` players say themselves whether they have the pack (`PackChoice`, saved in their profile).
  Names and lore: `Lang` sends the keys of `gun-types`, `ammo-items`, `turret-types` and `drone-types` as translatable
  text `ironroost.<key>` with the server's neutral text as fallback; each style has them in
  `assets/ironroost/lang/*.json` (`PackContractTest` keeps all files in step). `build-support/gun-assets/EDITIONS.md`
  says how the styles' files are made.
  The first models and textures were written by `build-support/gun-assets/generate.py`
  (`python3 build-support/gun-assets/generate.py src/main/resources/resourcepack`; running it again gives the same
  bytes), the turret heads and drone bodies by `build-support/gun-assets/units.py` (no arguments; it stops when two boxes
  of a model would flicker on the same plane; the large turrets are in `turrets.py` next to it). A bundled turret is
  three displays: the gun, which turns both ways, its mount (`<type>_base`), which only turns sideways, and the armor
  around the block (`<type>_shell`), which stands still. An Interaction entity takes clicks on the upper half. Left hand poses have the same numbers as right hand
  ones, because the game mirrors them itself. Add a new weapon's model there, list every new file in `index.txt` and credit it in
  `resourcepack/CREDITS.md`; `AssetCreditsTest` checks all three agree.
- `tw/sunlittown/ironroost/companion/`: the server's side of the companion mod, see [above](#the-companion-mod).
- `tw/sunlittown/ironroost/weapon/`: weapons and unit types, shared by turrets and drones. `WeaponRegistry`
  holds the behaviors (registered once: `hitscan`, `siege`, `freeze`, `healing`) and the weapons read from
  `weapons/*.yml` by `WeaponLoader`. A behavior says which kinds of unit may carry it (`WeaponBehavior.kinds()`);
  a type whose weapon its kind can't carry is refused when the files are read. `StatLayers` works out every
  number in this order, later winning: built-in → config.yml `unit-defaults` → weapon → type → group → level
  (each level from the one below). `UnitTypes.merged` lays a type file over its weapon's file (sections key by
  key, lists replaced) so features read their own sections from `TurretType.section()` whichever file sets
  them. `UnitCatalog` is one complete version of all of it, with each `ResolvedStats` worked out up front and
  keyed by kind, type, group and level; its `version()` counts up with every load put in use.
  `DroneTypeLoader` reads the numbers in `drones/*.yml`; `drone/DroneType` reads the rest (look, flight, dead rules). Nothing here may use turret or server
  classes other than `org.bukkit.configuration` (`CoreIndependenceTest`).
- `tw/sunlittown/ironroost/config/`: `ConfigProblems` (problems, some of them errors: a reload with an error is
  refused and nothing changes) and `ConfigUpgrader` (`config-version`: reports a file from a newer version; the usual
  pass in `DataFiles` adds new settings without touching set ones). There are no steps yet: development versions before
  1.0.0 aren't upgraded. When the layout changes, raise `CURRENT` and add a step that only acts on what it finds and
  never overwrites.
- `tw/sunlittown/ironroost/combat/Hitscan` (M07): the one hitscan algorithm, used by turrets
  (`turrets/combat/BurstAttack` adapts a `FireContext`) and drones (`drone/DroneTicker`). A caller gives it a
  `Hitscan.Shot` (targets, accuracy, random, damage roll, effects, `fired()` to pay, `strike()` to deal damage, `miss()`);
  the random numbers are drawn in the same order for both, so the same seed gives the same volley.
- `tw/sunlittown/ironroost/drone/` (M07): drones. `DronesCore` wires them (types from the shared `UnitCatalog`,
  summon/retract, admin unlock); `DroneSessions` reads and saves each player's drones as they come and go, `DroneUpkeep`
  heals and warns once a second, `DroneAmmo` loads and unloads, `DroneOrders` holds the owner's choices (targets,
  modes), `DroneHits` counts hits and breaks drones, `DroneLooks` picks the model; `DroneTicker` runs every tick
  on the shared `GameClock`: owner checks, flight (`Flight`: a spot beside the owner, half a range from a chosen target or a place it was sent to, with a path check
  before each step), and firing through the shared `TargetPolicy`/`TargetFinder` with `AmmoLedger`
  reserve/commit, like `TurretTicker`. Drones keep their own `RuntimeTable` (the turret upkeep forgets every id that
  isn't a turret); a new `ActiveDrone` generation starts on every summon or relocation, and a shot whose generation
  ended hits nothing. `DroneShooter` is a drone as a `Shooter`.
  Data: `Drone` (per type and player; `DroneRecords` maps it to a `UnitRecord` of kind `DRONE`, `enabled` = unlocked,
  one row per owner and type enforced by `drone_ownership`) and the player's `ProfileRecord` (group, last type,
  `resumeRequested`, trusted list in `player_trust`). `DroneStore` queues both through the shared `WriteQueue` under
  the key prefixes `drone:` and `profile:`; `PlayerDrones` is a player's session and only loads once their lease is
  `READY`, and anything read after a rejoin or lost lease is thrown away (`loadSeq`). A player's writes are drained
  before their lease is released (`IronroostCore.playerLeft`). Ammo leaves a drone only after the drone was saved
  without it (`unload`, items handed over by `finishHandOvers` at stop). `resumeRequested` is true while a drone is
  out and false once the player puts it away or it is destroyed, so a crash brings it back on the next join.
  Damage is dealt by `Damager.damageBy` with the owner as the attacker (protection plugins, kill credit and mob anger
  all see the owner) inside `DroneDamage.run`, so `DroneDamage.current()` tells listeners a hit came from a drone.
  The server side is `turrets/platform/BukkitDroneBodies` (a small invisible armor stand with an item display or a head, not
  saved with the chunk, tagged with unit id, generation and owner) and `BukkitDroneItems` (the controller, whose clicks `DroneListener` hands to `DroneControl`).
  `DroneCommand` is `/ars drone` (with `AttackMode`: `alert`, `guard`, `hold`, and `PlayerTargets`; `GuardDuty` and `GuardMemory`
  track recent fights for `drones.guard.forget-seconds`), `DroneListener` the events. Tests: `drone/DroneTest`, `drone/FirstScenarioTest` and
  `store/MysqlDroneNetworkTest` (two plugin instances on one real database).
- `tw/sunlittown/ironroost/drone/weapon/` (M08): what each drone does, one `DroneWeapon` per behavior. A drone weapon
  is the drone side of a behavior and is attached to the behavior's id in the shared `WeaponRegistry`
  (`WeaponRegistry.attach`; `DroneWeapons.registerAll` is called by `TurretsCore`): `hitscan` (machine gun, shares the
  turrets' behavior and the `Hitscan` algorithm), `laser`, `healing` (shares the healing turret's behavior),
  `mortar`, `homing_missile` (both fly a `BlastProjectile`) and `shield`. `DroneTicker` finds the
  weapon by the drone's behavior and gives it a `DroneShot` (`drone/ShotContext`): the targets, the level's numbers
  (`number(behavior, key, fallback)` reads a level extra, then the behavior's section), and the only ways to act
  (`strike` in the owner's name, `heal`, `mayHit` to check a victim again where a shot lands, `launch` a projectile).
  A weapon never pays, wears or kills: it calls `fired()` per action that really happened and `drone/DroneSpend`
  (the one payment path, also used by the shield) reserves rounds first, commits exactly the
  actions that happened, gives the rest back and wears the drone by the rounds really used (`DronesCore.wear`, the
  only wear and death). Projectiles (`DroneShot.Projectile`, flown by `drone/DroneProjectiles` once a tick) keep only
  the unit id and generation that fired them and are dropped once that drone is put away, destroyed or moved; their
  damage checks the generation again. Blasts (`weapon/Hits`) deal the plugin's own damage per victim and never use the
  server's explosion for damage; `break-blocks`/`set-fire` make one inside `TurretExplosion.run`, whose entity damage
  the listeners cancel. The shield works from `DroneListener.onOwnerHurt` (HIGH: takes its share, reserves) and
  `onOwnerHurtDone` (MONITOR: pays only if the hit wasn't cancelled). Tests: `drone/DroneWeaponsTest` (every weapon)
  and `drone/WeaponMatrixTest` (10 unit types × normal, no ammo, infinite, target gone, removed, restart).
- Players' side of drones (M09), in `drone/`: `DronePrices` reads a type's shop price, level prices (per group, with
  an optional permission per level) and action prices (`costs:` park, pursue, swap), all as the shared
  `upgrade/Cost` (items or Vault money; `MoneyCost.collect` pays an optional income account). `DroneTrade` is buying,
  upgrading, repairing and paying for actions; each refusal is checked before anything is taken, and
  `DroneBuyEvent`/`UnitUpgradeEvent` are fired last so a cancelled event takes nothing. `DroneAdmin` makes admin edits
  (unlock, lock, level, group) for online players in memory and for offline players in the database (with the
  revision check, retried once on `STALE`; refused while another server holds the player's lease). `DroneMenus` adds
  the pages `home`, `drones`, `drone`, `drone-shop` to `menus.yml` through the shared `Menus` (a page
  can carry a context: the drone type). `PlayerDrones.group()` is the saved group, else the first
  `drones.permission-groups` entry the player has permission for. What can be upgraded lives in `drones/*.yml` under
  `groups.<group>.upgrades.<item>.N` (`weapon/UpgradeTrack`, `weapon/Upgrades`; `levels.N` = one item, `level`), and `UnitCatalog.stats` works
  out each mix once. `Drone.level()` is what all items reached; items at another level are saved as extras (`upgrade.<item>`). Any number there that isn't a known stat stays as a level extra that a weapon reads with
  `DroneShot.number` (regen, rounds per shot, splash radius…). Tests:
  `drone/DronePlayerFeaturesTest`, `drone/DroneCommandsAndMenusTest`, `drone/DroneUpgradesTest`.
- Public API (M09), `tw/sunlittown/ironroost/api/`: `IronroostApi` (a Bukkit service registered by `IronroostPlugin`,
  implemented by `IronroostApiImpl`), `UnitView`, the events in `api/event` and addon weapons in `api/weapon`
  (`CustomDroneWeapon`, `WeaponShot`; `AddonWeapon` wraps one as an internal `DroneWeapon`). Nothing outside the
  `api` packages is meant for other plugins, and the `api` sources import nothing else of Ironroost-Arsenal.
  `com.example.irtest` in the tests is a stand-in addon that may only import those (`ExternalApiTest` and
  `drone/DroneFeatureEdgeCasesTest` check the imports; events reach its `@EventHandler` methods the way Bukkit delivers them).
  Weapons registered by addons are read on the first tick after every plugin is enabled. The reference for addon
  authors is [docs/API.md](docs/API.md); keep it in step with the `api` packages.
- PlaceholderAPI (M09), `tw/sunlittown/ironroost/papi/`: `PlaceholderValues` (no PlaceholderAPI classes, memory only;
  `turrets_total` is `UnitRepository.countOwned` run in the background at most every 30 seconds) and
  `IronroostExpansion`, the only class naming PlaceholderAPI (`PackagingTest`), created only when PlaceholderAPI is
  enabled.
- Prices: a `cost:` with a part that can't be read gets `upgrade/UnreadableCost`, which can never be paid (turret
  levels in `UpgradeService.load`, drone prices in `DronePrices.costs`), so a mistake never makes something free.
- Permissions made from file names (`ironroost.arsenal.drone.ammo.infinite.<type>`, `ironroost.arsenal.drone.group.<group>`) are
  declared at load as nobody's (`Platform.declarePermission`); Bukkit gives undeclared permissions to operators.
- Ammo rates (M09), `store/AmmoRates` (table `ammo_rates`): what one item of each kind was worth at
  the last start. A changed `rounds` in `ammo.yml` rescales stored balances to the same number of items (rounded
  down) and bumps those units' revisions before anything is loaded. A withdrawal whose save is refused as `STALE`
  hands nothing over (`TurretStore.refusals`, checked by the hand-over in `TurretsCore.saveUnitThen`).
- `tw/sunlittown/turrets/`: the turret code taken from SunlitTurrets. It keeps its package for now so its
  tests keep working, and moves into `tw/sunlittown/ironroost/` module by module as the milestones go.
  Everything below describes this package.

- `TurretsCore`: wires everything together; startup, `/ars reload` and saving on shutdown all go through it.
- `DataFiles` writes the bundled files, adds new settings to the owner's and reads them; `FilesReader` reads and checks all
  of them for a start or reload.
- `platform/`: everything that talks to the server sits behind the `Platform` interface (`BukkitPlatform`
  is the real server). Tests use a fake platform (`testkit/FakePlatform`), so most logic can be tested
  without a server.
- Turret types: `turrets/*.yml` (each naming a weapon from `weapons/*.yml`) → `TypeLoader` → `TurretType`.
  Stats per level are `LevelStats` (the same numbers as the shared `StatValues`); unknown numeric fields go
  into `LevelStats.extra()` for new features to read. `TurretType.section()` is the weapon's file with the
  type's file laid over it. `TurretsCore.reload()` reads and checks everything first (`FilesReader`) and only
  then puts it in use in one step (`apply`).
- Targeting: `combat/FilterChain` is an ordered list of rules (`TargetFilter`). Cheap ones run first, and
  `expensive()` ones (line of sight) run last, only on the sorted candidates. Add rules with
  `core.filters().register(...)`.
- Firing: the `WeaponRegistry` gives the `AttackBehavior` for a type's `attack()` (its weapon's behavior:
  `hitscan`, `siege`, `freeze`, `healing`). `CombatHooks` can block firing (`FireGate`), change damage (`DamageModifier`),
  act after a hit (`HitListener`) and after a volley (`AfterFire`). While damage is being dealt,
  `TurretDamage.current()` is the turret.
- Placing and using: add rules to `TurretService.placementRules` and `TurretService.accessRules`.
- Menus: the layout is in `menus.yml`; button behaviour is registered with
  `Menus.register(page, buttonId, ButtonFactory)`. Buttons without registered behaviour aren't shown.
  Clicks in the player's own inventory use `Menus.registerInventoryClick(page, ...)`. Lists with one entry
  per slot use `Menus.registerList(page, id, ListButtonFactory)` with a range such as `slots: "9-44"` in
  `menus.yml`, and are paged automatically (`MenuSession.pageIndex()`).
- Menu looks: a new button uses an `icon:` from the `icons:` list (one icon, one meaning) and keeps to the layout
  `MenuPagesTest` checks (theme on top, back and main menu bottom left, arrows bottom middle). A new icon needs an item in
  `icons:`, a drawing in `build-support/gun-assets/menu_icons.txt`, the item's vanilla look in `menu-items.json`, and a run
  of `menus.py`; `MenuArtTest` finds what is missing. See [EDITIONS.md](build-support/gun-assets/EDITIONS.md).
- Moving between pages: an open menu remembers the pages the player came through (`MenuStep`).
  `MenuSession.open` goes on to another page, `back` returns to where the player came from, `replace` swaps the page
  without a step (the shop's tabs) and `redraw` draws it again. `Nav.register(menus, page, parent)` adds the `back`,
  `home`, `prev` and `next` buttons; their texts are `menu.nav` unless the page has its own. `PlayerPicker` is a page
  that picks a player, and `Platform.askText` asks for a line of text (a dialog).
- The lists and settings of everything a player has are in `ironroost/menu/MainMenus`, the admin pages in
  `AdminMenus`. An admin button runs the `/ars` command that does the same, so permissions, checks and messages stay in
  one place. `TurretCards` draws a turret in a list and reads the other servers' turrets in the background.
- Rules: all in `rule/`. `RuleBook` reads the rule sections of `config.yml` and per-type overrides
  (`TypeRules`) and hooks them in: target rules `trusted`(70), `towny`(75); fire gates
  `owner-offline`, `world`; placement rules `world`, `towny`, `limit`, `spacing`; access rule `trusted`.
  `TrustBook` holds each player's one trusted list for turrets, drones and guns. `DroneSessions` reads and saves it with the
  player's profile; the lists of turret owners are also read at the start and, in a shared database, every 30 seconds while
  they are away. `TrustEdits` changes a list for the menu (`menu/TrustButtons`) and `/ars trust`.
  Other plugins' target rules (`TargetRule`, for example a peacekeeping mode of their own) are the filter `addon`(80) in
  `ironroost/hooks/AddonTargetRules`, which turrets and drones share. Events are in `listener/RuleListener`.
- Towny: the `platform/TownBridge` interface; `TownyBridge` calls Towny's public API by reflection (no
  Towny or an error = no towns), so building doesn't need Towny. Tests use `FakePlatform.FakeTowns`.
- Money: the `platform/Wallet` interface; `VaultWallet` calls Vault's `Economy` by reflection (it looks up
  the economy plugin each time; with none it is `Wallet.NONE`), so building doesn't need Vault. Tests use
  `testkit/FakeWallet` (which acts like an economy plugin that only uses whole numbers, rounding up, with simulated
  payment or refund failures). `money/MoneyConfig` reads `money` from `config.yml`.
- Storage: `tw/sunlittown/ironroost/store/` (M04). `StorageService` puts it together: `Database` (JDBC; SQLite
  uses one connection, MySQL/MariaDB a small pool; drivers looked up by class name), `Schema` (`schema_history`;
  add a new step and raise `Schema.CURRENT` for any table change, never edit a released step; a database newer
  than the plugin refuses to start), `UnitRepository` (every write checks the stored revision:
  `save(record, expected, server)` and `delete(...)` return `DONE`, `STALE` or `GONE`; removals leave a tombstone),
  `WriteQueue` (one waiting write per unit, merged in place, written in order off the main thread, failures kept and
  retried), and in a shared database `ServerRegistry` (one row per server-id, heartbeat, `ConfigFingerprint`;
  `registerWaiting` lets a server whose id was in use until moments ago watch the row for up to the lease time and take
  over when it isn't renewed, so a crashed server restarted at once by a hosting panel starts; tests pass a `Waiter`
  that moves a clock instead of sleeping) and
  `LeaseRepository`/`PlayerLeases` (which server may change a player's data; times are the database's clock).
  `StorageSettings` reads `storage:` in `config.yml` at start only. `StorageMigrator` backs `/ars migrate-storage`.
  Writes still waiting when the server stops and the database can't be reached go to `data/pending-writes.dat`
  (`WriteSpool`, via `WriteQueue.Op.pending()`) and are written at the next start, before anything is loaded,
  with the same revision checks (already there: skipped; overtaken by something newer: dropped and logged).
  A file that can't be read stops the start (the server owner moves it away to start without it). The file records
  `StorageSettings.describe()`; a file kept for another database is set aside as `pending-writes.dat.other-storage-<time>`
  and not written. Items waiting
  for their write (`TurretsCore.saveUnitThen`) are handed over by `TurretsCore.stop()` after the last writes, since
  the server drops main-thread tasks once the plugin is disabled.
  Nothing in `store/` uses turret or server classes (`CoreIndependenceTest`).
- Saving turrets: `turret/TurretStore` compares every turret with what it last sent and queues only the changed ones
  (and removals), each with the next revision; `turret/TurretRecords` turns a `Turret` into a `UnitRecord` and back
  (level, health, wear, target settings and ammo by kind get their own columns and tables; any other
  key of `Turret.data()` goes to `unit_extras` unchanged, so data put there by new features is saved with it).
  Features keep calling `markDirty()`/`requestSave()` and never touch the database. A save the database refuses
  (someone else changed the turret) reads it again and puts the database's values in the placed turret.
- Ammo (M05): the shared part is `tw/sunlittown/ironroost/ammo/`, used by turrets and drones alike, with no turret
  or server classes (`CoreIndependenceTest`). `AmmoCatalog` reads the kinds in `ammo.yml` and checks a unit's
  `ammo:` section (`AmmoRules`; anything that would widen what it takes is an error, and the kept reading is the
  narrower one). `AmmoAccount` holds one unit's rounds by source (an ammo code, or `_free` for rounds nobody put in);
  the total is always the sum. `AmmoLedger` is the only code that changes an account: deposit (`canDeposit`,
  `room`, `credit`), withdraw (whole items of one kind), firing (`reserve` before, `commit` with what was really
  fired, `release`), `setTotal`, `close` on removal. `AmmoMatcher` is the one rule for which kind an item is (this
  plugin's mark plus the material; a broken or foreign mark is no ammo). The turret side is
  `tw/sunlittown/turrets/ammo/AmmoService`: it plugs a `CombatHooks.Charger` into `TurretTicker` (attacks call
  `FireContext.fired()` once per shot really fired; the ticker settles in `finally`), and does the item exchange
  with players (`depositInto`/`withdrawFrom` work on any account, so drones use them too). Rounds leave a turret
  only through `SaveBarrier.saveThen`: the turret is saved without them before the items are handed over.
  `Turret.ammoAccount()` is the turret's account; `TurretRecords` maps it to `ammo_balances`. `AmmoCatalog` also
  defines the infinite ammo box (`infinite-box`, guarded against placement/crafting by `listener/AmmoBoxListener`).
  Buttons are in `menu/AmmoButtons`; player inventory handling is in `platform/PlayerItems`.
- Targeting (M06): the shared rules are `tw/sunlittown/ironroost/target/`, used by turrets and drones alike, with no
  turret classes (`TargetingTest.theSharedRulesKnowNothingOfTurrets`). A unit is seen as a `Shooter` (owner, type,
  `Targeting`, chosen groups, priority, range; turrets give `turrets/combat/TurretShooter`). Every rule
  is a `TargetFilter` in the `FilterChain`; a filter says which `Purpose` it applies to (damage and pursuit by
  default; healing, shields and teleports have their own rules), at which `Phase` (select, fire, impact; line of sight
  doesn't apply at impact), whether it is `expensive()` (run after sorting, within the scan's budget) and whether it
  is a `safety()` rule that no wide splash or hand-picked target may skip. `TargetPolicy` is the one place that asks
  the chain; `TargetFinder` gathers candidates, sorts them (ties by distance, then id) and runs the expensive rules
  with a cursor in the unit's `LockState`, so a scan that runs out of budget carries on next time. `Friends` works
  out friends with any town or land plugin through `Friends.Relations`. Turret-only rules (such as the trusted list)
  stay in `turrets/rule/RuleBook`, written against `Shooter`.
- Protection hooks (M06): `tw/sunlittown/ironroost/hooks/`. `ProtectionHook` is one plugin (PvP at a spot for an
  owner, claimed animals, region ids, relations, `failing()`); `ProtectionHooks` puts the installed ones together with
  the settings from `config.yml` (any refusal refuses; a failing or missing required plugin spares players but not
  mobs, with a warning at most once a minute); `ProtectionFilters` adds the `no-pvp`, `claimed-animals`, `regions` and
  `relations` rules. WorldGuard and Towny come from the existing bridges (`turrets/platform/BridgeHooks`); `LandsHook`
  and `GriefPreventionHook` call those plugins by reflection only, so nothing links against them. Their tests, and the
  test of `WorldGuardBridge` (PvP flag and region ids), run against stand-ins of the plugins' APIs under
  `src/test/java/me/` and `src/test/java/com/sk89q/` (never in the jar); the real plugins are untested.
- The turret loop (M06): `turrets/combat/TurretTicker` runs every tick on the plugin's one `GameClock`
  (`IronroostCore` moves it; a `TurretsCore` on its own, as in tests, moves its own). Each turret's timers and lock are
  in `ironroost/combat/UnitRuntime` (kept in a `RuntimeTable` across reloads; a removed turret's entry is forgotten,
  so its generation ends). A turret acts when its next action is due: it reuses its lock while the last scan is
  recent and every locked target still passes the fire-phase check, otherwise it scans again. Nothing found backs
  off to `idle-scan-interval-ticks`; a volley that fired nothing waits a moment instead of the cooldown; a lag never
  makes up missed shots. `aim(...)`/`clearAim(...)` point a turret at one target by hand (for the API); it follows every rule and never swaps to another target by itself.
- Hits (M06): `Damager.damage` returns a `DamageResult` (`ironroost/combat/DamageOutcome`: none, dealt, killed,
  cancelled, unknown). On the server, `DamageWatch` and `listener/DamageMonitor` (MONITOR, read only) tie the damage
  event back to the hit. `FireContext.strike(...)` only tells hit listeners (effects, damage numbers, kill notes) when
  the hit was effective; a cancelled or unknown one goes to `refusedListeners` instead. A shot that was fired is paid
  for even if it is cancelled later; nothing is charged or refunded where it lands. Siege shells carry an `Impact`
  (lands once, each victim once) and check `FireContext.sourceStillThere()` before landing.
- Upgrades: `upgrade/`. `UpgradeService` decides whether an upgrade is possible, takes the cost and
  levels up. Costs use the `Cost` interface, with kinds registered by `CostKind` (`items` → `ItemCost`,
  `money` → `MoneyCost`). Add a new way to pay with `core.upgrades().registerCostKind(...)`. Each cost has
  `order()` (lower is taken first; money goes last), `available()` (when false the whole level shows as
  unavailable), `refund()` (undo after a later failure) and `settled()` (clean up after success). Each
  level's `health` and `max-ammo` are in `LevelStats.extra()`. The level is stored on the turret item,
  so picking it up and placing it again keeps it.
- Repair: `money/RepairService` (rules in `money/RepairRules`: global plus each type's `repair:`
  override). `quote(...)` works out the missing health, the price and how much can be repaired when the
  player is short. Buttons are in `menu/RepairButtons`; health uses `health/TurretHealth.set(...)` and
  the time since the last hit uses `TurretHealth.millisSinceHit(...)`.
- Languages: `config/Languages` reads every `lang/*.yml` and picks a file for each player's `locale()`;
  `config/Lang` is one language (missing keys fall back to the bundled file of the same language, then
  English). `Lang.send(recipient, …)` uses the recipient's language. For text inside a message that
  should change with the reader's language, use `LocalText`. The old bundled Chinese names are listed in
  `legacy/old-default-texts.yml` (`LegacyTexts`).
- Holograms: `display/TurretDisplays` updates every few ticks, only touching loaded chunks and only
  changing text that changed. When every online player reads one language, each turret has one text
  entity; with several languages there is one per language, each shown only to that language's readers.
  The actual entities are in `platform/Holograms` (`BukkitPlatform` uses `TextDisplay`, not saved to the world).
- Turret entities: `platform/TurretEntities` holds every text, head, mount, armor and click box by reference. Never drop
  or replace a reference without `remove()` first. Leftovers are swept once a second, when a turret goes, and when an
  entity comes into the world; each sweep that finds one logs a line.
- Turret removal: `TurretService` tells listeners why a turret was removed (picked up, removed,
  destroyed, command); ammo and holograms clean up through this.
- Combat: each volley has a `FireContext`; attacks use `ctx.strike(...)` (or `ctx.hit(...)`), `ctx.heal(...)` and `ctx.miss(...)`.
  Damage passes through `CombatHooks.damageModifiers` in order (`critical` before `armor`), heals through
  `healModifiers`, and then `hitListeners` / `healListeners` / `missListeners` are told. Whether a hit was
  a crit, was blocked by a shield, and where it came from are recorded in `combat/HitNotes`. `fight/` has
  crits, armor, on-hit effects and kill drops. The siege shell and explosion are in `platform/Visuals`
  (`lob`, `breakBlocks`); `TurretExplosion.active()` is true during the plugin's own explosions.
- Turret health: `health/TurretHealth` stores damage taken in `damage` in `Turret.data()` (not stored at
  full health); the maximum is each level's `health`. Destruction goes through
  `TurretService.Removal.DESTROYED`. Events are in `listener/CombatListener`, explosions in
  `TurretListener.explode`. `damageListeners` let other features know a turret was hit.
- Damage numbers and heads: `display/DamageNumbers` (grouped by each viewer's language) and
  `display/TurretHeads` (`model/Facing` stores placement yaw snapped to 8 directions; `display/HeadPose` handles
  target tracking, idle return and sweep); the entities are in `platform/Visuals` (`BukkitVisuals` uses `TextDisplay` and
  `ItemDisplay`, not saved to the world). Actions on mobs are in `platform/EntityActions`. Rich item and shop
  descriptions with live config stats are built in `ironroost/text/UnitDescriptions`.
- Bundled types and list entries: `data/bundled-turrets.txt` (and one for each other folder) and `data/bundled-list-entries.txt` remember
  which bundled type files, ammo kinds and limit tiers were already added, so later versions add new
  ones once and ones the server owner deleted don't come back.
- Gun tests live in `src/test/java/tw/sunlittown/ironroost/gun/` (and `gun/pack/`), one class per feature
  (`ShootModeTest`, `ReloadTest`, `ScopeTest`, `ExplosionShapeTest`, `GunShopTest`, `StateModelTest`...) plus one
  class per topic (`BlockReturnAndPickupTest`, `InjectionAndDropKeyEdgeCasesTest`...) for the defects the reviews found. `WeaponMatrixGunTest`
  runs every bundled weapon through the same checks. `GunAcceptanceTest` and the older tests together cover the 0.11
  acceptance matrix; `docs/acceptance-guns.md` maps each case (V01 to V16) to its tests and says which can only be
  checked on a real server (`docs/real-server-test-g04.md` to `-g08.md`). `GunInventoryDocTest` keeps
  `docs/gun-inventory.md` adding up.
- Release checks: `ReleaseChecksTest` checks that every command has English and Chinese help and a
  permission, every permission used in code is in `plugin.yml`, admins have every admin permission,
  denial messages exist in both languages, both language files have the same keys and every bundled
  turret type and ammo kind has a name in both, and the defaults are safe (no block breaking, template
  disabled, bundled turrets cost no money). `DefaultFilesTest` checks that the language files match and
  every text the code uses exists. `config/LanguagesTest` checks that the whole server reads the one language
  set in `config.yml`, English fills in missing texts, items, holograms and damage numbers use it, and the
  older per-player `language:` section is migrated.

## Releases

1. Bump the version in `pom.xml` (`plugin.yml` takes it from `${project.version}`). The READMEs name no version, only a
   "Test version" note under the introduction that goes away with 1.0.0.
2. Run `mvn -B clean verify` and `mvn -B -Pmysql test` against MariaDB and MySQL 8; write down the counts.
3. Check the jar (`target/Ironroost-Arsenal-<version>.jar`): one `plugin.yml` with the right version, only
   `tw/sunlittown/**` classes (no Paper API, PlaceholderAPI, database drivers, bStats, test classes or stand-ins;
   `PackagingTest` checks part of this), and the bundled files (`config.yml`, `ammo.yml`, `menus.yml`, `lang/`,
   `weapons/`, `turrets/`, `drones/`, `guns/`, `resourcepack/`). Since 0.11 also: no Kotlin, NMS or PacketEvents
   classes in it, the MIT licence text of WeaponMechanics and MechanicsCore under `licenses/`, and every resource pack
   file credited in `CREDITS.md`.
4. Try the jar on a test server with the checklists in `docs/real-server-test-*.md`.
5. Tag the version and publish it as described in the next section. The GitHub release gets the jar and the resource packs (`Ironroost-Arsenal-pack-<style>-<version>.zip`,
   the zips the plugin builds with the default settings). Write the changes in the release notes
   themselves, not only a link: English in the top half, Traditional Chinese in the bottom half
   (`docs/release-notes/` keeps each version's notes).
6. `docs/release-checklist.md` is the plan's pre-release checklist (section 11.1), filled in for the last release.

### Development builds for members, final versions for everybody

A final version (the plugin, the companion mod and the resource packs together) is GPL-3.0-or-later and free for
everybody on the day it is released, and so are its patches. While the next one is being made, members get its
development builds (`1.1.0-dev.1`, `1.1.0-dev.2`...) under `build-support/member/MEMBER-LICENSE.txt`; they become free
under the GPL when the final version (or a higher one) is released. There is no fixed day for that. Development happens
in a private repository; the public one, `SunlitTown/Ironroost-Arsenal`, gets one commit for each final version and
nothing of the development builds. `build-support/release.py` (Python 3.12 or newer) prepares everything and never pushes
or uploads.

A development build:

1. Set the version in `pom.xml` and `mod_version` in `companion-fabric/gradle.properties` to `1.1.0-dev.1` (they must be
   the same), commit, and tag it:
   `git tag -a v1.1.0-dev.1 -m "Ironroost-Arsenal 1.1.0-dev.1"`.
2. `python3 build-support/release.py member 1.1.0-dev.1` builds the plugin (Maven profile `member`), exports the packs and
   builds the mod, and checks that the three belong together: `target/Ironroost-Arsenal-1.1.0-dev.1.jar` and
   `companion-fabric/build/libs/ironroost-companion-1.1.0-dev.1.jar`, both with the member license in them.
   Arguments for Maven go after `--`; `MAVEN`, `GRADLE` and `POWERSHELL` name other programs; `JAVA_HOME` must be JDK 25 or newer.
   Always build it this way: Maven without the profile leaves the member license out of the plugin.
3. Only members get these two jars, and they give the mod to their own players. The public mod download stays at the
   newest final version, so players of a server with a development build may still come with that one: when
   `PROTOCOL_VERSION` is raised, they play as without the mod and the chat tells them to update.

A final version:

1. Set both versions to `1.1.0`, commit, and tag it: `git tag -a v1.1.0 -m "Ironroost-Arsenal 1.1.0"`.
2. `release.py open 1.1.0 --public <clone>` commits exactly the tag's files to `main` there. Build the plugin and the mod
   from the tag without the profile, and publish them together. `release.py status` lists who each version is for.
3. Look at the commits, then push them with the command the script prints.

Fixes for security holes, item duplication and data loss don't wait for the next final version: make a patch from the tag
of the newest final version (1.0.0 becomes 1.0.1, with the fix only), open it at once, and put the fix in the next
development build too.
Never fetch this repository into the public clone; the script refuses to go on when it finds private commits there.
Pull requests merged in the public repository must be brought into the private one before the next version opens.
The script's tests: `python3 -m unittest discover build-support`.

### Contributions

By opening a pull request you confirm that you wrote the change, and you agree that SunlitTown may distribute it under
GPL-3.0-or-later and also under other licenses, such as the member license. You keep the copyright in your work.
Pull requests without this agreement can't be merged.

## Conventions

- Code, comments, docs, branch names, commits and pull requests are in English. The exceptions are
  `README.zh-TW.md`, `docs/GUIDE.zh-TW.md`, the Traditional Chinese language file and the bottom half of release notes.
- `README.md` (English) and `README.zh-TW.md` (Traditional Chinese) are product introductions for server owners
  (features, install, usage) and must say the same thing. Settings, commands, permissions and other details for server
  owners belong in `docs/GUIDE.md` and `docs/GUIDE.zh-TW.md`, which must say the same thing too. Developer content belongs
  in this file.
- Player-facing text lives in the language files, never in code; adding a language should only take one more file.
