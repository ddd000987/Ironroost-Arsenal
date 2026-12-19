# Merge inventory (milestone M00)

This file records where Ironroost started and which feature of each original plugin is moved in which
milestone. It is for contributors; server owners read the README.

## Baseline

Both originals were built and tested on 2026-12-19 with OpenJDK 25 (Ubuntu package), Maven 3.9 and
`paper-api 26.4.local-SNAPSHOT` built from PaperMC/Paper commit `1c48cede1416b064d1bb0c97079ee041bb255e3f`
(by the BattleDrones `build-support/build-deps.sh`; SunlitTurrets' own script pins `b7147929`, and both
suites pass against either).

| Source | Version and commit | Java / YAML size | Tests |
| --- | --- | --- | --- |
| SunlitTurrets (`ST`) | 1.3.0, `ed119ae1db2c27ca0c38396496c9b1f8a33eac53` | ~13,000 lines of main Java (139 Java files with tests) | 296 run, 0 failed |
| BattleDrones Paper 26.4 port (`BD`) | 1.3.10-paper26.4, `10e93064be311c760fd48c5146e304cc41de7efb` | ~11,100 lines of main Java (76 Java files with tests), 58 resource files (~11,000 lines YAML) | 22 run, 0 failed |

Ironroost after M01: 310 tests (the 296 from ST, renamed where they name commands or permissions, plus 14 new).

## Turret features (from ST, already in Ironroost)

All of ST's features came in at M01 unchanged apart from names: four bundled types (burst, slowness,
siege, healing) plus a disabled example, targeting filters and priorities, peacekeeping, trusted lists,
owner-offline rules, Towny and WorldGuard hooks, worlds, limits, spacing and area protection, ammo items
and stock, upgrades with item and money costs, repairs, holograms, turret health, critical hits, armor,
on-hit effects, kill drops, damage numbers, turning heads, menus from `menus.yml`, one server-wide
language with `en_us` and `zh_tw`, and every `/st` subcommand (now `/ir turret`).

| ST feature | What changes | Milestone |
| --- | --- | --- |
| `/sunlitturrets` (`/st`, `/turret`, `/turrets`) | `/ironroost turret` (`/ir turret`); optional aliases come back behind a setting | M01, aliases M09 |
| `sunlitturrets.*` permissions | `ironroost.admin`, `ironroost.bypass`, `ironroost.turret.*` | M01 |
| `data/turrets.yml` | SQLite or MySQL with a server id | M04 |
| Ammo: count shots after a volley (`AfterFire`) | One ammo ledger with reserve and commit, shared with drones | M05 |
| Combat filters, rules, Towny, WorldGuard | Shared target policy; protection hook adds Lands and GriefPrevention | M06 |
| Attack types | Move into a `WeaponRegistry` shared with drones | M03 |
| `money.whole-amounts` default `true` | Review for a general plugin (most economies allow decimals) | M09 |
| `legacy/old-default-texts.yml`, bundled-list files | Only needed for ST's own old versions; replace with config versions | M03 |

## Drone features (from BD, still to move)

| BD feature | Where it is in BD | Milestone |
| --- | --- | --- |
| Drone session: spawn, follow, park, stationary, move, recall, swap | `managers/DroneManager`, `TaskManager`, `data/DroneHolder`, `PlayerConnect` | M07 |
| Machine gun | `external/drones/MachineGun` | M07 |
| Laser, healing, flamethrower, lightning, rocket, mortar, homing missile, shield generator, teleport | `external/drones/*` | M08 |
| Target finding and line of sight | `managers/EntityManager`, `TaskManager` | M06/M07 |
| Controller item (manual targeting, follow mode) | `managers/DroneControllerManager`, `utils/ControllerUtils` | M07 |
| Health, wear, low health and low ammo warnings, death, regeneration | `listeners/ProjectileHit`, `PlayerAnimation`, drone yml `dead`, `low-ammo` | M07/M08 |
| Groups and levels per drone type | `drones/<category>/<type>.yml` | M03/M09 |
| Shop, unlock, upgrades | `gui/menu/ShopGUI`, `DroneGUI` | M09 |
| Per-drone GUIs (main, ammo, whitelist) and category GUIs | `resources/gui/**` | Rebuilt with the turret menu system in M09 |
| Built-in coins | `players.coins` column, `/bd coins` | Removed; costs use Vault money or items (M09) |
| Vault costs (follow, park, swap, buy) | `vault: true` in config | Vault only (M09) |
| PlaceholderAPI `%battledrones_...%` | `managers/PlaceholderManager` | `%ironroost_...%` (M09) |
| WorldGuard region exclusion | `support/WorldGuard` | Shared protection hook (M06) |
| Drone worlds, drone amount limit, world-change commands | `config.yml` | M07/M09 |
| SQLite / MySQL, one table per drone type | `data/Database` | New shared schema (M04) |
| Public API `DroneAPI`, `DroneRegistry`, events | `api/` | Not kept; Ironroost's own API (M09) |
| `/bd` admin commands message, actionbar, broadcast, sound, save, update | `commands/BattleDrones_Command` | Removed |
| bStats (id 8224) and update check | `BattleDrones.onEnable` | Removed for good |
| Prune of inactive players | `managers/DronePruneManager`, `/bd prune` | M09 |
