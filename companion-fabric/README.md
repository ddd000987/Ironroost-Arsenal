# Ironroost-Arsenal Companion

English | [繁體中文](README.zh-TW.md)

An optional Fabric mod for players on servers with [Ironroost-Arsenal](../README.md). It makes the guns handle more like
a shooter: your own reload key, smooth scopes and recoil, and a HUD that shows what the server knows. Players without
the mod play on the same server as before.

## Features

- **The resource pack is built in.** Gun models, sounds and menu art come with the mod, in the vanilla style
  (on at first) and the modern one. If the server's pack is the same, nothing is downloaded. Switch styles in Options >
  Resource Packs: move the one you want above the other.
- **Keys of their own.** Reload and switch the fire mode or the ammo without dropping or swapping anything. Q no longer
  acts by accident while you hold a gun.
- **FPS controls** (on by default): left click shoots, right click aims, held or toggled. Right click still opens doors,
  chests and the like; sneak to aim there anyway. While you hold right click you aim again by yourself after a reload.
- **Letting go counts at once.** Automatic guns stop the moment you release the button.
- **Guided missile launcher:** hold left click to lock on and let go to fire. Letting go too early, a right click or opening a
  screen calls the lock off. With the FPS controls off it works as without the mod: hold right click, then left click.
- **Smooth zoom and recoil** at your own frame rate, up to 10x, with the mouse slowed down to match. The scroll wheel
  changes the sniper rifle's zoom step.
- **HUD:** magazine, carried ammo, ammo kind, fire mode, reload progress and wear; a crosshair that opens with the spread;
  marks for hits, headshots and kills; a full scope for the sniper and marksman rifles; the missile lock; and the drone's
  health, ammo and distance while you fly it.

## Installing

1. You need Minecraft 26.4, [Fabric Loader](https://fabricmc.net/use/) 0.20 or newer and the
   [Fabric API](https://modrinth.com/mod/fabric-api).
2. Put `ironroost-companion-<version>.jar` in your `mods` folder.
3. Join a server with Ironroost-Arsenal. The game's log says `Connected to Ironroost-Arsenal`.

The mod and the server's plugin have to be the same version. If the server runs a development build, you get its mod
from the server's owner: the public download is the final version. If one of them is too old, the chat tells you which; until then you have
the basic keys and a simple HUD only.

## Keys

| Key | What it does |
| --- | --- |
| R | Reload |
| B | Switch the fire mode |
| not set | Switch the ammo kind |
| I | Open the settings |
| not set | Switch the whole mod on or off |
| Scroll wheel, while aiming | Change the zoom step |

Change the keys in Options > Controls.

## Settings

Press I. **Mod Features** at the top switches the whole mod off and on again without rejoining: the keys, the HUD, the zoom
and the recoil are then as for a player without the mod, handy for comparing the two. The resource pack stays as it is.

Every part of the HUD, the smoothing, the FPS controls and the Q lock can be switched off. The weapon panel can
go in any corner and be 75% to 150% of its size. The language follows the game: English and Traditional Chinese.

---

Building the mod: [CONTRIBUTING.md](../CONTRIBUTING.md#the-companion-mod)
