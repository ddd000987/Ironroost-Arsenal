# Ironroost 0.10.0 acceptance report

This is the report the merge plan asks for at release (plan section 10, "acceptance matrix"). It lists every required
case, the automated tests that cover it, and what still has to be seen on a real server. "Real server" means a Paper
26.4 server with real players; everything else ran on the simulated server (`testkit/FakePlatform`) with a fixed clock
and fixed random numbers, and, for the storage cases, against real databases.

## Builds and test runs for 0.10.0

| Run | Result |
| --- | --- |
| `mvn -B clean verify` (JDK 25, Paper API 26.4 built from Paper `b714792`, PlaceholderAPI 2.12.4 `27ec162`) | exit 0, 841 tests, 0 failures, 0 errors, 0 skipped |
| `mvn -B -Pmysql test` against MariaDB 10.11.14 | exit 0, 898 tests, 0 failures, 0 errors, 0 skipped |
| `mvn -B -Pmysql test` against MySQL 8.0.46 | exit 0, 898 tests, 0 failures, 0 errors, 0 skipped |
| Real Paper 26.4 server | 0.7.0 started and ran on the owner's test server (`/ir status` shown in [images/status.png](images/status.png)). 0.8.0, 0.9.0 and 0.10.0 have not been started on a real server yet |

No test was removed or weakened to get these results. The 57 tests that need a database run only with `-Pmysql`; the
other 841 run in every build.

## Required cases (plan 10.1)

| ID | Case | Covered by | Real server |
| --- | --- | --- | --- |
| A01 | Ammo split between a turret and a drone, withdraw, restart | `AmmoTest`, `drone/DroneTest` | to do (step 2 of `docs/real-server-test-m07.md`) |
| A02 | Capacity and partial loading | `AmmoTest` | |
| A03 | A volley cut to what can be paid, misses paid for | `ActionCostTest` | |
| A04 | Infinite ammo on and off | `ActionCostTest` | |
| A05 | Mixed sources, `_free`, full inventory, fast clicks, two players at once | `AmmoTest`, `ammo/AmmoLedgerContractTest` | |
| A06 | Unknown kinds, wrong PDC, renamed items, overflow, repeated loading | `AmmoCatalogTest`, `AmmoMatcherTest`, `AmmoTest` | |
| T01 | Visible target chosen, bounded search past blocked ones | `TargetingTest` | |
| T02 | Aiming by hand at protected players, out of range | `LockTest` | |
| T03 | A lock lost when the target becomes a friend, changes world, dies, hides, enters a protected area | `LockTest` | |
| T04 | Healing order | `drone/DroneWeaponsTest` | |
| T05 | Fire rate with a fixed clock, no extra shots after a reload or lag | `TickerTest`, `drone/DroneTest` | |
| T06 | Trusted list, target rules of other plugins, failed region lookups | `RulesTest`, `ApiActionsTest` | |
| H01 | Wear, hit intervals, one death | `drone/DroneTest` | |
| H02 | Cancelled damage has no side effects, no double armor, kill credit | `FightTest`, `combat/DamageWatchTest` | **to do**: needs a real listener cancelling damage, real armor and shields |
| H03 | Splash next to protected players, block breaking and fire switches | `NewAttacksTest`, `drone/DroneWeaponsTest` | **to do** with WorldGuard |
| H04 | A volley failing halfway pays only for what it fired | `ActionCostTest.aVolleyThatFailsHalfWayPaysForWhatItFired`, `drone/DroneTest.h04AVolleyThatThrowsHalfway...` | |
| D01 | A drone switching or leaving mid-volley; teleport cancelled and done | `drone/DroneTest` | |
| D02 | Both hands, quick switches, two summons in one tick | `drone/DroneTest.summoningChecksEverything...`, `drone/DronePlayerFeaturesTest` (hotkey) | **to do**: real input timing |
| D03 | Shield cooldown 159/160 ticks; teleport costs | `drone/DroneWeaponsTest` | |
| P01 | Placing or breaking cancelled by another plugin; chunk unloaded; block gone | `ListenerTest`, `TickerTest`, `turret/TurretAdapterTest`, `combat/BlockGoneTest` | |
| P02 | Shortcuts, items, placeholders, menu access, dragging, stale menus after a permission change | `command/*`, `DroneCommandsAndMenusTest`, `PlaceholderTest`, `ListenerTest`, `drone/DroneFeatureEdgeCasesTest` | **to do**: real menus, PlaceholderAPI, command registration |
| P03 | Paying with items and money: missing money, refused payment, failure after paying, failed refund, no Vault | `MoneyUpgradeTest`, `UpgradeTest`, `drone/DronePlayerFeaturesTest` | **to do** with a real economy plugin |
| S01 | Older revisions never overwrite newer ones, deleted units stay deleted, fast rejoin | `RepositoryContractTest`, `StaleWriteTest`, `drone/DroneTest.aReadThatFinishesAfterARejoinIsThrownAway` | |
| S02 | SQLite and MySQL: failing writes, stop, restart, broken files, failing queries | `RepositoryContractTest`, `StaleWriteTest`, `WriteSpoolTest` (SQLite and MySQL) | |

The asset conservation rule (start + loaded + given − used − withdrawn − stated losses = end, per source) is checked in
`AmmoTest`, `ammo/AmmoLedgerContractTest` and `ActionCostTest`. `drone/AmmoConservationSequenceTest` (plan 10.1, last
paragraph) runs 30 random sequences of 100 steps each with one player, one turret and one drone sharing one ammo kind:
putting in, taking out, firing, restarting the server, leaving and rejoining, and picking up a turret. After every step
it counts the rounds the player owns (inventory, items handed over or dropped, the turret and the drone): only firing
lowers the count (by at least one round per hit) and picking up a turret loses at most the part of an item it held.
A failure prints the seed and every step. Before 0.10.0 it was also run with 240 seeds of 150 steps: no failure.

## Several servers (plan 10.3)

Run with two or three Ironroost copies sharing one real database (MariaDB 10.11.14 and MySQL 8.0.46), each with its
own simulated server.

| ID | Case | Covered by |
| --- | --- | --- |
| X01 | Changing servers with a drone out | `LeaseTest`, `MysqlNetworkTest`, `MysqlDroneNetworkTest` |
| X02 | The old server saving late | `LeaseTest`, `MysqlNetworkTest.aPlayerMovingToAnotherServerWaitsForTheOldOneToSave` |
| X03 | A server killed while a player is on it | `LeaseTest`, `MysqlDroneNetworkTest` |
| X04 | Two writes of one unit at once | `StaleWriteTest`, `RepositoryContractTest` (revision checks), `UnitPortContractTest` |
| X05 | Different weapon or unit files on two servers | `ServerIdentityTest`, `MysqlNetworkTest.serversWithDifferentWeaponFilesAreTold` |
| X06 | Drones switched off on one server | `drone/DroneTest` (`drones.enabled: false`) |
| X07 | Listing another server's turrets | `MysqlNetworkTest`, `StorageCommandTest` |
| X08 | The database gone for a while | `LeaseTest`, `StaleWriteTest`, `WriteSpoolTest` (no dedicated 30-second outage test) |
| X09 | A clean server with no optional plugins | `StorageCommandTest`; seen on the owner's test server with 0.7.0 |
| X10 | Moving from SQLite to MySQL | `MigrateStorageTest` |
| new in 0.10.0 | A crashed server restarted at once with the same `server-id` | `ServerIdentityTest`, `MysqlNetworkTest.aServerRestartedRightAfterACrashStartsOnceItsOldRowRunsOut`, `.oneServerIdCantBeUsedByTwoRunningServers` |

None of X01 to X10 has been run on two real Paper servers behind a proxy yet.

## Real server and load (plan 10.2 and 10.4)

- The first playable scenario (plan 10.2) is written out as `docs/real-server-test-m07.md`; the owner started 0.7.0 on
  a test server, but the full script (two players, ammo counts, restart, second server) has not been recorded.
- `docs/real-server-test-m08.md` (the nine other drones) and `docs/real-server-test-m09.md` (shop, levels, menus,
  Vault, PlaceholderAPI, shortcuts) are still to do.
- The four rounds with optional plugins (bare Paper, Vault with an economy, Towny with WorldGuard, everything with
  PlaceholderAPI) and the 50-switch round on two servers have not been run.
- No load test has been run (no MSPT figures). The homing missile drone checks its target every tick and is the first
  thing to measure on a large server.

## Optional plugins

| Plugin | Missing | Present |
| --- | --- | --- |
| Vault + economy | tested (money prices refused, never free) | stand-in only (`FakeWallet`) |
| Towny | tested | stand-in of its API (reflection) |
| WorldGuard | tested | stand-in of its API (reflection) |
| Lands | tested | stand-in of its API, written from Lands' source (`67ec144`) |
| GriefPrevention | tested | stand-in of its API, written from GriefPrevention's source (`dfb0003`) |
| PlaceholderAPI | tested (the expansion class is never loaded) | compiled against PlaceholderAPI 2.12.4; the expansion tested directly |

Every "present" column is marked unverified in the guide's known limits until it runs on a server with the plugin.
