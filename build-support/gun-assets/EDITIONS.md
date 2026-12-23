# Ironroost resource pack styles

The server's own texts (`lang/`) are plain and neutral ("Auto Weapon"). What a player reads is decided by the resource
pack they use: each style carries its own models, textures, sounds and names.

## Bundled styles

`src/main/resources/pack-styles.yml` lists them, one line each.

| Style | Files | Names, for example | Overrides folder on the server |
| --- | --- | --- | --- |
| `modern` (default) | `src/main/resources/resourcepack` | Assault Rifle | `plugins/Ironroost/resourcepack/overrides` |
| `laser` | `src/main/resources/resourcepack-laser` | Pulse Rifle | `plugins/Ironroost/resourcepack/overrides-laser` |
| `arcane` | `src/main/resources/resourcepack-arcane` (made by `arcane.py`) | Arcane Repeater | `plugins/Ironroost/resourcepack/overrides-arcane` |

Adding a bundled style takes a resource folder (with its `index.txt`) and a line in `pack-styles.yml`. It should have
every model, sound and text the other styles have; `PackContractTest` expects the list of styles, so add it there too.

## A server owner's style

A folder `plugins/Ironroost/resourcepack/styles/<id>/` (lower case letters, digits, `_` and `-`) holding pack files and,
optionally, a `style.yml`:

```yaml
title: "My pack"       # shown in the game's pack list
based-on: modern       # fills in what the folder lacks; leave out (or "none") for a complete style
```

A style is built from the style it is based on (with that style's overrides), then its own folder, then
`overrides-<id>/`. A style that is based on nothing and lacks a model, sound or text a bundled style has gets one
warning with the number of files and a few of their names.

## Building and delivery

Every start, `/ir reload` and `/ir gun pack rebuild` writes each style to
`plugins/Ironroost/resourcepack/Ironroost-pack-<id>.zip`. Players can install whichever zip they like.
`guns.resource-pack.theme` in config.yml only chooses the one the server sends (`delivery: url` or `self-host`). A pack
sent by the server lies above the player's own packs. A theme that names no style is reported and nothing is sent.

## Names and lore

`assets/ironroost/lang/en_us.json` and `zh_tw.json` are flat JSON, key to text:

- `ironroost.<section>.<id>.name`
- `ironroost.<section>.<id>.lore.<n>`, `n` from 1

`<section>` is `gun-types`, `ammo-items`, `turret-types` or `drone-types`, as in `lang/<code>.yml`. The server sends a
translatable text with that key and its own text as the fallback, so a player without a pack reads the server's text.
The colour comes from the server; inside a line a pack may switch colour with a section sign code
(`Good for: §eclosed rooms`). No MiniMessage. The number of lore lines of an id is the same in every file.

A player sees the pack's text in the language of their own game, whatever `language:` the server uses (Minecraft uses
`en_us` for a language the pack has no file for). A `display-name` or `lore` set in a type, gun or ammo file is sent as
written and no pack changes it. Editing a name in `lang/<code>.yml` only changes what players without the pack read.

## Looks

With the default `custom-model-data` mode and the bundled item materials, players without a pack keep the vanilla looks.
Inventory objects use their own `gear/` paths, so ordinary items keep the vanilla look. A custom `item-model` wins.
`item-model` mode leaves the vanilla item definitions to the server owner; placed units still need matching selectors.
In menus, a bundled drone type whose head material is `PLAYER_HEAD` and that has no `head-texture` shows its model from
the pack; a `head-texture` or a custom type keeps its own look.

The laser style changes looks, sounds, names and lore. The server's messages, ids, particles and gameplay are the same.
Neither style has been reviewed against any platform's full rules.

## Rebuilding the assets

Python 3.11 or newer, Pillow, NumPy and FFmpeg with libvorbis. From the project root:

    python -B build-support/gun-assets/editions.py

It rewrites both bundled styles' models, textures and sounds, their `index.txt` and `CREDITS.md`. The language files are
written by hand: the script leaves them alone and only lists them. The `player_head.json` of the modern style is kept.
The older `generate.py`, `units.py`, `turrets.py` and `make-unit-sounds.sh` were the single-pack tools; running them
again overwrites newer assets. A plugin build uses the generated files as they are.

After rebuilding, run `InventoryArtTest`, `AssetCreditsTest`, `PackBuilderTest` and `PackContractTest`. The models,
textures and sounds are all made from scratch by `editions.py` and `synthesis.py`.
