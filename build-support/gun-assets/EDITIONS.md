# Ironroost-Arsenal resource pack styles

The server's own texts (`lang/`) are plain and neutral ("Auto Weapon"). What a player reads is decided by the resource
pack they use: each style carries its own models, textures, sounds and names.

## Bundled styles

`src/main/resources/pack-styles.yml` lists them, one line each.

| Style | Files | Names, for example | Overrides folder on the server |
| --- | --- | --- | --- |
| `modern` (default) | `src/main/resources/resourcepack` | Assault Rifle | `plugins/Ironroost-Arsenal/resourcepack/overrides` |
| `vanilla` | `src/main/resources/resourcepack-vanilla` | Redstone crossbow | `plugins/Ironroost-Arsenal/resourcepack/overrides-vanilla` |

Adding a bundled style takes a resource folder and a line in `pack-styles.yml`. Until the folder has an `index.txt` the
style is left out: no zip, and `theme` doesn't know it. [STYLE_GUIDE.md](STYLE_GUIDE.md) says what the folder must hold;
`BundledStylesTest` checks it.

## A server owner's style

A folder `plugins/Ironroost-Arsenal/resourcepack/styles/<id>/` (lower case letters, digits, `_` and `-`) holding pack files and,
optionally, a `style.yml`:

```yaml
title: "My pack"       # shown in the game's pack list
based-on: modern       # fills in what the folder lacks; leave out (or "none") for a complete style
```

A style is built from the style it is based on (with that style's overrides), then its own folder, then
`overrides-<id>/`. A style that is based on nothing and lacks a model, sound or text a bundled style has gets one
warning with the number of files and a few of their names.

## Building and delivery

Every start, `/ars reload` and `/ars gun pack rebuild` writes each style to
`plugins/Ironroost-Arsenal/resourcepack/Ironroost-Arsenal-pack-<id>.zip`. Players can install whichever zip they like.
`guns.resource-pack.theme` in config.yml only chooses the one the server sends (`delivery: url` or `self-host`). A pack
sent by the server lies above the player's own packs. A theme that names no style is reported and nothing is sent.

## Names and lore

`assets/ironroost/lang/en_us.json` and `zh_tw.json` are flat JSON, key to text:

- `ironroost.<section>.<id>.name`
- `ironroost.<section>.<id>.lore.<n>`, `n` from 1

`<section>` is `gun-types`, `ammo-items`, `turret-types` or `drone-types`, as in `lang/<code>.yml`; the drone controller is
`ironroost.drone.controller-item`. The server sends a
translatable text with that key and its own text as the fallback, so a player without a pack reads the server's text.
The colour comes from the server; inside a line a pack may switch colour with a section sign code
(`Good for: §eclosed rooms`). No MiniMessage. The number of lore lines of an id is the same in every file. A Chinese lore line has at most 18
characters, punctuation included, so it does not wrap: break a longer one into two lines, in every file.

A player sees the pack's text in the language of their own game, whatever `language:` the server uses (Minecraft uses
`en_us` for a language the pack has no file for; the built zip gives `zh_cn` and `zh_hk` the texts of `zh_tw` unless the
pack has files for them). A `display-name` or `lore` set in a type, gun or ammo file is sent as
written and no pack changes it. Editing a name in `lang/<code>.yml` only changes what players without the pack read.

## Looks

With the default `custom-model-data` mode and the bundled item materials, players without a pack keep the vanilla looks.
Inventory objects use their own `gear/` paths, so ordinary items keep the vanilla look. A custom `item-model` wins.
`item-model` mode leaves the vanilla item definitions to the server owner; placed units still need matching selectors.
In the world and in menus, a bundled drone type shows its model from the pack; its `head-texture` is what players without
the pack see. A custom type, or a head material other than `PLAYER_HEAD`, keeps its own look.

A style changes looks, sounds, names and lore. The server's messages, ids, particles and gameplay are the same.
The bundled style has not been reviewed against any platform's full rules.

Projectiles that can be seen flying (`ProjectileLook`: turret shells, the mortar drone's shells, missiles, rockets and airstrike
bombs) are plain items marked `ironroost:projectile/<name>`. A pack gives them models in that item's definition
(`lightning_rod`, `tnt`); without one the plain item is seen. Empty cases
(`casing_rifle`, `casing_light`, `casing_heavy`) the fires at a muzzle (`flash_1` to `flash_6`) and the shield where it is hit (`barrier_1` to `barrier_3`) are marked the same way in `air`; without a model nothing is seen.

A player who flies a drone by hand looks through `textures/misc/drone_view.png`, or `drone_view_alert.png` when the drone is in
danger (`pilot.py`): half-transparent pictures that the game stretches over the whole screen, whatever its shape. Keep the
middle and the bottom middle clear, and don't draw a crosshair: the game has its own. `items/gear/controller_view.json` is the
controller meanwhile: in the inventory as always, unseen in the hands. The sounds are `pilot.start`, `.stop`, `.lock`, `.unlock`,
`.alert` (once a second) and `.empty`. The ring of the EMP grenade is `wave.py`, the healing beam `heal.py`, and units without power are `no_power.py`.

The mark over a drone's target or place is `mark.py`. The server shows two items there, whatever the style: `mark_harm`, `mark_heal`
or `mark_shield`, which always looks at the player, and `mark_block`, which turns. A style has models for one kind and
marks the other `minecraft:empty`.

## Menus

Each style has a picture for every icon of `menus.yml`'s `icons:` list, `assets/ironroost/textures/item/menu/<icon>.png`
(16 x 16, on its own tile), and `<icon>_on.png` for switches and tabs that are on. The build adds the flat models and puts
them on the icon's item behind a `custom_model_data` mark, so that item looks as before everywhere else; `menu-items.json`
holds the game's own look of those items. An icon the server owner gave another item is not marked.
`gauge_0` to `gauge_4` are the parts of the ammo bar, from empty to full; `menus.py` draws them itself, so they aren't in
`menu_icons.txt`.

A page's `background` (`panel`, `list` or `small`) is `textures/gui/menu/<background>.png`, exactly as large as the
game's chest window (176 wide, 114 + 18 per row high). The server starts the page's title with the translation key
`ironroost.menu.background.<background>`, with empty text as its fallback; the pack's language files turn it into a
character of `font/menu.json`, so nothing shows without the pack. The game writes the title and "Inventory" in dark grey, so
the picture needs something light behind both. The glass panes around the buttons are invisible in a pack with that font.

## Rebuilding the assets

For visual changes, run the following from the project root with Python 3.11+, Pillow and NumPy.
The modern build refreshes Rivet client events and leaves audio files alone. Vanilla derives poses from modern, so keep this order.

    python -B build-support/gun-assets/editions.py
    python -B build-support/gun-assets/vanilla/generate.py
    python -B build-support/gun-assets/menus.py
    python -B build-support/gun-assets/check_art.py

Both styles use four-frame sheets from `pulse.py`. Modern uses the item atlas for instrument lights,
vanilla uses the block atlas for crystal patterns. These textures animate colour without shaders.
Keep the modern mortar drone's dorsal armour closed. Its only muzzle is on the underslung tube.
For live checks compare the two packs in the shop, first person, third person and while deployed.
Check the optional `_aim` view separately with state models enabled and aim-pose disabled.

`editions.py` rewrites the modern style's models and textures, its `index.txt` and `CREDITS.md`. The language files are
written by hand: the script leaves them alone and only lists them. `player_head.json` is kept too.
The older `generate.py`, `units.py`, `turrets.py` and `make-unit-sounds.sh` were the single-pack tools; running them
again overwrites newer assets. A plugin build uses the generated files as they are.

`menus.py` draws the menu pictures of every style that has an `index.txt` (icons from
`menu_icons.txt`) and lists them in each `index.txt` and `CREDITS.md`.

### Sounds of the modern style

They are made outside this project, as a folder with a `sounds.json` and `sounds/*.ogg` (mono Ogg Vorbis, no samples from
elsewhere). With FFmpeg installed, this puts such a folder into the pack and sets a few levels, listed in the script:

    python -B build-support/gun-assets/sounds.py <folder>
    python -B build-support/gun-assets/editions.py
    python -B build-support/gun-assets/menus.py

The server plays two sounds in pieces (`UnitSounds`): the growl of the anti-air gun, one piece a tick, and the hum of a
healing beam (`unit.healing.loop.1` to `.4`), one a second. Each piece fades into the next. `unit.healing.hit` is the chime of
players without a hum; a style that has one leaves it all but silent, and the other way round.

The hum that the pilot of a drone hears (`rotor.pilot`, played by `RotorHum`) is made of pieces of 0.6 seconds with
equal-power fades of 0.2 at both ends, one every 0.4 seconds and sooner at a higher pitch, so that it follows the flight; all
need the same pitch and loudness. `sounds.py` cuts them from longer clips. A style without such a hum leaves it silent and
may have one long hum instead, `rotor.hum`: `RotorHum` starts it every 2.5 seconds, always the same. Players without a pack hear
that one as `vanilla` has it, a beacon. A style leaves one of the two silent. The
`menu.*` and `drone.*` events belong to `MenuSounds`.

The guided launcher's own sounds come from `guided_sounds.py`, which `sounds.py` runs too. Run alone it adds just them to the
modern style, without the outside folder.

The modern style's menu sounds come from `tablet_sounds.py`, which `sounds.py` runs. Its head has the recipe (notes, timing, loudness): build new menu
sounds from the same parts so that they stay one family.

After rebuilding, run `BundledStylesTest`, `InventoryArtTest`, `MenuArtTest`, `AssetCreditsTest`, `PackBuilderTest` and `PackContractTest`. The models
and textures are all made from scratch by `editions.py`.
