# Gun merge G00: baseline and API probes

Date: 2026-12-21. Branch `feature/guns`, started from `main` at `5f6aa1b` (Ironroost 0.10.0).

## Sources

| Source | Commit | Reachable | License |
|---|---|---|---|
| WeaponMechanics 4.3.1 | `f9d2c4296e6b8d252ca00657861a7784dbd538f7` (2026-05-29) | yes, cloned read-only outside the repository | MIT (DeeCaaD 2021, CJCrafter 2025) |
| MechanicsCore 4.3.1 | `efc4857baf903780251995f6adf2fe202f25ec90` (2026-05-28) | yes, cloned read-only outside the repository | MIT (same holders) |
| PacketEvents 2.15.1 (optional zoom, decision D3 in plan v1.1) | `51e4399739cdb7b91246b988ed71dcd7da76843d` (2026-12-12) | yes, GitHub; its Maven repository `repo.codemc.io` is blocked in the build environment | GPL-3.0 |

WeaponMechanics' `weaponmechanics-core` is 189 files, 25,301 lines. The file-by-file decisions are in
[gun-inventory.md](gun-inventory.md). Both MIT license texts are in `licenses/` and credited in `NOTICE`; both are
packed in the jar (`PackagingTest#theMitLicensesOfTheGunSourcesAreThere`).

PacketEvents 2.15.1 lists `V_26_4` (protocol 778) in its `ServerVersion`; 26.4.1 is not listed by name
(unverified whether it is the same protocol). Its abilities packet wrapper still has `setFOVModifier`, which the
optional zoom hook would use.

## Baseline

JDK 25 (OpenJDK 25, Ubuntu package), Maven 3.9.11, `paper-api 26.4.local-SNAPSHOT` from `build-support/build-deps.sh`
(Paper `b714792`), PlaceholderAPI 2.12.4-local.

`mvn -B clean verify` on `5f6aa1b`: **841 tests, 0 failures, 0 errors, 0 skipped**. The `-Pmysql` tests were not run
(no database in this environment; nothing in G00 touches storage).

After G00: 851 tests (841 + 9 in `gun/GunApiProbeTest` + 1 in `PackagingTest`), all passing.

After the G00 review: 858 tests (851 + 3 in `GunApiProbeTest`, 3 in `gun/GunInventoryDocTest`, 1 in `PackagingTest`),
all passing; with `-Pmysql` against MariaDB 10.11.14, 915 (858 + 57), all passing.

## API probes

| Risk | Question | Answer | Proof | Still open |
|---|---|---|---|---|
| R1 recoil | Can the view be turned relatively without NMS? | **Yes.** `Player#setRotation(Angle, Angle)` with `Angle.relative(...)`. The server calls vanilla `forceSetRotation` with relative flags, the same client-side relative rotation WeaponMechanics sends by NMS. `TeleportFlag.Relative` only has velocity flags now, so the teleport route does not work. | `gun/ViewRotation`, `GunApiProbeTest#recoilTurnsTheViewWithRelativeAngles` | Feel in game (real server, G04) |
| R2 zoom without packets | Can zoom be done with the Paper API only? | **Yes, but limited.** A `MULTIPLY_SCALAR_1` movement speed modifier `m` gives a field-of-view multiplier of `1 + m/2`, so the view can never get 2x narrower, and the player moves `1 + m` times as fast. With the cap at `m = -0.9` (10% speed left) the strongest zoom is about 1.8x. Bukkit's `setWalkSpeed` does not zoom (it changes the attribute and the abilities speed together). | `gun/ZoomMath`, `GunApiProbeTest#theAttributeWayIsCappedBelowTwoTimes` | Feel, sprinting (adds speed and widens the view), the player's "FOV effects" setting (scales the zoom down, 0% turns it off) |
| R2 zoom with PacketEvents | Does the WeaponMechanics formula give the asked zoom? | **Yes.** Walk speed `1 / (20/L - 10)` in the abilities packet gives exactly `1/L` for levels 1 to 10, with no slowdown. | `GunApiProbeTest#thePacketWayGivesExactlyTheAskedZoom` | Built and tested in G04 |
| R9 resource pack | Can items point at pack models, and can a pack be sent and its answer read? | **Yes.** `ItemMeta#setItemModel(NamespacedKey)`, `CustomModelDataComponent#setStrings`, `Player#setResourcePack(UUID, url, sha1, Component, force)` (a pack with its own id, next to other packs), `PlayerResourcePackStatusEvent#getID` and its statuses. The JDK's `com.sun.net.httpserver` is there for self-hosting. | `GunApiProbeTest#itemsCanCarryAModelForTheResourcePack`, `#aPackCanBeSentNextToOtherPacksAndItsAnswerRead`, `#theJdkCanServeThePackItself` | Pack format number for 26.4 (one third-party list says 104; unverified), whether `jdk.httpserver` is in the server's Java runtime, behaviour behind Velocity |

These probes only show the API is there and the maths is right; how it feels can only be judged on a real server
(Paper server jars cannot be downloaded in this environment).

## G00 review (2026-12-21)

Done by a separate session that did not write G00, from a fresh clone of `feature/guns` (`634da68`).

- **Baseline re-run.** `5f6aa1b`: `mvn -B clean verify` 841/0/0/0. `634da68`: 851/0/0/0, and `-Pmysql` against
  MariaDB 10.11.14: 908/0/0/0. Apart from `NOTICE`, the two license files and the three new `gun/` classes (used by
  nothing yet), the jar built from `634da68` has the same class files, byte for byte, as the one from `5f6aa1b`:
  0.10.0 behaviour is unchanged.
- **MIT notice.** Both `licenses/*-MIT.txt` files are identical to the upstream `LICENSE` files at the pinned commits,
  `NOTICE` names both copyright holders, and both texts are in the jar. Complete for what G00 adds.
- **Inventory.** The 189 WeaponMechanics rows match the upstream file list and line counts exactly. The MechanicsCore
  table left out several packages, among them `compatibility/HitBox` (482 lines, needed for head and body hits) and the
  equip events; it now lists every package (189 files, 23,385 lines). MechanicsCore's `StringPersistentType.java` is
  Apache-2.0, not MIT, and is flagged as never to be copied. `gun/GunInventoryDocTest` keeps the document adding up.
- **R1.** Paper's `CraftEntity#setRotation(Angle, Angle)` calls `forceSetRotation(yaw, relative, pitch, relative)` after
  `Location.normalizeYaw/normalizePitch` (harmless for small recoil steps). WeaponMechanics' NMS code negates pitch;
  `ViewRotation` does the same. Signs agree.
- **R2.** The 1.8x figure is right for the planned attribute-only zoom: with the abilities walk speed at its normal 0.1,
  the multiplier is `1 + m/2` and the attribute can't go below 0, so 2x is the hard limit (standing still) and the -0.9
  cap gives 1.82x. It is not a limit of the Paper API, though: `Player#setWalkSpeed` changes the abilities walk speed
  (and the attribute base) and accepts negative values, so setting it to twice WeaponMechanics' packet value and adding
  an `ADD_NUMBER` modifier back to normal speed gives the packet zoom with no slowdown for levels 1 to 5/3 and 2.5 to
  10 (`ZoomMath#walkSpeedForLevel`, `GunApiProbeTest#theWalkSpeedWayGivesThePacketZoomWithoutSlowingDown`). This is
  worked out from the client's formula and **not tested on a client**. The walk speed is saved with the player and
  other plugins (speed commands) change it too, so G04 has to test it on a real server and decide whether to offer it.
- **PacketEvents.** Nothing in G00 names PacketEvents and `plugin.yml` doesn't list it, so the plugin loads without it.
  `PackagingTest#packetEventsStaysOptional` now enforces that only `hooks/PacketEventsZoom.java` may name its classes and
  that `plugin.yml` never makes it a hard dependency or a library.

