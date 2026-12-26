# Release checklist (0.11.0)

The checklist before a release, filled in for Ironroost-Arsenal 0.11.0 on 2026-12-21 (gun plan G08d) and updated on
2026-12-22 after the audit fixes. The 0.10.0 checklist is
in the history of this file (`git log docs/release-checklist.md`).
`[x]` is done and checked, `[~]` is done in part (what is missing is written next to it), `[ ]` is not done.

- [x] **Version.** `pom.xml` is `0.11.0`; `plugin.yml` takes it from `${project.version}`;
  `ReleaseChecksTest#theVersionIsFilledIn` accepts only `x.y.z` again (the `-SNAPSHOT` allowance of the gun work is
  gone). Both READMEs say 0.11.0 in the title and the install step.
- [ ] **Clean build.** To be run again for the release: `mvn -B clean verify` with JDK 25, and once with `-Pmysql` against a
  real MariaDB. The last full record (1,521 tests, and 1,584 with MariaDB 10.11.14, all passing) is from before the large
  turrets, bays, shop, shared ammo, attack modes and wear; the automated suite has 1,796 tests now.
- [x] **The jar.** `Ironroost-Arsenal-0.11.0.jar` (1,683,877 bytes, 907 entries) has one `plugin.yml` (version `0.11.0`, main
  `tw.sunlittown.ironroost.IronroostPlugin`, softdepend Vault, Towny, WorldGuard, Lands, GriefPrevention,
  PlaceholderAPI, packetevents; loadbefore HuskSync), only `tw/sunlittown/**` classes, and the bundled files
  (`config.yml`, `ammo.yml`, `menus.yml`, `gun-hitboxes.yml`, `lang/`, `weapons/`, `turrets/`, `drones/`, 17 entries
  under `guns/`, 81 under `resourcepack/`), `LICENSE`, `NOTICE`, `licenses/WeaponMechanics-MIT.txt` and
  `licenses/MechanicsCore-MIT.txt`. No Kotlin, no server internals (`net/minecraft`, `craftbukkit`), no PacketEvents
  classes (only Ironroost-Arsenal's own `hooks/PacketEventsZoom`, used after checking the plugin is there), no Paper API,
  PlaceholderAPI, database drivers, test classes or stand-ins.
- [x] **Resource pack credits.** Every file of the pack is listed in `resourcepack/CREDITS.md` (`AssetCreditsTest`).
- [x] **The resource pack.** `Ironroost-Arsenal-pack-0.11.0.zip` is the zip the plugin builds with the default settings
  (written by `ScopeAndPackEdgeCasesTest` with `-Dironroost.dumpPack`; built again after the audit
  fixes, same bytes): 89 files, 37 state models (`*_aim`, `*_empty`,
  `*_reload`, `*_sprint`), SHA-1 `0e595227e4ea68dccd59f05b6869ac68e6ccbb56`, the same bytes as the last pack the gun
  work exported.
- [~] **Every acceptance case has a result.** `docs/acceptance-guns.md` maps V01 to V16 to tests. Not verified (they
  need a real server): TPS with many bullets in the air (V11), magazines across servers with HuskSync (V12), Velocity
  with two backends (V16), and the real WorldGuard, Towny, economy and PacketEvents plugins (stand-ins only). Steps:
  `docs/real-server-test-g08.md`.
- [x] **README.** Both READMEs cover the gun chapter (weapons, controls, dual wielding, six shared ammo kinds,
  infinite ammo box, ammo bar, wear and repair price share, shop, resource pack with automatic unit/gun sounds,
  `state-models`, scopes, things to know), turret facing and sweep, drone attack modes (`auto` / `peacekeeping` /
  `guard`), live stat descriptions, the new prefix and colours, the WeaponMechanics link and differences, commands,
  permissions, placeholders and `config.yml`. Developer content is in `CONTRIBUTING.md`.
- [x] **Release notes.** `docs/release-notes/0.11.0.md`: the changes written out, English on top, Traditional Chinese
  below, including the fresh-install note.
- [~] **Tag and GitHub release.** `main` is fast-forwarded to the release commit. The tag `v0.11.0` and the GitHub
  release with the jar and the pack are left to the repository owner if this environment can't create them.

Before putting 0.11.0 on the live servers (which the server owner decides on): run `docs/real-server-test-g08.md` on a
test server. Note that 0.11.0 is meant to be installed with fresh data (old ammo kinds and stored ammo are not
converted; back up and delete `plugins/Ironroost-Arsenal/` before starting).
