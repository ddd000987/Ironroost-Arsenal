# Ironroost-Arsenal

English | [繁體中文](README.zh-TW.md)

> The drones are inspired by [BattleDrones](https://github.com/MathiasMC/BattleDrones) by MathiasMC, and the guns are merged
> from [WeaponMechanics](https://github.com/WeaponMechanics/WeaponMechanics) by DeeCaaD and CJCrafter (MIT).
> See [how Ironroost-Arsenal differs from them](#differences-from-battledrones-and-weaponmechanics).

**Guns, turrets and combat drones for Paper 26.4 servers, in one plugin.** Players carry weapons, put up turrets that guard
their base and fly drones that fight beside them. All three share one shop, one set of ammo and the same protection
rules. Everything works on an unmodified Minecraft client; a resource pack and a Fabric mod are there for players who want more.

> **Test version.** 1.0.0, the first public release, isn't out yet. Try this version on a test server first.

<!-- Screenshot 1 (docs/images/overview.png): a player with a gun, a turret and a drone in one picture. -->

## Features

### Guns

<!-- Screenshot 2 (docs/images/guns.png): holding the assault rifle in first person, modern style. -->

- **17 hand-held weapons**: assault rifle, pistol, revolver, submachine gun, shotgun, marksman and sniper rifles, machine gun,
  rocket launcher, a guided missile launcher that locks on, four kinds of grenade, an airstrike marker, a stim and more.
- Fire modes, recoil, scopes, reloading, head and leg hits, and durability.
- Each weapon is one file. Change any value, or copy a file to make a weapon of your own.

### Turrets

<!-- Screenshot 3 (docs/images/turrets.png): the seven turrets side by side. -->

- **7 turrets**, each with 3 levels:

| Turret | What it does |
| --- | --- |
| Rivet | A cheap starter that shoots plain iron and copper nuggets |
| Rapid-fire | Two barrels take turns firing shells that explode in a small area |
| Machine-gun | Fires very fast at one target |
| Anti-air | Shoots only what is in the air, with a gun and homing missiles, and shoots down rockets |
| Siege | Lobs shells that explode over a large area |
| Freeze | Slows and freezes its target and the enemies around it |
| Healing | Heals its owner, friends and pets |

- Right-click a turret to choose what it attacks, load ammo, upgrade it and trust other players.
- Turrets can be damaged and destroyed. Explosions don't break blocks unless you turn that on.

### Drones

<!-- Screenshot 4 (docs/images/drones.png): a drone beside its owner, shooting at a monster. -->

- **7 drones**: rivet, machine gun, laser, healing, mortar, homing missile and shield generator.
- A drone follows its owner and attacks nearby monsters. With a controller you pick its target, send it somewhere or call
  it back, and you can fly it yourself.
- Power, fire rate, range, speed, durability and ammo capacity are upgraded one by one.

### Shop and server rules

<!-- Screenshot 5 (docs/images/shop.png): the shop, modern style. -->

- **One shop** (`/ars shop`) with tabs for guns, turrets, drones and ammo. Prices can be money (Vault), items or arsenal
  vouchers, so it works without an economy plugin too. Stores, discounts and a trade log are optional.
- **Follows your protection plugins**: Towny, WorldGuard, Lands and GriefPrevention are hooked in by themselves when installed.
  Players are never shot where PvP is off.
- Limits per player, worlds and regions where weapons are closed, and damage multipliers.
- SQLite by default, or MySQL / MariaDB for several servers with shared data.
- English and Traditional Chinese included. All text can be edited, and a new language is one more file.
- No usage statistics and no update checks.

## Two styles

A resource pack decides how everything looks, sounds and is named. The weapons work the same in every style.

<!-- Screenshot 6 (docs/images/styles.png): the same scene in vanilla (left) and modern (right). -->

| Style | Looks like |
| --- | --- |
| `vanilla` | Crossbows, dispensers and golems made of the game's own blocks |
| `modern` | Present-day military gear, with its own models and sounds |

By default the server sends no pack at all, and without a pack players see ordinary items with neutral names. When you let the
server send one, it sends `vanilla`. Players who want `modern` download and install it themselves, and it changes only
their own screen.

> **For server owners.** Mojang reportedly asked a server to remove its guns in 2023
> ([PCGamesN](https://www.pcgamesn.com/minecraft/bans-guns)). Whether you send or recommend `modern` is your decision; check for
> yourself that your server follows the [Minecraft usage guidelines](https://www.minecraft.net/en-us/usage-guidelines).
> Ironroost-Arsenal isn't affiliated with Mojang or Microsoft, and using it is no guarantee that your server follows their rules.

## Installing

You need **Paper 26.4** and **Java 25**. Every other plugin is [optional](docs/GUIDE.md#required-and-optional-plugins).

1. Download `Ironroost-Arsenal-<version>.jar` from the [releases page](../../releases) and put it in the server's `plugins/` folder.
2. (Only to take money) install Vault and an economy plugin too.
3. Restart the server. It creates `plugins/Ironroost-Arsenal/` with every config file.
4. Try it out in game:
   - A turret: `/ars give <your name> turret rapid`, place it and right-click it.
   - A gun: `/ars give <your name> gun rifle` and `/ars give <your name> ammo rifle-round 60`.
5. (Optional) Let players have the models and sounds:
   - They install `Ironroost-Arsenal-pack-<style>-<version>.zip` from the releases page themselves, or
   - the server [sends the `vanilla` pack](docs/GUIDE.md#the-resource-pack-gun-models-and-sounds) when they join.

Don't run it together with BattleDrones or WeaponMechanics.

If a config file has a mistake, the console lists it at startup and the plugin carries on with the default value.
`config.yml` is the exception: when it can't be read at all, the plugin stays off and says why.

## Using it

| Command | Use |
| --- | --- |
| `/ars` | The main menu, which leads to everything else |
| `/ars shop` | The shop |
| `/drone` | Your drone's page |
| `/ars help` | Every command you may use |
| `/ars reload` | Use changed config files without a restart |

| Key | With a gun |
| --- | --- |
| Right click | Fire; hold it for automatic fire |
| Left click | Aim |
| Q | Reload |
| F | Switch the fire mode |

The guided missile launcher is different: hold right click to lock on, then left click to fire.

**The [guide](docs/GUIDE.md)** explains the rest: every setting, [command](docs/GUIDE.md#commands) and
[permission](docs/GUIDE.md#permissions), [turrets of your own](docs/GUIDE.md#making-your-own-turret-types), several servers
and the [known limits](docs/GUIDE.md#known-limits).

## The companion mod for players

[Ironroost-Arsenal Companion](companion-fabric/README.md) is an optional Fabric mod. It has both styles built in and adds
FPS controls (left click shoots, right click aims), a reload key, smooth zoom and recoil, and a HUD. Players without it play on
the same server as before. Use the same version of the mod, the packs and the plugin.

## For plugin developers

Other plugins can read and change turrets, drones and guns, listen to events, add protection rules and drone weapons of
their own, and decide who turrets and drones may attack. See the [API reference](docs/API.md).

## Differences from BattleDrones and WeaponMechanics

**BattleDrones**: the idea of the drones comes from it; the code is written anew.

- Not only drones: turrets, guns and drones share one ammo system, one set of targeting rules and one shop.
- One command, `/arsenal` (short `/ars`), and one permission prefix, `ironroost.arsenal.`.
- No usage statistics are sent anywhere and there is no update check (BattleDrones had both).
- Drones are paid for with money or items instead of BattleDrones' own coins.
- Its data is not imported. See [Coming from BattleDrones](docs/GUIDE.md#coming-from-battledrones).

**WeaponMechanics**: the guns are merged from version 4.3.1 (MIT, see [NOTICE](NOTICE)).

- Part of this plugin, not a separate one: guns share the ammo, protection hooks, shop and language files with turrets and drones.
- Rewritten for Paper 26.4 without server internals (NMS), Kotlin or packets. Only zooming further than about 1.8x uses
  PacketEvents, if you install it.
- Its own config files; those of WeaponMechanics can't be used as they are.
- 17 weapons with original models and sounds are included.
- Recoil only kicks the view up; it doesn't sink back by itself after a shot.
- Not brought over: dual wielding, image spread patterns, experience as ammo, WorldGuard custom flags, and
  WeaponMechanics' own commands, database, statistics, API and events (there are four gun events of our own).

## License

Ironroost-Arsenal, its companion mod and its resource packs are free software under the [GPL-3.0 or later](LICENSE). You may use,
change and share them; if you share a modified version, share its source code under the same license. The
[NOTICE](NOTICE) file adds three terms:

- Keep the credit to Ironroost-Arsenal and its authors.
- Don't use the Ironroost-Arsenal name or logo for your own version.
- Addons that only use the [public API](docs/API.md) may have any license.

### Members get development builds

Every final version is free for everybody on the day it is released, and no feature stays members-only. While the next version is
being made, members can already use its development builds (such as `1.1.0-dev.1`): the plugin, the mod and the packs
together, under a [license of its own](build-support/member/MEMBER-LICENSE.txt).

- Members may use them on all their servers and give the mod and the packs to their players, but not pass them on otherwise.
- When the final version is released, its development builds become free under the GPL as well.
- Fixes for security holes, item duplication and data loss come to the free version right away.
- A development build isn't finished and can have bugs. Make a backup first, and better not use it on your main server. Your
  data is meant to carry over to the final version.

---

Building, project structure, tests and releases: [CONTRIBUTING.md](CONTRIBUTING.md)
