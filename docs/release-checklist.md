# Release checklist (1.1.0)

The checklist before a release, filled in for Ironroost 1.1.0 on 2026-12-21 (gun plan G08d) and updated on
2026-12-22 after the audit fixes. The 1.0.0 checklist is
in the history of this file (`git log docs/release-checklist.md`).
`[x]` is done and checked, `[~]` is done in part (what is missing is written next to it), `[ ]` is not done.

- [x] **Version.** `pom.xml` is `1.1.0`; `plugin.yml` takes it from `${project.version}`;
  `ReleaseChecksTest#theVersionIsFilledIn` accepts only `x.y.z` again (the `-SNAPSHOT` allowance of the gun work is
  gone). Both READMEs say 1.1.0 in the title and the install step.
- [x] **Clean build.** `mvn -B clean verify` with JDK 25: exit 0, 1,521 tests, 0 failures, 0 errors, 0 skipped. With
  `-Pmysql` against MariaDB 10.11.14: 1,584 tests, all passing. MySQL 8 was not run for this release (it was for 1.0.0;
  guns keep nothing in the database).
- [x] **The jar.** `Ironroost-1.1.0.jar` (1,683,877 bytes, 907 entries) has one `plugin.yml` (version `1.1.0`, main
  `tw.sunlittown.ironroost.IronroostPlugin`, softdepend Vault, Towny, WorldGuard, Lands, GriefPrevention,
  PlaceholderAPI, packetevents; loadbefore HuskSync), only `tw/sunlittown/**` classes, and the bundled files
  (`config.yml`, `ammo.yml`, `menus.yml`, `gun-hitboxes.yml`, `lang/`, `weapons/`, `turrets/`, `drones/`, 17 entries
  under `guns/`, 81 under `resourcepack/`), `LICENSE`, `NOTICE`, `licenses/WeaponMechanics-MIT.txt` and
  `licenses/MechanicsCore-MIT.txt`. No Kotlin, no server internals (`net/minecraft`, `craftbukkit`), no PacketEvents
  classes (only Ironroost's own `hooks/PacketEventsZoom`, used after checking the plugin is there), no Paper API,
  PlaceholderAPI, database drivers, test classes or stand-ins.
- [x] **Resource pack credits.** Every file of the pack is listed in `resourcepack/CREDITS.md` (`AssetCreditsTest`).
- [x] **The resource pack.** `Ironroost-pack-1.1.0.zip` is the zip the plugin builds with the default settings
  (written by `G04ReviewTest` with `-Dironroost.dumpPack`; built again after the audit
  fixes, same bytes): 89 files, 37 state models (`*_aim`, `*_empty`,
  `*_reload`, `*_sprint`), SHA-1 `0e595227e4ea68dccd59f05b6869ac68e6ccbb56`, the same bytes as the last pack the gun
  work exported.
- [~] **Every acceptance case has a result.** `docs/acceptance-1.1.md` maps V01 to V16 to tests. Not verified (they
  need a real server): TPS with many bullets in the air (V11), magazines across servers with HuskSync (V12), Velocity
  with two backends (V16), and the real WorldGuard, Towny, economy and PacketEvents plugins (stand-ins only). Steps:
  `docs/real-server-test-g08.md`.
- [x] **README.** Both READMEs have the gun chapter (weapons, controls, dual wielding, ammo and shop, the resource pack
  that players install themselves, `state-models` and why it is off, scopes, things to know), the WeaponMechanics link
  and differences, commands, permissions, placeholders and the `guns` section of `config.yml`. Developer content is in
  `CONTRIBUTING.md`.
- [x] **Release notes.** `docs/release-notes/1.1.0.md`: the changes written out, English on top, Traditional Chinese
  below.
- [~] **Tag and GitHub release.** `main` is fast-forwarded to the release commit. The tag `v1.1.0` and the GitHub
  release with the jar and the pack are left to the repository owner if this environment can't create them.

Before putting 1.1.0 on the live servers (which the server owner decides on): run `docs/real-server-test-g08.md` on a
test server. Going back is replacing the jar with 1.0.0; gun items then become plain items and work again with 1.1.0.
