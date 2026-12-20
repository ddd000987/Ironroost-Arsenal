# Release checklist (1.0.0)

The merge plan's checklist before a release (plan section 11.1), filled in for Ironroost 1.0.0 on 2026-12-20.
`[x]` is done and checked, `[~]` is done in part (what is missing is written next to it), `[ ]` is not done.

- [x] **Clean build.** `mvn -B clean verify`: exit 0, 811 tests, 0 failures, 0 errors, 0 skipped. With `-Pmysql`:
  868 tests, all passing, against MariaDB 10.11.14 and against MySQL 8.0.46. No case could not be run. No original
  test was lost: the 296 SunlitTurrets tests and 22 BattleDrones tests of the baseline are kept or mapped one by one
  (`docs/merge-inventory.md`).
- [x] **The jar.** `Ironroost-1.0.0.jar` (1,143,830 bytes, 593 entries) has one `plugin.yml` (version `1.0.0`, main
  `tw.sunlittown.ironroost.IronroostPlugin`, the only class extending `JavaPlugin`), softdepend Vault, Towny,
  WorldGuard, Lands, GriefPrevention, PlaceholderAPI (every plugin the code looks for), and only `tw/sunlittown/**`
  classes plus the bundled files (`config.yml`, `ammo.yml`, `menus.yml`, `lang/en_us.yml`, `lang/zh_tw.yml`,
  13 `weapons/`, 6 `turrets/`, 10 `drones/`), `LICENSE` and `NOTICE`. No Paper API, PlaceholderAPI, database drivers,
  compile stand-ins, test classes, credentials or bStats.
- [~] **Every unit has a result.** All 4 turret attacks and 10 drone types have automated tests (`docs/acceptance-report.md`).
  The first playable scenario was started on a clean real server with 0.7.0 only; it has not been run with two MySQL
  servers on real Paper servers, and X01 to X10 ran with plugin copies on simulated servers sharing real databases.
- [~] **Optional plugins missing and present.** Every one was tested missing; present only against stand-ins of their
  APIs. The README's known limits mark each hook as unverified on a real server.
- [x] **Protection, aiming by hand, friends, thorns, cancelled side effects, ammo and wear** cases pass on the simulated
  server (T02, T03, T06, H01 to H04, A01 to A06). Thorns and real cancellation on a real server: still to see (H02).
- [x] **README.** Supported versions, single-server and multi-server setup, permissions (with a BattleDrones permission
  table), commands, optional plugins, license and original authors, in English and Traditional Chinese.
- [x] **Visible differences for owners coming from BattleDrones** are in the README ("Coming from SunlitTurrets or
  BattleDrones"): the seven abilities really use ammo, wear works as written, range and protection are checked for
  every shot, coins are replaced by Vault, old items and permissions no longer work.

Before putting 1.0.0 on the live servers (plan 11.2, which the server owner decides on): run
`docs/real-server-test-m07.md`, `-m08.md` and `-m09.md` on a test server, then one test server pair sharing MySQL.
