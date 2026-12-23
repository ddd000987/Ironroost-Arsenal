# Art direction and vanilla compatibility

Target two unmodified clients on the same Paper 26.4 server. Joining and playing must work when the optional pack is declined. Use regular resource pack assets and server effects. Preserve range, hitboxes, cooldowns, damage, target logic and warnings for both players.

## Visual language

Build chunky silhouettes with dark iron #333B44, worn edges #929FA7 and one accent per role. Keep bright pixels near the working end. A viewer should recognize the source, direction and outcome with audio muted. Pair color with shape or motion. These are design targets, not current game behavior.

| Role | Vanilla cue | Pack silhouette and accent |
| --- | --- | --- |
| Rapid-fire / machine gun | Crossbow turret or existing drone head, short spaced trail | Twin barrels or vented chin gun, brass #EDB654 |
| Siege / mortar | Dispenser or head, arcing shell and impact puff | Short heavy tube or raised cup, orange #EF783C |
| Rocket / homing | Head, smoke trail, separate lock warning for homing | Two pods or four cells with sensor, amber #FFAE48 |
| Laser / lightning | Straight line or branching sparks | Single lens in red #F35E56 or twin coils in cyan #52CDF7 |
| Flame | Short widening cone | Paired tanks and stub nozzle, ember #FF7544 |
| Healing | Golden apple or head, pulses converging on recipient | White casing with green cross #67DA92 |
| Slowness | Blue ice, low spreading frost | Split crystal jaws, ice #9CDEFF |
| Shield | Head, sparse boundary ring | Hexagonal frame, blue #5598FF |
| Teleport | Head, paired departure and arrival puffs | Open fork around violet core #B989FF |

Use one coherent body first. Preserve the turret block and existing drone helmet fallback. Prototype custom model data on a normal base item and check ordinary items of the same material. A shared entity must render safely to every observer regardless of its owner's pack status. Reject missing textures, detached vanilla items and helpers visible as clutter. Keep the aim pivot stable. Check head skin availability with an empty client cache.

## Audio

Give the rifle a sharp attack, the SMG a shorter tail and the LMG a low mechanical clack. Check bursts at configured cadence. Keep critical cues available through vanilla sound and visible feedback. Prefer one positional mono OGG per variation. Record provenance in resourcepack/CREDITS.md and update the pack index for bundled assets. Verify the generated ZIP and existing overrides.

## Paired-client acceptance

1. Use a test server with optional delivery. A loads the pack, B declines. Swap shooter and observer. Fire a rifle, place a rapid-fire turret and summon a machine gun drone. Repeat near and far.
2. Check inventory, held item, world appearance and muzzle alignment. Watch idle, aiming, firing, reload and removal. Compare action timing and hit results. Repeat with particles reduced and sound off. Keep essential warnings legible in both languages.
3. Count audible events on each client. Check an ordinary world interaction using the fallback sound. Flag duplicate shots, silence or unrelated muted sounds.
4. Repeat during loading, failed download, discard, reconnect and pack replacement. Check manual installation separately with automatic delivery off. Record the actual delivery and sound modes, client builds, pack hash, screenshots and observed failures.
5. Repeat in a busy scene. Measure display and particle counts and server tick time against the same scene before changes. Reduce cosmetic detail first. Record live checks as pending until observed.
