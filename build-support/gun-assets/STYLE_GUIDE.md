# Making a bundled resource pack style

What the plugin and the game need from a style. How it looks, sounds and reads is up to whoever makes it.

The style in the making is `vanilla`. It is already listed in `src/main/resources/pack-styles.yml`; it appears in the game
as soon as `src/main/resources/resourcepack-vanilla/index.txt` exists. **No Java file has to change.** Leave everything
outside that folder alone, except its generator under `build-support/gun-assets/` and its palette in `menus.py`.

## The look of units and sounds

Players with and without the pack play together, so a style changes only how things look and sound: never range, hitboxes,
timing, damage or a warning. Someone who sees and hears the game's own items must be able to tell the same things.

- Chunky silhouettes, bright pixels near the working end, and one accent colour for each role. Never tell roles apart by
  colour alone: shape or motion too. With the sound off, it should still be clear who fires, where to and what it does.
- `modern` is dark iron `#333B44` with worn edges `#929FA7`. Accents: machine gun and rapid fire brass `#EDB654`, siege and
  mortar orange `#EF783C`, missiles amber `#FFAE48`, laser red `#F35E56`, healing green `#67DA92`, freezing ice `#9CDEFF`,
  shield blue `#5598FF`.
- Small guns sound sharp and short, big ones low and mechanical. One mono Ogg file for each variation; check automatic fire at
  the gun's real rate.

## Files

`src/main/resources/resourcepack/` (the `modern` style) is the template: same folders, same file names.

| Path below `resourcepack-vanilla/` | What it is |
| --- | --- |
| `index.txt` | Every file of the folder except itself, one path per line |
| `CREDITS.md` | A row for every file: the path in backquotes and where it comes from. Menu rows are added by `menus.py` |
| `pack.png` | The pack's picture |
| `assets/minecraft/items/*.json` | Which model a marked item shows. Copy these eight files from `modern`; keep every mark (`when`) and every `fallback` |
| `assets/ironroost/items/**` | The same for drones, ammo, the controller and the turret items. Copy them |
| `assets/ironroost/models/item/gun/` | 11 guns, each with `_aim`, `_empty`, `_raised`, `_reload` and `_sprint`, and 5 thrown or used items |
| `assets/ironroost/models/item/turret/` | The 7 placed turrets, in parts (see below) |
| `assets/ironroost/models/item/projectile/` | The seven projectiles that can be seen flying, and empty cases (see below) |
| `assets/ironroost/models/item/drone/` | 7 drones and their broken variants |
| `assets/ironroost_gear/models/item/` | Inventory looks: 10 ammo items, the voucher (flat), 7 turrets, the controller |
| `assets/ironroost/sounds.json`, `sounds/*.ogg` | The same events as `modern`. Files are mono Ogg Vorbis; a sound may also be `"type": "event"` with a `minecraft:` event |
| `assets/ironroost/lang/en_us.json`, `zh_tw.json` | Names and lore, the same keys in both files as in `modern`, no `<tags>`. A section sign code may switch colour |
| `assets/*/textures/**` | Own textures. Not needed for a model that only uses the game's |

Icons and page backgrounds of the menus come from `python -B build-support/gun-assets/menus.py`; run it last, when
`index.txt`, `CREDITS.md` (with at least one row) and both language files exist. The style's colours are the
`resourcepack-vanilla` entry of `STYLES`; its drawing code may get a branch for `vanilla`. Backgrounds keep their size, and
stay light behind the title and "Inventory", which the game writes in dark grey.

## Textures

- A model may use the game's own textures (`minecraft:block/dispenser_front`, `minecraft:item/arrow`). Name them only; never
  copy a file of the game into the pack.
- **One model uses either `block/` or `item/` textures, never both.** The game refuses a mixed model. This counts for own
  textures too: `ironroost:item/...` can't go with `minecraft:block/...`. Own textures that must go with the game's blocks
  belong in `assets/ironroost/textures/block/`. A `parent`'s textures and the `particle` texture count as well.
- An animated texture of the game stays animated.

## Models

- `elements` stay within -16 to 32 on every axis.
- `_aim`, `_empty`, `_raised`, `_reload`, `_sprint` are the same gun with other `display` values: `parent` is the plain gun.
  Start from `modern`'s values, which fit how the game holds a spear, the guns' base item (`_raised`: a loaded crossbow; the guided launcher hangs from a lowered arm until it is aimed); `hold.py` puts the grip in the fist. In `_aim` the sight must be in the
  middle of the screen, and nothing may cover it.
- Guns point to -Z (north).

## Placed turrets

The plugin moves these parts; the style only decides their shape. All coordinates are model units (16 = one block).

| Model | Moves |
| --- | --- |
| `<turret>` | The head. Turns and tilts about 8, 8, 8 towards the target, which is at -Z |
| `<turret>_base` | Turns with the head, never tilts |
| `<turret>_shell` | Stands still, facing whoever placed the turret |
| `rivet` | The single barrel is part of the head. Its head uses the crossbow selector, its base and shell use blue ice |
| `rapid_left`, `rapid_right` | Turn and tilt with the head. They slide back 0.2 blocks one after the other, one shot each |
| `machine_gun_rotor` | Turns and tilts with the head. **While firing it always spins** about the line x = 8, y = 8 (the Z axis); nothing else of this turret moves. A shape without a round part looks wrong |
| `anti_air_rotor` | As `machine_gun_rotor`, for the gun in the middle |
| `anti_air_radar` | Turns and tilts with the head and always spins about the line x = 8, z = 8 (the Y axis). All of it is between y = 17 and y = 21.5 and at most 7.5 units from that line |
| `anti_air_missile_1` to `_4` | Turn and tilt with the head: left upper, right upper, left lower, right lower. One that is fired is gone at once; a new one slides in from 8 units further back. `anti_air` itself shows empty tubes, open at both ends, whose middles are x = 8 ± 9.2, y = 9.2 and 13.2 and whose front ends are near z = 2.7 |

- The point 8, 8, 8 of head, base and barrels is 1.65 blocks above the ground. In `_shell` the ground is at y = -6.4, and its
  point 8, 8, 8 is 0.9 blocks above the ground.
- `_shell` covers the turret's block completely, also seen diagonally: at least one element, and one turned by 45 degrees about
  Y, wider than 16.2 and higher than the block. It stands on the ground (lowest point y = -6.4).
- Copy `display.fixed` of `_base` and `_shell` from `modern` unchanged. The plugin counts on it.
- `<turret>`, the barrels and the rotor have no `display` for the world; what they set for `gui` is not used there.
- The machine-gun drone is made of three models. `drone/machine_gun` is all of it, for menus and items. In the world the plugin
  shows `drone/machine_gun_body` (the same without its barrels) and `drone/machine_gun_rotor` (`machine_gun_body` is a case of
  `player_head.json`, `machine_gun_rotor` of `air.json`). The rotor is built around x = 8, y = 8, and the plugin shows it 3.5 units
  lower and turns it about that line while the drone fires. Its barrels end near z = -0.7.
- Shots leave 1.2 blocks in front of the head's middle, at y = 8; the rapid turret's 0.2 blocks to the left and right of it.
  The `anti_air` muzzles end at z = -7.3. Other muzzles therefore end near z = -11, and the rapid turret's near x = 4.8 and x = 11.2.

## Projectiles

`models/item/projectile/` holds the seven projectiles that can be seen flying, and the cases below. The third column is the plain item of players
without the pack; the marks (`ironroost:projectile/<name>`) are in that item's file under `assets/minecraft/items/`.

| Model | Shot by | Plain item | Size | Turned |
| --- | --- | --- | --- | --- |
| `rapid` | Rapid turret, straight and fast | `lightning_rod` | 0.3 | Top points ahead |
| `siege` | Siege turret, in an arc | `lightning_rod` | 0.6 | Top points ahead |
| `mortar` | Mortar drone, in an arc | `lightning_rod` | 0.4 | Top points ahead |
| `missile` | Missile drone, follows its target | `lightning_rod` | 0.6 | Top points ahead |
| `rocket` | Rocket launcher | `lightning_rod` | 0.8 | Top points ahead |
| `guided` | Guided launcher, straight or from above | `lightning_rod` | 0.8 | Top points ahead |
| `airstrike` | Airstrike, falls straight down | `tnt` | 1 | Stays upright |

- Size 1 draws 16 model units as one block. All of them turn about 8, 8, 8.
- **Top points ahead:** build it standing up, nose at the top (+Y), and in three dimensions; a flat picture nearly disappears
  when seen from behind. `display` isn't used in flight. An arrow or a firework rocket has to be built from elements.
- **Stays upright:** as a block stands in the world, its bottom first. `display` isn't used. The game's own TNT is
  `{"parent": "minecraft:block/tnt"}`.
- Smoke behind them and the blast are particles, the same in every style.

Three more marks are cases of `air.json`, an item that looks like nothing: `casing_rifle` (machine-gun turret, size
0.26, and drone, 0.07), `casing_light` (rapid turret, 0.43) and `casing_heavy` (siege turret, 0.6) fly out of the gun at each shot, built
standing up with the open end on top. `vanilla` binds
all three to `{"type": "minecraft:empty"}`, which shows nothing. `display` isn't used.

`flash_1` to `flash_6` are the fire at the muzzle of a turret or drone, seen for two ticks and always at full brightness. Each shot
shows one at random, never the last one again, so they should differ clearly in outline. They point up: the root is at 8, 8, 8
and the tip up to 16 units above. They are drawn as long as `muzzle-flash` in `weapons/*.yml` says (0.17 to 1.7 blocks, give or take a fifth) and
turned about their middle at random. `flash.py` draws them; `vanilla` shows none, as with the cases.

`barrier_1` to `barrier_3` are the shield seen where somebody protected by a shield drone is hit: one see-through sheet, a block
wide and high around 8, 8, 8, facing north and south, shown for two ticks each from bright to faint. `barrier.py` draws them for both styles.

Thrown grenades and markers, and the cluster grenade's bomblets, show the weapon's own model with its `ground` display.

## What a style can't change

These are the same for everybody, whatever pack they have: muzzle flash, casings and tracers of held guns, the light of shots, smoke trails and blasts (particles),
the tracers of the machine guns' shots (they hit at once), the bullets of guns, the laser and healing beams, what moves and how fast, item ids, menu layout, and the messages of the server.

## Checking

`BundledStylesTest`, `PackContractTest`, `MenuArtTest`, `InventoryArtTest` and `BukkitVisualsHeadTest` check most of the above for
every bundled style that has an `index.txt`:

    mvn -Dtest=BundledStylesTest,PackContractTest,MenuArtTest,InventoryArtTest,BukkitVisualsHeadTest test

They can't see whether a model looks right. In the game, look at every turret while it fires, every gun while aiming, and the
menus.
