# Ironroost audiovisual progress

**Status**  P00-A through P19 implemented. P20 automated checks are recorded below. Live client acceptance and load measurements are pending. See the [roadmap](visual-roadmap.md) and [acceptance guide](visual-guidelines.md).

## Implementation

| Phase | Result |
| --- | --- |
| P00-A / B | Audited optional-pack behavior. Added status, manual install, failure, discard, reconnect and unrelated pack tests. Release test cores before Windows JUnit temp cleanup. |
| P01 | Extracted PackSoundRouter. Missing and empty pack lists select the vanilla route. Kept the existing both and per-player gun modes. |
| P02 / P03 | Nine distinct mono firing clips with pitch variation for pistol, revolver, SMG, rifle, LMG, shotgun, marksman rifle, sniper and rocket launcher. |
| P04 | Magazine, dry-fire and mechanical cues. Equip is private to confirmed users switching hotbar slots. Open and close enhancements apply to configured bundled actions without explicit pack overrides. |
| P05 / P06 | Added 13 unit weapon events, three private feedback events and a per-session manual declaration. Confirmed hits coalesce per attacker and tick, prioritizing kill, then headshot, then hit. `guns.hit-sounds: false` in config.yml switches the feedback off. Unit file lookup is indexed on each catalog load. |
| P07–P10 | Four original turret heads, idle scanning, recoil that returns within a few ticks of each shot, low-health smoke and destruction sparks. Retains the block base and existing turn configuration. |
| P11–P16 | Ten drone designs with custom model data. Each bundled head uses one non-persistent ItemDisplay following the invisible hitbox stand. The textured skull is the fallback, shown at the size, height and direction it has as a helmet; the models undo that scale in their own `fixed` transform. Failed display creation restores the helmet. Banking, idle motion, damage smoke and destruction sparks reuse existing updates. |
| P17 | Nine handheld meshes gained muzzle, grip, stock, optic or body details. All 16 handheld base models and 37 pose models remain packaged. |
| P18 / P19 | Bounded muzzle flash and brass dust, sparse automatic tracer accents, surface material particles, compact explosion accents. Flying rounds emit block effects on final contact. |
| P20 | Optional-pack selectors, OGG headers, model references, credits, ZIP generation, lifecycle tests, sound routes and Windows cleanup checked. Live checks below remain open. |

## Operator notes

Use the default custom-model-data setting. The opt-in item-model mode preserves its existing promise to leave vanilla definitions alone, so the unit skins remain vanilla there. Equipment and combat rules are shared. No client mod is needed.

With `delivery: none` and the default `sounds: both`, both gun sounds and the 13 bundled turret/drone weapons' shoot,
hit and blast sounds from the resource pack work automatically without any player command (players without the pack
hear rare vanilla fallback sounds, which the pack silences for players who have it; custom sound overrides are left
untouched). For merged server packs with `delivery: none`, set `guns.resource-pack.assume-loaded: true` so Ironroost
treats everyone as having the pack (live ammo bars, private equip/hit cues, and pack sounds under `sounds: per-player`).
`/ir gun pack manual on|off` remains available per session for individual players on `delivery: none` servers who want
private equip and hit cues without `assume-loaded`. For hosted optional delivery prefer `per-player` with `required: false`.

The both mode mute file still affects rare vanilla events globally. An owner override sharing a muted fallback event with a packed gun may be silent on packed clients. A non-muted fallback paired with a pack sound can double up. Use per-player routing for custom sound sets. Keep existing resource pack overrides in mind when checking a deployed server.

## Verification

- P00-B initially had 30 Windows cleanup errors. Stopping the test cores before JUnit cleanup fixed them. The original three classes passed all 38 tests. P01 passed 53 tests across four classes.
- The final focused run passed 152 tests with normal JUnit cleanup and the Windows checkout line endings. This includes the new visual and audio coverage, release pack export and API isolation checks.
- The test machine lacked the three locally built dependencies pinned in pom.xml. An isolated Maven 3.9.12 build used JDK 26 targeting release 25, Paper API 26.4.build.57-alpha, PlaceholderAPI 2.12.3 and PacketEvents Spigot 2.15.2-SNAPSHOT-b984. The project POM is unchanged. The test build uses an alternate Maven descriptor.
- The full Windows suite initially failed on CRLF-sensitive fixture edits. The full verification copy has LF text resources and uses JUnit temp retention to avoid Windows file locks in legacy tests. Test assertions remain active. The final Maven package run passed 1,587 tests with zero failures, errors or skips. The opt-in MySQL profile was not run.
- Follow-up fixes after those runs: the fallback skull was too small and faced backwards, some model faces overlapped and could flicker, turret recoil waited for the once-a-second upkeep, and generate.py wrote CRLF on Windows. `.gitattributes` now keeps text files LF, so the CRLF failures above no longer happen. The suite then passed all 1,590 tests (MySQL profile not run) with the unchanged pom.xml, Paper API 26.4.build.57-alpha and the two plugin JARs above in place of the pinned local builds.
- Model pass after that, checked with offline renders of the game's own display transforms, not in the game: turrets stand on a separate base display that only turns sideways; guns are held by their grip and point forward in third person; left hand poses are no longer mirrored twice; inventory icons are fitted to their slot; aiming centers the sights below the crosshair; drones have marks underneath and behind, animated rotors, and shots that are seen to leave their front. Hits and lines of sight still start at the drone's eyes. The LMG bipod and the sniper stock are joined up, and the stim's dose shows.
- The hashes below are from before the follow-up fixes. The generated ZIP contains 138 entries, 66 audio events and 16 mono 48 kHz Vorbis files. All five vanilla selector fallbacks compare equal to the item definitions from a local vanilla 26.4.1 installation. All 120 indexed files matched the JAR byte for byte. No Paper, PlaceholderAPI or PacketEvents classes were bundled. The test JAR SHA-256 is `f6f7bf488571b1c34c4c93c2a82cdc38ec69ec493c7d90364dc048710bc3d281`. The release pack SHA-1 is `959db25d8860263b34532dacae6326c982296a39`.
- Regenerate models using `python build-support/gun-assets/generate.py src/main/resources/resourcepack` and `python build-support/gun-assets/units.py` from the project root. Sources and credits are in the resource pack. The Vorbis files are the mastered audio assets.

## Remaining live acceptance

Use two unmodified clients on an isolated server. One loads the current pack and the other declines. Check turret muzzle alignment, drone scale and yaw, texture loading from a cold cache, view distances, removal on chunk unload and rapid world changes, firearm poses and acoustic balance under sustained fire. Repeat with manual delivery. Measure tick time, particle density and display counts in the same busy scene before and after. Rebuild with pinned local dependencies before publishing a release.
