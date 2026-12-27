# Ironroost-Arsenal 0.11.0

English | [繁體中文](README.zh-TW.md)

> **The drones are inspired by [BattleDrones](https://github.com/MathiasMC/BattleDrones) by MathiasMC**, with their code
> written anew. Differences from BattleDrones:
> - Not only drones: turrets and drones share one ammo system, one set of targeting rules and one menu.
> - One command, `/arsenal` (short `/ars`), and one permission prefix, `ironroost.arsenal.`.
> - No usage statistics are sent anywhere and there is no update check (BattleDrones had both).
> - Drones are paid for with Vault money or items instead of BattleDrones' own coins.
> - Data from BattleDrones is not imported: servers start fresh.
>
> **The guns are merged from [WeaponMechanics](https://github.com/WeaponMechanics/WeaponMechanics)** by DeeCaaD
> and CJCrafter (version 4.3.1, MIT; see [NOTICE](NOTICE)). Differences from WeaponMechanics:
> - Part of Ironroost-Arsenal, not a separate plugin: guns share the ammo list, protection hooks, shop, money settings and
>   language files with turrets and drones, and use `/ars gun` and `ironroost.arsenal.gun.` permissions.
> - Rewritten for Paper 26.4 without server internals (NMS), Kotlin or packets; zooming further than about 1.8x uses
>   PacketEvents only if you install it.
> - Its own config files (`guns/*.yml`, one file per weapon); WeaponMechanics' files can't be used as they are.
> - Sixteen bundled weapons with original models and an Ironroost-Arsenal resource pack that players install themselves.
> - Recoil only kicks the view up; it doesn't sink back by itself after a shot.
> - Not brought over: image spread patterns, experience as ammo, WeaponMechanics' own commands, database, statistics,
>   API and events (Ironroost-Arsenal has four gun events of its own), and WorldGuard custom flags.

A turret and drone plugin for Paper 26.4 servers. Players place a turret block and the turret attacks
targets in range on its own. Right-clicking a turret opens its menu, where the owner chooses whether it
attacks players, monsters, animals or other mobs, who it attacks first, turns peacekeeping on or off,
manages the trusted list, loads ammo, upgrades and repairs it. Drones fly beside their owner and shoot
nearby targets with the same ammo and targeting rules. Players can also carry guns, grenades and
stims that use the same ammo and protection rules.

**Status: 0.11.0, a test version before the first public release (1.0.0).** It has about 1,800 automated tests, but not
everything has been tried on a real server yet (see [Known limits](#known-limits)), so try it on a test server before a live one.

![The /ars status page on a Paper 26.4 test server](docs/images/status.png)

*`/ars status` on a Paper 26.4 test server (version 0.7.0): storage, database, units and the optional plugins found.*

This guide is written for server owners and needs no programming.

---

## Contents

1. [Features](#features)
2. [Installing](#installing)
3. [Required and optional plugins](#required-and-optional-plugins)
4. [Where the files are and how to edit them](#where-the-files-are-and-how-to-edit-them)
5. [What each config.yml section does](#what-each-configyml-section-does)
6. [Menus and the shop](#menus-and-the-shop)
7. [Drones](#drones)
8. [Guns](#guns)
9. [Storage and several servers](#storage-and-several-servers)
10. [Commands](#commands)
11. [Permissions](#permissions)
12. [Languages](#languages)
13. [Peacekeeping](#peacekeeping)
14. [Paying money for upgrades and repairs](#paying-money-for-upgrades-and-repairs)
15. [Making your own turret types](#making-your-own-turret-types)
16. [Placeholders (PlaceholderAPI)](#placeholders-placeholderapi)
17. [For plugin developers](#for-plugin-developers)
18. [Coming from BattleDrones](#coming-from-battledrones)
19. [Known limits](#known-limits)
20. [License](#license)

---

## Features

- **Seven drone types** (`drones/*.yml`): rivet (for beginners), machine gun, laser, healing, mortar, F&F missile and shield generator. A drone follows its owner and, by default, attacks monsters in range;
  with a drone controller you lock it onto a target, send it to a place or call it back. See [Drones](#drones).
- **Sixteen hand-held weapons** (`guns/*.yml`): rivet gun, assault rifle, pistol, revolver, submachine gun, shotgun,
  marksman rifle, sniper rifle, machine gun, rocket launcher, guided missile launcher, three kinds of grenade, an airstrike marker and a
  stim. Fire modes, recoil, scopes, reloading, head and leg hits, pistols in both hands, a gun shop and a resource pack
  with original models. See [Guns](#guns).
- **Eleven bundled weapons** (`weapons/*.yml`). A weapon says how a unit fires: damage, shots per second, accuracy,
  ammo, effects. Turret and drone types name a weapon and can change any of its values.
- **Seven bundled turret types** (one `turrets/*.yml` file each, every value can be changed, 3 levels each). With the
  resource pack they stand about two blocks tall and cover their block; they need an open block above:
  - **Rivet turret** (`rivet.yml`, block: chiseled resin bricks): a cheap starter turret, bought with iron and copper
    ingots, that shoots ordinary iron or copper nuggets at one target.
  - **Rapid-fire turret** (`rapid.yml`, block: chiseled tuff bricks): two barrels take turns firing light shells that
    explode in a small area. With the resource pack each barrel kicks back as it fires.
  - **Machine-gun turret** (`machine_gun.yml`, block: chiseled deepslate): fires the machine-gun drone's weapon very
    fast at one target. With the resource pack its six barrels spin while it fires, and so do the drone's.
  - **Anti-air turret** (`anti_air.yml`, block: chiseled nether bricks): only shoots what is in the air, whatever kind of
    creature it is: fliers, players gliding with an elytra, riders of flying mounts. Up close it uses a very fast gun;
    further away it fires missiles that follow their target, from four launch tubes that are loaded again after a while.
    The gun also shoots down rockets, missiles, shells, fireballs and flying TNT that come near, unless they are its
    owner's or a friend's. Everything uses pistol rounds, a missile 30 of them. It also shoots other players' drones
    where PvP is allowed, never a friend's (`intercept.enemy-drones`). With the pack its radar turns and fired tubes look empty.
  - **Siege turret** (`siege.yml`, block: chiseled polished blackstone): fires a lobbed shell that
    explodes over an area, with less damage towards the edge. It **doesn't break blocks** by default.
  - **Freeze turret** (`freeze.yml`, block: packed ice): fires a beam at one target that bursts there and slows and
    freezes every enemy around it. It targets mobs that aren't frozen yet first. The game's Freezing effect doesn't
    work on undead mobs; they are only slowed.
  - **Healing turret** (`healing.yml`, block: sea lantern): heals the owner, trusted players, town
    members and pets. Its menu switches each of these on or off, can add every player, and can put the owner
    first. A green beam stays on the most hurt one until they are well, and a circle that moves with them heals
    everyone else in it at half the rate. Needs no ammo by default.
  - **Custom example** (`example-custom.yml`, disabled by default): a fully commented template to copy
    for a new turret.
- **Arsenal vouchers**: items that pay in the shop, for upgrades and repairs, with or without an economy plugin. See
  [Arsenal vouchers](#arsenal-vouchers).
- **One shop** (`/ars shop`): guns, turrets, drones and ammo in four tabs. See
  [Menus and the shop](#menus-and-the-shop).
- **Menu**: right-click a turret. Turn it on or off, choose targets (players / monsters / animals /
  other), priority (nearest, farthest, lowest health, highest health), sharing out targets with your other
  turrets, peacekeeping, trusted list,
  ammo, upgrade, repair and removal. The ammo button shows the turret's ammo.
- **Ammo page** (turrets and drones): how much ammo is in, as a number and a bar. Click the bar with ammo on your cursor
  (right click: one item), drag over it, or shift-click a stack in your inventory, and the number goes up. How much fits is
  `max-ammo` of each level in the `turrets/` and `drones/` files. Ammo put in stays in (`ammo.take-out`).
- **Peacekeeping**: only attacks players who struck first or hold dangerous items; monsters are still
  attacked. See [Peacekeeping](#peacekeeping).
- **Trusted list**: players on it and their pets are never attacked.
- **Ammo**: seven shared ammo kinds (`ammo.yml`) cover guns, turrets and drones, at one round per item (the rivet set takes plain iron and copper nuggets), plus an
  infinite ammo box for ammo bays or player inventories, and ammo bags that guns reload from. A turret with no ammo stops firing. Only shots really fired
  are paid for (a miss still is), only whole items of the kind put in come back out, and the rounds a turret starts
  with never do.
- **Upgrades**: pay items, money or both to raise the level (range, damage, health, ammo capacity and so on).
- **Turret health**: players, arrows and explosions can damage turrets (gun bullets, knives and gun blasts too, in
  the shooter's name); they heal slowly after a while without being hit.
- **Repair** (off by default): pay money to restore a damaged turret's health.
- **Critical hits, armor, on-hit effects, kill drops, damage numbers, turning heads, holograms**: each
  can be turned on or off and tuned.
- **Server rules**: Towny town protection, world blacklist or whitelist, per-player limits (tiered by
  permission), spacing between turrets, an area around each turret that others can't build in,
  holding fire while the owner is offline, and never shooting players where PvP is off (world setting,
  Towny towns, WorldGuard regions, Lands, GriefPrevention claims).
- **Protection plugins are optional**: Ironroost-Arsenal runs with none. WorldGuard, Towny, Lands and GriefPrevention are
  hooked in automatically when installed, and units check their rules before firing, so no ammo is spent on a shot
  they would stop. Drone and gun damage still goes through the server's normal damage events in the owner's or
  shooter's name, so other protection plugins can cancel it too; a cancelled hit has no side effects (no slowness,
  knockback, commands or damage numbers). Turret damage carries no player (turrets keep working while their owner is
  offline), so for turrets only Ironroost-Arsenal's own checks apply. Other protection, claim or arena plugins can
  also hook in with an addon through the [API](docs/API.md#protection-providers-api-12).
- **Language files**: all text (menus, messages, holograms, damage numbers, item names) is in a language
  file you can edit. The whole server uses one language, chosen in `config.yml` (English and Traditional
  Chinese are bundled). To show each player their own language, use a translation plugin such as Triton.
  See [Languages](#languages).

---

## Installing

1. Check that the server runs **Paper 26.4** on **Java 25**.
2. Put `Ironroost-Arsenal-0.11.0.jar` in the server's `plugins/` folder.
3. (Only to charge money for upgrades or repairs) install Vault and an economy plugin too. See the next section.
4. Restart the server. The first start creates `plugins/Ironroost-Arsenal/` with every config file.
5. Give yourself a turret to try: `/ars give <your name> turret rapid`, place it and right-click it. For a gun:
   `/ars give <your name> gun rifle` and `/ars give <your name> ammo rifle-round 60`.
6. (Optional) Give players `Ironroost-Arsenal-pack-0.11.0.zip` for the gun models and sounds. See
   [The resource pack](#the-resource-pack-gun-models-and-sounds).

If a config file has a mistake, the console lists it at startup and the plugin carries on with the
default value rather than failing.

---

## Required and optional plugins

| Plugin | Required? | Used for |
| --- | --- | --- |
| Paper 26.4 | Yes | The server itself |
| Vault | No | Only for paying money for shop prices, upgrades or repairs ([arsenal vouchers](#arsenal-vouchers) work without it) |
| An economy plugin that works with Vault | No | Installed with Vault so there is money to take |
| Towny | No | Hooked in automatically: limits where turrets go, and spares town, nation and ally members |
| WorldGuard | No | Hooked in automatically: turrets don't shoot players in regions where PvP is denied, a region list can keep a target group out, and `no-use-regions` closes regions to turrets, drones or guns |
| Lands | No | Hooked in automatically: follows the owner's role in a land (attacking players, attacking animals) and spares land and nation members |
| GriefPrevention | No | Hooked in automatically: spares players in claims kept free of PvP and animals in claims where the owner has no container trust |
| Triton (or another translation plugin) | No | Only if you want each player to see their own language |
| PacketEvents | No | Only for scopes that zoom further than about 1.8x without slowing the player down |
| HuskSync (or another inventory sync plugin) | No | Carries guns and their rounds between servers with the inventory |

Don't install WeaponMechanics on the same server as Ironroost-Arsenal: both would react to the same clicks and keys.

The plugin works with none of them. Without Vault or an economy plugin, what costs money is paid with
[arsenal vouchers](#arsenal-vouchers); with those off too, it shows as unavailable in the menu. Nothing breaks and nobody upgrades for free.

---

## Where the files are and how to edit them

Everything is in `plugins/Ironroost-Arsenal/`:

| File | Contents |
| --- | --- |
| `config.yml` | Shared settings (explained section by section below) |
| `menus.yml` | Menu layout: which slot each button uses, its icon, and whether it's hidden |
| `lang/en_us.yml`, `lang/zh_tw.yml` | All text seen in the game, one file per language. The server uses the one set in `config.yml`; see [Languages](#languages) |
| `ammo.yml` | The ammo kinds: which item, how many rounds one item is worth, and whether only the special item from `/ars turret giveammo` counts |
| `weapons/*.yml` | One file per weapon: how it fires, damage, cooldown, accuracy, ammo, effects |
| `turrets/*.yml` | One file per turret type: block, the weapon it uses, stats per level, upgrade costs. It can change any value of its weapon |
| `drones/*.yml` | One file per drone type: look, flight, the weapon it uses, targets it never shoots, health, what can be upgraded |
| `guns/*.yml` | One file per hand-held weapon: item, fire modes, spread, recoil, magazine and reload, scope, damage, explosion, sounds, shop price. See [Guns](#guns) |
| `resourcepack/` | The resource packs Ironroost-Arsenal builds, one per style (`Ironroost-Arsenal-pack-<style>.zip`), `overrides/` for your own files and `styles/` for styles of your own |
| `logs/YYYY-MM-DD.log` | The [trade log](#the-trade-log), one file a day, when it is switched on |
| `data/ironroost.db` | Placed turrets and other data (SQLite; see [Storage and several servers](#storage-and-several-servers)). **Don't edit by hand** |

After editing any file, run `/ars reload` in game. There is no need to restart. Turrets already placed
follow the new settings.

A reload is all or nothing. Every file is read and checked first; if one can't be used (a format error, a
missing weapon, two types with one id…), nothing changes, turrets keep working with the settings they had,
and the problems are listed with the file, the setting, the wrong value and how to fix it. Fix them and
reload again. Values that are only out of range (a range of 500, for example) are fixed to a safe value,
reported, and the reload goes ahead. When the server starts with a `config.yml` that can't be read, the plugin stays off
and says why: it can't tell which database your data is in.

**How a value is chosen.** Each number (range, damage, cooldown-ticks, max-targets, accuracy, max-ammo,
health…) is looked up in this order, the later one winning: built-in default → `unit-defaults` in
`config.yml` → the weapon → the turret type → the type's level, each level starting from the one below.
Lists (such as the ammo a weapon takes) are replaced, never joined. No file can raise a range above 64
blocks.

`config-version` at the top of `config.yml` tells the plugin which layout the folder has; don't change it.
When an update changes the layout, the plugin moves things over itself and keeps every value you set.

Text uses MiniMessage for colors, for example `<gold>gold text` or `<gray>gray text`.

Every setting has a comment in the file. This guide says what each section is for; the comments give the details.

---

## What each config.yml section does

Many sections can also be written in a `turrets/*.yml` file under the same name to change just that type
(marked "per type" below).

### Basics

| Setting | Use |
| --- | --- |
| `language` | The language of everything the plugin shows, for the whole server (`en_us` or `zh_tw`, default `en_us`). See [Languages](#languages) |
| `scan-interval-ticks` | How often turrets look for targets (20 ticks = 1 second). Lower reacts faster and costs more. A turret keeps aiming at what it found and checks it again before every shot, so a weapon that fires faster than this still fires on time |
| `idle-scan-interval-ticks` | How often a turret that has found nothing several times in a row looks (default 10). Saves work on servers with many idle turrets |
| `max-sight-checks-per-scan` | The most mobs checked for a wall in the way (and with protection plugins) per scan (default 24). Prevents lag next to mob farms; the next scan carries on where this one stopped |
| `autosave-seconds` | The longest time between saves of turret data |
| `debug` | Logs more to the console, for troubleshooting |

### `protection`: the turret block itself
Who can break a turret directly (only from the menu / the owner / anyone), whether breaking drops the
turret item, and protection against explosions, fire and block-moving mobs such as endermen. With turret
health on, explosions damage the turret instead. `remove-when-block-missing` (on by default) removes a turret whose
block disappeared some other way (WorldEdit, for example). When it is off, such a turret is kept but never fires
again, even if its block is put back, and gives nothing back when it is taken down (its item and ammo may already
have been handed out); `/ars turret info` says so, and an admin removes it with `/ars turret remove <id>`. A
switched-off turret isn't checked until it is taken down, and then gives nothing back either if its block is gone.

### `interaction`: right-clicking a turret
Whether right-clicking opens the menu, whether sneaking with a block in hand places the block as
normal, and whether admins can open anyone's turret menu.

### `removal`: removing from the menu
Whether removal gives the turret item back, whether it drops on the ground when the inventory is full,
whether to ask for confirmation, and whether trusted players who can open the menu may remove the
turret (`trusted-can-remove`, off by default: only the owner and admins can remove it).

### `commands`
Entries per page in `/ars turret list` and the most turrets, guns and ammo items the give commands hand out at once.

### `targeting`: choosing targets (per type)
Whether to shoot through walls, whether to attack invisible or vanished players, creative or spectator
players, the owner and their pets, named mobs, mob types never to attack (armor stands by default), and
moving a mob type into another category. `keep-target` keeps shooting the same target while it is still allowed and
in sight (off by default: the best target is picked for every shot). `airborne-only` only shoots what is in the air (on for the
anti-air turret). `excluded-regions` lists WorldGuard region ids (or those of a plugin added through the API)
where a group (players, monsters, animals, others) is never shot; `__global__` means everywhere.

How far a turret's gun can tilt is set in its own file with `aim-up-degrees` and `aim-down-degrees` (90 = no limit); it
doesn't shoot what is higher or lower than that. Machine gun 60 up / 45 down, rapid-fire and freeze 45 / 40, siege 30 / 30;
the healing and anti-air turrets have no limit. A turret on a tower can't reach enemies at its foot.

Before every shot the target is checked again (still alive, in the same world, in range, in sight, still allowed);
a target that just stepped behind a wall is waited for, never shot through. A siege shell checks the rules again where
it lands, also for the target it was aimed at, and does nothing if its turret was removed while it flew.

### `peacekeeping` (per type)
See [Peacekeeping](#peacekeeping).

### `trusted`: trusted list
Each player has one trusted list, which counts for all their turrets, drones and guns, also while they are offline. Set
here: whether there are trusted lists at all, the most players on one (100), whether they can open the owner's turret
menus (off by default; it then goes for all of the owner's turrets), and whether their pets are spared too.
`trusted.tiers` gives ranks their own list size: with `tiers: {vip: 200}`, players with
`ironroost.arsenal.trust.limit.vip` may have 200 (the highest of their tiers counts, `-1` = no limit). Someone who has
more on their list than they may keeps them, but can't add more.

### `owner-offline` (per type)
Whether turrets hold fire while the owner is offline (off by default), optionally after a delay.

### `towny` (only with Towny installed)
Where turrets can go: only in the owner's own town (default) / own town or wilderness / any town /
anywhere; whether only on the owner's own plot; and whether town, nation and ally members are spared.
If Towny stops answering, turrets can't be placed where the town rules apply and leave players alone,
and the plugin asks Towny again every minute until it works.

### `no-pvp-areas`
Where players can't fight each other, turrets only shoot mobs, never players (splash damage spares them
too). Checked at the turret, where a shell lands and where the player stands. On by default; each source can be
switched off: the world's own pvp setting, Towny towns with PvP off, WorldGuard regions with the `pvp` flag denied,
Lands land where the owner's role may not attack players, and GriefPrevention claims kept free of PvP.

`required-plugins` lists protection plugins that must be installed and working before units and guns hurt players at
all (for example `[WorldGuard]`). While one is missing, or calling any protection plugin fails, units and guns leave
players alone, keep shooting mobs, gun explosions break no blocks, and the console is warned now and then;
`/ars status` shows a missing one.

Another plugin can add its own protection through the [API](docs/API.md#protection-providers-api-12). Its no-PvP areas,
claimed animals, building rules, regions and friends then count like those of the plugins above, `required-plugins` can
list it by its name, and `/ars status` shows it. It has no switches of its own in `config.yml`; `enabled: false` here
switches off its no-PvP areas with the others'.

### `lands` (only with Lands installed)
Whether players trusted in a land the owner is trusted in, and players of the owner's nation, are spared, and whether
animals in land where the owner's role may not attack animals are spared.

### `griefprevention` (only with GriefPrevention installed)
Whether animals in claims where the owner has no container trust are spared (as GriefPrevention protects them).

### `worlds`
A blacklist (listed worlds can't have turrets) or whitelist (only listed worlds can), and whether
turrets already in a disallowed world hold fire.

### `no-use-regions`
WorldGuard region ids where turrets can't be placed (`turrets`), drones can't be brought out (`drones`) and guns can't
be used (`guns`); `__global__` means everywhere, and capitals don't matter. A drone that is out goes away when its owner
walks or teleports into such a region, and whoever flies a drone by hand counts where their body is. Guns are judged by
where the shooter stands: there they can't be fired, thrown, stabbed with, injected, reloaded or aimed, and the item
stays as it is. Empty lists (the default) change nothing. The regions come from WorldGuard or a plugin added through the
[API](docs/API.md#protection-providers-api-12): without either the lists do nothing and a reload says so. The `bypass.region` permissions are exempt (see [Permissions](#permissions)).

### `damage-scale`: how hard turrets, drones and guns hit (per type)
Multiplies their damage, set apart for `turrets`, `drones` and `guns`, and for `players` and `mobs` (every other living
creature): `1` leaves it as the files say (the default), `0.5` halves it, `0` turns it off, `100` is the most. It goes
for every way they hurt: direct hits, splash and blasts, missiles, mortar and laser, airstrikes, gun melee and flying a
drone by hand; damage numbers show the scaled values. It doesn't change healing, shields, or damage to turrets and
drones, and not the burning or potions an effect leaves behind. A file in `turrets/`, `drones/` or `guns/` can set its
own; what it leaves out follows `config.yml`:

```yaml
damage-scale:
  players: 0.5
  mobs: 1.0
```

### `limits`
10 turrets per player by default. Permissions raise it in tiers (bundled: VIP 20, MVP 40, unlimited);
you can add tiers. You can also limit turrets per chunk. Per-type limits are `placement.max-per-player`
in `turrets/*.yml`, and `placement.tiers` there gives ranks their own number for that type (same names and
permissions as `limits.tiers`; the highest of the player's takes the place of `max-per-player`, `-1` = no limit). The
overall limit still applies.

### `spacing`
The fewest blocks between two turrets (default 3), optionally only for the same owner's turrets.

### `near-turret`: the area around a turret
Within a few blocks of a turret others can't place or break blocks, and explosions, pistons, fire,
water, lava and endermen can't change it. The owner and trusted players can be exempt.

### `ammo`
The switch for the whole ammo feature, default capacity, telling the owner when ammo runs out, what
happens to ammo when a turret is removed or destroyed, whether ammo put in can be taken out as items again (`take-out`, off by default: only the infinite ammo box comes
out, and a turret that is taken down still gives its ammo back), whether trusted players can load ammo or take things out,
whether starting ammo comes only with brand-new turret items (`starting-ammo-only-new-items`, on by
default, so picking a turret up and placing it again doesn't give it again).

The **ammo kinds** are in `ammo.yml`: seven shared marked items and two ordinary nuggets, each worth 1 round (arrows and TNT are no longer
bundled ammo). Special items are recognised by a mark stored on them and their item, never by their name; ordinary
ammo and item costs only take ordinary items (renamed items, items with lore, a custom model or enchantments, and
items from other plugins are left alone). You can add kinds.

| Ammo (`ammo.yml`) | Item | Shop | Used by (rounds per shot) |
| --- | --- | --- | --- |
| `pistol-round` | Iron nugget | 30 for 9 | Pistol, revolver, SMG, anti-air turret (1; its missiles 30) |
| `rifle-round` | Gold nugget | 30 for 15 | Assault rifle, marksman rifle, LMG, machine-gun turret/drone (1); sniper rifle (4, via `reload.ammo-per-shot`) |
| `shotgun-shell` | Red dye | 10 for 13 | Pump shotgun (1) |
| `light-shell` | Orange dye | 10 for 12 | Rapid-fire turret (1) |
| `heavy-shell` | Gray dye | 4 for 12 | Siege turret, mortar drone (1) |
| `rocket` | Firework rocket | 1 for 10 | Rocket launcher, guided missile launcher, F&F missile drone (1) |
| `energy-cell` | Prismarine crystals | 10 for 13 | Freeze turret, laser/healing drones (1); shield drone (5) |
| `iron-nugget`, `copper-nugget` | Ordinary iron and copper nuggets | not sold | Rivet gun, rivet turret, rivet drone (1). They don't go into ammo bags |

**Infinite ammo box** (`infinite-box` in `ammo.yml`, a glowing ender chest that can't be placed or crafted with):
give it with `/ars give <player> ammo infinite-box` (or `/ars turret giveammo <player> infinite-box`). Placed in a
turret's or drone's ammo bay (one per unit), that unit never runs out; carried in a player's main inventory or off
hand, their guns reload without using ammo items ("Load all" buttons leave it behind). It isn't sold by default —
add a `shop:` section under `infinite-box:` in `ammo.yml` to sell it on the ammo tab. It returns or drops by the
same ammo rules (`return-on-pick-up`, `return-on-break`, `drop-on-destroy`), except a broken drone always keeps it.

**Ammo bag and ammo crate** (`ammo-bags` in `ammo.yml`): bundles that carry ammo for guns. While a player has one in
their main inventory or off hand, their guns reload from it, once the loose ammo they carry is used up. Turrets and
drones don't take ammo from them. Click ammo onto the bag (or the bag onto ammo) to put it in; a right click takes a
stack out. The bar under the bag and its name show how full it is, and its description lists what is inside.

| Item | Shop price | Capacity | Pistol rounds | Rifle rounds | Shotgun shells | Energy cells | Light shells | Rockets |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `ammo-bag` | 500 | 640 | 640 | 320 | 160 | 160 | 64 | 16 |
| `ammo-crate` | 1500 | 1920 | 1920 | 960 | 480 | 480 | 192 | 48 |

The numbers are for one kind alone; kinds can be mixed. Heavy shells don't go in. `ammo-bags.space` sets how much room
each kind takes up (0 = it doesn't go in), `ammo-bags.types` the bags and their capacity, and more bags can be added there.
Give one with `/ars give <player> ammo ammo-bag`. The ammo stays on the item, so a bag that is dropped, traded or put in a
chest keeps it.

Which kinds a weapon takes, in the order they are
used up, is `ammo.items` in `weapons/*.yml` (a turret type can change it); `accept-all: true` instead of a list
takes every kind. A misspelt kind, an empty list on a weapon that needs ammo, or a list together with
`accept-all` is an error, and the reload is refused, so a mistake never makes a turret take more than you meant.
A reload also refuses to change the item or the rounds per item of a kind that already exists (the rounds already
in turrets would come out as different items); add a new kind with its own code instead. Change an existing kind
only with the server stopped and no turret holding that kind.

How rounds are used and given back:

- Rounds nobody put in (the starting ammo, rounds set with `/ars turret setammo`) are used first and never come
  out as items.
- Then the kinds in the weapon's list, in that order. Rounds of a kind a turret doesn't take (or one deleted
  from `ammo.yml`) are kept but not fired, and can't be turned into another kind.
- Taking out gives only whole items of the kind that was put in, no more than fit in your inventory (the rest
  stays in the turret).
- A volley sets the rounds it needs aside first and pays only for the shots really fired: a miss is paid for, a
  shell is paid for once when launched however many it hits, a healing beam once for every cooldown it really heals.

### `upgrade`
The switch for upgrades, who can upgrade (only the owner / anyone who can open the menu), confirmation,
the upgrade sound, telling the owner when someone else upgrades their turret, and whether the level is
kept when a turret is picked up and placed again. Stats and costs per level are in `levels` in `turrets/*.yml`.

### `money`
Whether paying money is allowed, and whether amounts with decimals are rounded up to whole numbers
(keep this `true` if your economy plugin only uses whole numbers). See [Paying money](#paying-money-for-upgrades-and-repairs).

### `repair` (off by default, per type)
Pay money to restore a damaged turret's health. Who can repair, the price per health point (0 = free),
the minimum charge, whether to repair as much as the player can afford, how many seconds after being
hit before a repair is allowed (so it can't be spammed mid-fight), the sound, and telling the owner.

### `display`: holograms
Text above a turret showing owner, type, level, ammo and health. When it shows (always / nearby /
when looked at), who sees it, height, scale, background, shadow, see-through, and whether it hides while
the turret is off. The lines shown are `display.lines` in the language files.

### `health`: turret health (per type)
Whether turrets can be destroyed and their default health. Separate switches and multipliers for player
hits, projectiles and explosions; whose attacks count (owner, trusted players, town members, creative
players); how long without being hit before healing starts; whether a destroyed turret drops its item
and keeps its level; and telling the owner when it's attacked. Maximum health per level is `health` in
`turrets/*.yml`.

### `critical`: critical hits (per type)
The switch, default chance and multiplier, whether healing turrets can crit, and the crit sound and
particles. Chance and multiplier per level are `crit-chance` and `crit-multiplier` in `turrets/*.yml`.

### `armor`: armor and shields (per type)
Leave it to the game (default), let the plugin calculate it (with adjustable armor strength and armor
and shield wear), or ignore armor entirely.

### `on-hit-effects`
Whether the type's on-hit effects apply (potions, fire, freezing, knockback, pulling), and whether they
apply when a shield blocks. Running commands as the console is also possible but **off by default**,
because such commands have full console rights (there is a per-second limit).

### `kills`: drops from mobs a turret kills (per type)
Item and experience drops, set separately for monsters, animals and other mobs.

### `damage-numbers`
Numbers float up on hits, crits, heals, misses, shield blocks and damage to turrets and drones; each kind can be
turned off. They can be limited to the owner and the mob or player hit. Their look is in `numbers` in
the language files.

### `animations`: turning heads
A "head" on top of the turret starts facing whoever placed it (snapped to 8 directions), turns to follow
its locked target (`turn-ticks`, default `4`), and after the target is gone for `idle-after-seconds` (default `3`)
turns back and sweeps from side to side around that direction (`sweep-degrees: 90` — 45° each side, `0` =
off — over `sweep-seconds: 8`). A turret that is turned off turns back there too and lowers its head (`off-pitch: 25`
degrees, `0` = stay level). `siege-pitch` (default `-35`) sets how far the siege turret raises its head to fire.
A turret only fires once its gun points at its target, and a drone once it faces it; until then nothing is used up.
Turning `enabled` off removes the head, and turrets then fire at once. The head's item and size are
`head` in `turrets/*.yml`. With `height: 1.65` and `scale: 1.0` (the default) the resource pack shows the bundled
turrets large, with armor that covers the block; the upper half can be right-clicked and shot too, and the turret can only be
placed with an open block above. Another height or size shows only the gun and its mount on the plain block. Players
without the pack see the block with the head's item on top.

`shots` sets what is seen around the guns: fire at the muzzle (`muzzle-flash`; its size is `effects.muzzle-flash` in
`weapons/*.yml`, players without the pack see a few of the game's flames, those with the `vanilla` pack none), and empty cases flying out of the machine-gun, rapid-fire and siege turrets and the
machine-gun drone (`casings`). Only players
with the `modern` resource pack see them. `max-casings-per-unit`, `max-in-air` and `view-distance` keep their number down.
Every machine-gun shot is a streak of light from the barrel to the target, with or without the pack: set
`effects.particle` in `weapons/machine_gun.yml` (`tracer`, `"tracer #RRGGBB"` for another color, a particle, or `NONE`).

`effects.muzzle-smoke` in `weapons/*.yml` puts puffs of white smoke at the muzzle instead, for units that fire with
compressed air (the rivet set).

### `muzzle-light`: shots light up what is around
In the dark, the shots of turrets, drones and guns light up the land around the muzzle: the bigger the gun, the brighter and the
farther (`effects.muzzle-light` in `weapons/*.yml`, `effects.shoot.light` in `guns/*.yml`, 0 to 15). A flashbang does the same where it goes off (`effects.explode.light`). It works without the
resource pack and never changes the world. `mode` is `STEADY` (on all the time a machine gun or another automatic gun fires, a
flash with every shot of the others), `PULSE` (automatic guns blink about three times a second), `EVERY_SHOT` or `NONE`. Players' computers redraw the land each time a light goes on or off,
so `EVERY_SHOT` costs weak ones the most; `view-distance` and `max-at-once` keep it down.

### `shop`: what is sold, and where
Which tabs the shop has (`tabs`), whether it opens anywhere or only at stores (`open-anywhere`), the stores
themselves (`stores`) and discounts for ranks (`discounts`). See [Stores and who may shop](#stores-and-who-may-shop)
and [Discounts](#discounts).

### `log`: the trade log
Whether purchases (`purchases`) and what admins hand out (`gives`) are written to `logs/`. Both are off by default. See
[The trade log](#the-trade-log).

### `drones`: drones on this server
Whether drones can be summoned here (`enabled`; players keep their drones on other servers either way), which worlds
they may be out in, whether a drone that was out comes back when its owner joins (`resume-on-join`), how far
you may go before a resting drone follows (`follow`), how often blows and
blasts on a drone count (`hit-cooldown-ticks`; every bullet does) and how much of a bullet's damage it takes (`bullet-damage`, 35%), the drone controller item (material, reach, how far a drone may be away, sounds, price), flying by hand (`pilot`).
A `stationary` drone can't be sent away; nothing is charged then. Also: how many drones may be out at once (`max-out`), groups given by
permission (`permission-groups`), the wait before a drone can be brought out again (`summon-cooldown-seconds`), the swap-hands key (`hotkey`), health and ammo warnings (`warnings`), the kill
message, whether drones set to attack players spare those who attacked nobody (`peacekeeping-default`), mobs left alone until
provoked (`spare-calm`), how long drones remember a fight (`guard.forget-seconds`, default `15`), what mobs do about
drones (`mobs`), drones on the ground (`ground`) and repairs (`broken-repair-share`, `repair`). The hit sound
(`hit-sound`, `hit-volume`, `hit-pitch`) and what a drone that breaks down shows (`on-destroy.effect`, `on-destroy.sound`)
work like the same keys under `health:`; `""` means no sound, and `effect: false` turns off the explosion and its
sound. See [Drones](#drones).

### `guns`: hand-held weapons

Guns on or off, friendly fire, the sound shooters hear on a hit (`hit-sounds`, on by default), explosions breaking
blocks, the most slow projectiles in the air, how hits hurt by body part, the magazine ammo bar (`ammo-bar`), the
wear master switch (`durability.enabled`), repairs (`repair.price-share`), holding two guns, how scopes zoom,
and the resource pack. `guns.worlds` lists the worlds guns work in, as a blacklist or a whitelist like
[`worlds`](#worlds): elsewhere they can't be fired, reloaded or aimed (`ironroost.arsenal.gun.bypass.world` is exempt).
See [Guns](#guns).

### `menus.yml`
Every page has the same parts: the thing it is about (or tabs) on top, the buttons or the list in the middle, and the
bottom row with back and main menu on the left, the page arrows in the middle and the page's own buttons on the right.

- `icons:` at the top lists the item of every icon the buttons share; change one there and it changes on every page.
- For each page: the glass panes of the top and bottom row (`header`, `footer`) and of all empty slots (`filler`), and
  the `background` players with the resource pack see.
- For each button: its slot (`slot`, from 0, 9 per row), its `icon` (and others for different states, for example
  `icon-max`, `icon-denied`) or an item of its own (`material`), `switch: true` for a line that is green when it is on,
  and `hidden: true` for buttons you don't want. Button text is under `menu:` in the language files.


---

## Menus and the shop

Players need one command: `/ars`. Everything else is in its menus (`/ars shop` and `/drone` are shortcuts into them).
Every page has a **back** button, which goes to the page you came from, and a **main menu** button.

**The first page** (`/ars`) leads to:

- **Your turrets**: every turret you have, with its world and coordinates, how far away it is and in which direction,
  its level, health and ammo. The nearest come first, then other worlds, then other servers sharing the database. A
  click writes the place in the chat, so you can still read it on the way. A turret's own menu opens by right-clicking
  its block.
- **Your drones**: bring one out, or open its page.
- **The shop**.
- **Settings**: switch all your turrets on or off, or change what they all shoot, at
  once; your trusted list; and whether you have the guns' resource pack.
- **Admin**, for those who may use something on it: give guns, turrets, drones and ammo; every player's turrets
  (teleport, remove, level, ammo, health); players' drones (unlock, lock, level, group); pardon a player; the
  plugin's status, the resource pack and reload. Each button needs the permission of the command that does the same.

Where a player who isn't online can be picked, a button asks for the name. Only `/ars migrate-storage` (console) has
no button.

**The shop** (`/ars shop`, or the shop button) has four tabs along the top. The open one has a green line, and the back button
goes to where you opened the shop from.

| Tab | Command | Sells | Price set in |
| --- | --- | --- | --- |
| Guns | `/ars shop guns` | Guns, and repairs the gun in your hand | `guns/*.yml` `shop:` |
| Turrets | `/ars shop turrets` | Level 1 turrets | `turrets/*.yml` `shop:` |
| Drones | `/ars shop drones` | Drone types | `drones/*.yml` `shop:` |
| Ammo | `/ars shop ammo` | Ammo for guns, turrets and drones | `ammo.yml` `shop:` of each kind |

`/ars shop` opens the first tab there is for you. The guns and drones tabs are hidden while guns or drones are
switched off (`guns.enabled`, `drones.enabled`); ammo stays on sale, because turrets use it too.

A turret is for sale when its file has a `shop:` section, for example:

```yaml
shop:
  enabled: true
  cost: {money: 150}
```

`cost:` takes money, items or both, like upgrade costs. A turret that doesn't fit in the inventory is dropped at the
buyer's feet. A price that can't be read, or money with neither an economy plugin nor [vouchers](#arsenal-vouchers), can't be paid: nothing is
ever handed out free by mistake. A disabled turret type, or one without `shop:`, isn't sold.

### Stores and who may shop

Server owners decide what the shop sells to whom, and from where. In `config.yml`:

```yaml
shop:
  tabs: {guns: true, turrets: true, drones: true, ammo: true}   # false = gone for everybody
  open-anywhere: false                                          # true (default) = /ars shop works anywhere
  stores:
    gun-store:
      tabs: [guns, ammo]
    drone-depot:
      tabs: [drones, ammo]
```

**Stores.** `/ars shop open <store> <player>` opens a store for a player. Have your NPC, sign or command block plugin
run it from the console, for example `ars shop open gun-store <name of the player who clicked>` (each plugin has its
own placeholder for the name). A store shows only its own tabs, and has no back or main menu button, so it leads
nowhere else; a store with one tab has no tab buttons either. The page of broken drones, reached from a store's drones
tab, leads back to that store.

**Only at a store.** With `open-anywhere: false`, `/ars shop` and the menus' shop buttons are gone for players, and
nothing is bought outside a store: no guns, turrets, drones, controllers or ammo, no `/ars drone buy`, and no repairs
of broken drones. Upgrades, repairing guns and turrets, and repairing a drone that is only hurt work as before.
Players with `ironroost.arsenal.shop.anywhere` (operators) still have the whole shop everywhere.

**Permissions**, for example with LuckPerms (everyone has the first three by default, so you take them away):

```
# no turret tab for new players
/lp group default permission set ironroost.arsenal.shop.tab.turrets false
/lp group member permission set ironroost.arsenal.shop.tab.turrets true
# a store for VIPs only
/lp group default permission set ironroost.arsenal.shop.store.vip-store false
/lp group vip permission set ironroost.arsenal.shop.store.vip-store true
# rockets for soldiers only
/lp group default permission set ironroost.arsenal.ammo.shop.rocket false
/lp group soldier permission set ironroost.arsenal.ammo.shop.rocket true
# let a moderator open stores for players
/lp user Steve permission set ironroost.arsenal.command.shop.open true
```

### Discounts

```yaml
shop:
  discounts:        # percent off, 0 to 100
    vip: 10
    mvp: 25
```

```
/lp group vip permission set ironroost.arsenal.shop.discount.vip true
```

A player with `ironroost.arsenal.shop.discount.<name>` gets that discount; with several, the highest one. Nobody has one
unless given, operators included. It lowers the **money** part of everything bought in the shop: guns, turrets, drones,
the drone controller, ammo and ammo bags. The menus show the discounted price, and that is what is charged. Items in a
price, upgrades and every repair (also repair prices worked out from shop prices) cost the same for everybody.

### The trade log

```yaml
log:
  purchases: true   # shop purchases, upgrades and paid repairs
  gives: true       # guns, turrets, ammo, drones, controllers, vouchers, levels and rounds handed out by admins
```

Each completed event is one line in `plugins/Ironroost-Arsenal/logs/YYYY-MM-DD.log` (UTF-8, the server's time zone); what was
refunded or cancelled isn't written. The columns are separated by tabs, with `-` where there is nothing:

time, `BUY` or `GIVE`, who did it (name and UUID, or `CONSOLE`), who got it (`GIVE` only), kind, item id, amount, level,
price paid (`BUY` only: `money=… vouchers=… items=…`, or `free`), store id.

The kinds are `gun`, `turret`, `drone`, `controller`, `ammo`, `turret-upgrade`, `drone-upgrade`, `turret-repair`,
`drone-repair` and `gun-repair` for `BUY`, and `gun`, `turret`, `ammo`, `drone`, `drone-unlock`, `controller`,
`vouchers`, `turret-level`, `turret-ammo` and `drone-level` for `GIVE`. For example, `grep "Steve" logs/*.log` shows
everything about Steve.

---

## Drones

A drone is a small flying head that stays beside its owner and works on nearby targets. Each drone type has its own
file in `drones/` (looks, flight, health, upgrades) and names a weapon in `weapons/`; every value can be
changed there. While you stand still, look around or take a few steps it stays where it is. More than 3 blocks from
where you stood it turns to you and comes closer by the shortest way; more than 9 blocks away it flies to your right and stays
there until you stop (`drones.follow` in `config.yml`). It flies around blocks, not through them. How a drone keeps its place beside you, and how fast and high it flies when it is sent somewhere, is under `flight:` in its file.

| Drone (`drones/`) | What it does | Ammo (`ammo.yml`, per shot) |
|---|---|---|
| `rivet` | A starter drone: slow, weak single shots; bought with iron and copper ingots | `iron-nugget` or `copper-nugget` (1) |
| `machine_gun` | Fast instant shots at one target | `rifle-round` (1) |
| `laser` | An instant laser beam every second or so | `energy-cell` (1) |
| `healing` | Heals you, players on your trusted list, your town and your pets (the most hurt first); whom, and whether you go first, is chosen in its menu. Others in the circle around whoever its beam is on get half; never attacks | `energy-cell` (1, every 4 seconds of healing at first) |
| `mortar` | A shell in a high arc to where the target stood; may shell-shock players | `heavy-shell` (1) |
| `faf_missile` | A missile that follows its target and explodes on it | `rocket` (1) |
| `shield_generator` | When you or a friend within 10 blocks of you is hit, it flies there and gives everyone it protects within 4 blocks 2 absorption hearts and Resistance I for 5 seconds, then rests 15 seconds (level 3: 12 blocks, 6 blocks, 4 hearts, 8 seconds, 11 seconds); whom it protects, and who goes first, is chosen in its menu | `energy-cell` (5) |

All seven ammo kinds are marked items (`/ars give <player> ammo <kind>` or `/ars turret giveammo <player> <kind>` gives
them); an ordinary item of the same
material doesn't count. A drone pays only for what really happened: a shot fired, a missile launched, a friend really
healed, a shield really given.

**Getting one.** Players buy drone types on the drones tab of the shop (`/ars shop drones`) at the price
in the type file's `shop:` section (100 by default, paid through Vault; without an economy plugin only item prices
work). An admin can also give one with `/ars give <player> drone <type>`, for offline players too: the change is
written to the database. A player who is online on another server is changed on that server.

**Upgrades and groups.** Six things about a drone go up on their own, each from level 1 to 3: power, fire rate, range, flight
speed, durability and ammo capacity. The upgrades button on the drone's menu page (or `/ars drone upgrade [type] [item]`,
the items being `power`, `fire-rate`, `range`, `speed`, `durability` and `ammo`) shows what each step changes and costs; all
of them together cost 3500 by default. The numbers, prices and permissions are under `upgrades:` in the type file; an item you
leave out can't be upgraded, and `levels:` in its place makes the drone go up as a whole. `groups:` gives a group its own
upgrades. A player is in the group an admin set with
`/ars drone group <player> <group>`, or in a group listed in config.yml `drones.permission-groups` whose
`ironroost.arsenal.drone.group.<group>` permission they have; a type without that group uses its `default` group.

**Menus.** Your drones are on [the main menu](#menus-and-the-shop) (`/ars`). On their page a left
click brings a drone out or puts it away and closes the menu, and a right click opens its page (ammo bay, upgrade, repair, targets,
attack mode). Right-clicking your own drone opens its page too, and sneaking and right-clicking puts it away (with a gun or
a drone controller in hand they do what they always do). `/drone` (or `/ars drone`) goes
straight to the page of the drone you are using: the one out, else the one you used last, else your first one, else
the drones tab of the shop. `/drone <subcommand>` is the same as `/ars drone <subcommand>`.

**Attack modes.** Each drone has an attack mode, switched with the attack mode button on its menu page or
`/ars drone mode [type] <alert|guard|hold>`:
- `alert` (default): attacks what the drone's target switches allow.
- `guard`: attacks only whoever the owner attacks and whoever attacks the owner or their drones.
- `hold`: attacks nobody, but stays with you; you can still lock it onto a target with the controller.

Whoever attacks you or your drone comes first, then whom you are attacking, then the nearest. A drone stays with its
target until it is dead, out of range or out of sight, and leaves it early only for someone who attacks you. A fight is
forgotten after `drones.guard.forget-seconds` (default `15`) without a new attack. Endermen, zombified piglins and
piglins are left alone until they are after someone or you fight them (`drones.spare-calm`).

The "attack players" switch has three positions: off, only players who attacked first or hold dangerous items
(`/ars drone target players first`; the rules are under `peacekeeping:` in `config.yml`), and all.

**More you can turn on or change.**
- Sneak and swap hands (F) to bring your last drone out or put it away (off by default: `drones.hotkey.enabled`; with
  `sneak: false` F does it without sneaking too).
- Warnings when a drone's health or ammo falls below set percentages (`drones.warnings`).
- `/ars drone repair` gives a hurt drone its health back at once for a price per health point (off by default: `drones.repair`).
- `/ars drone move` brings a parked drone to you.
- Prices for parking, sending a drone after its target and switching drones (`costs:` in a type file; free by default).
- `drones.max-out` limits how many drones can be out on the server at once (`ironroost.arsenal.drone.bypass.limit` ignores it).
- `drones.summon-cooldown-seconds` makes players wait after summoning or putting away a drone before bringing one out
  again, also when switching (off by default; drones that come back on their own don't wait;
  `ironroost.arsenal.drone.bypass.cooldown` ignores it).
- `commands: on-kill:` in a type file runs console commands when the drone kills something (needs `commands` turned
  on in config.yml).

**Using it.**
1. Put the ammo kind the type takes into the drone's ammo bay (`/drone`, then the ammo button), or carry it and run
   `/ars drone load`. `/ars drone unload` takes the infinite ammo box back out (and
   the ammo, with `ammo.take-out: true` in `config.yml`). A drone with no ammo stops working.
2. `/ars drone activate <type>` summons it. It follows you, attacks monsters within range and only attacks players if
   you turn that on with `/ars drone target players on` (and PvP is allowed there). The healing drone looks for hurt
   friends instead, and the shield generator waits until you or a friend is hit.
3. `/ars drone park` leaves it hovering where it is; run it again to have it follow you. `/ars drone deactivate` puts it
   away. A parked drone stays put when you upgrade it, but follows you again if you teleport far (16 blocks or more) or
   to another world, or if the chunk it is in unloads.

**Drone controller** (in the drone shop, or `/ars drone controller [player]` for admins). In your main hand it reaches 48
blocks:
- Right-click to fly the drone you have out by hand, or open the list of your drones when none is out.
- Sneak and right-click to open the drone's page. A right click does so too if you can't fly this one by hand.
- Left-click a mob or player to lock on: the drone flies to half its range from them and attacks nobody else. A healing
  drone heals that one, whatever creature it is, and a shield drone stays beside them, gives them a shield, and another whenever they
  are hit again. The switches for target groups and for whom the drone protects don't matter then; the trusted list, protected
  land and PvP rules still do.
- Left-click a block: the drone lets go of its target, flies there and stays, as high over the ground as it flies beside you.
- Left-click the air: the drone comes back to you.

A drone that follows you is as fast as you are. Sent somewhere, and on its way back, it flies at its own speed: a new
shield drone 9 blocks a second, machine gun 8, laser and healing 7, missile 6, mortar 4.5 (a player sprints 5.6). A target it
gets no nearer to for 5 seconds (`lose-seconds`) got away, and the drone comes back; if it can't catch up with you either, it
is put beside you.

With the resource pack, an arrow only you can see floats over the target: red for one to attack, green for one to heal, blue
for one to shield. A place you send the drone to has a red one until shortly after it got there. The vanilla style shows a small
target block instead; without the pack the target has a ring of dots. The drone comes back by itself when the target is gone, or when it or its target
is more than 64 blocks from you. It flies around and over small obstacles but doesn't find its way through buildings; if
it can't get there it stays as near as it can. The settings are under `drones.controller` in `config.yml`.

**Flying it by hand.** With a controller in your main hand, press **Pilot** on the page of the drone you have out, or
right-click. You look out from the drone and steer it yourself; a figure with your skin and gear stands where you were.
- Move with your movement keys, jump to rise, sneak to sink. Let go, then hold right-click to fire where you look: no target is needed, and
  every shot uses ammo. Left-click locks the missile drone
  onto whom you look at, who gets the red arrow; without a lock its missiles fly straight. Swap hands (`F`) brings you back, and the drone flies home.
- The line above your hotbar shows how far away what you look at is, and how far your weapon reaches; it turns red when that is
  too far. Bullets end there with a small spark, missiles and mortar shells explode there.
- The healing drone fires its beam wherever you look, for as long as you hold right-click. It heals whomever it meets, monsters
  too, and gives everyone hurt around them half as much, but not monsters or those you are fighting. Point it at the
  figure of yourself to heal yourself.
- The shield drone gives a shield to every player and animal within reach of it (4 blocks when new), but not to monsters or those
  you are fighting. Fly in among them first. With nobody there, nothing happens and nothing is used.
- Its weapon reaches twice as far as on its own. Its speed, damage, fire rate and ammo are the same as ever. The trusted list, protected land and PvP rules still count, the target
  switches don't. By hand it also hurts other players' turrets and drones.
- You are back in your body at once when it is hurt, when the drone breaks, loses its power or gets more than 128 blocks away, or
  when you are teleported. What hits you at the drone hits the drone.
- You need to stand on the ground, and it takes 5 seconds after you were hurt before you can start.
- With the resource pack you look through the frame of the drone's lens. It turns red when the drone is almost too far away or
  has a quarter of its health or less left.

The settings are under `drones.pilot` in `config.yml`; `pilot:` in a file in `drones/` switches it off for one type, and sets
the damage, range and spread of its shots by hand. The permission is `ironroost.arsenal.drone.pilot`.

**Sounds.** A drone is heard within 16 blocks when it is brought out or put away. While you
fly a drone by hand you hear its rotors: with the `modern` pack they hum higher the faster it goes, with `vanilla` or no pack
it is the soft hum of a beacon. With the pack the menus sound like a tablet when they open, close and are clicked, and buying in the shop has a chime. Everything is under `sounds`
in `config.yml`.

**What can hurt it.**
- Other players can hit a drone where PvP is allowed (by hand, with arrows and other projectiles, and with guns), and so can
  mobs. A hit takes off its real damage, at most one every half second, plays a sound and floats the damage above the drone.
  By default a mob strikes back at a drone that shot it; `drones.mobs` can also make monsters go for every drone they see
  (`hostile`) or have mobs leave drones alone (`ignore`). Piglins, hoglins, wardens and breezes never go after a drone, though
  their hits count.
- While it has nothing to shoot, a drone gets health back every 10 seconds, and twice as fast in its bay
  (`drones.stored-regen`). Firing doesn't wear it down.

**Broken drones.** At zero health a drone breaks down: it bursts with an explosion you can see and hear (looks only: nothing
is damaged) and falls to the ground, where it lies and smokes. You are told where, and your list of drones shows it, too. It
keeps its upgrades and its ammo, and its place in your bay is free. Right-click it to pick it up as an item
(`drones.ground.who-can-pick-up`: its owner, also players on their trusted list (the default), or everyone); it stays there until
somebody does, also after a restart, unless `wreck-hours` says otherwise. With it in your inventory, open **Repair broken
drones** in the drone shop. That costs half of what the drone cost so far, its price and its upgrades
(`drones.broken-repair-share`), and gives you a whole drone as an item. Whoever pays owns it.

**Drones as items.** Your bay holds one drone of each type; others you can keep as items.
- **Take out as an item** on a drone's page takes it out of the bay with everything in it. Buying a type you already have gives
  you an item, too.
- Right-click the air with the item: the drone goes into your bay, if you have none of that type there.
- Right-click a block: the drone stands there for show, until somebody who may picks it up with a right click. It doesn't burn
  or vanish. Each player can stand 10 on the ground of a server (`drones.ground.placed-per-player`), not on land where they
  can't build.
- One that is thrown away or dropped at a death stands where it lands, for anyone to take. Only the void destroys it.
- Admins give one with `/ars drone item <player> <type> [level]`.

**What else happens to it.**
- A drone goes away when its owner leaves, dies or enters a world drones aren't allowed in. With `resume-on-join` it
  comes back when the owner joins again, also on another server that shares the database.
- Damage a drone deals counts as the owner's attack: protection plugins treat it like the owner hitting the target,
  kills are credited to the owner, and mobs it hits turn on the owner. The death message names the drone.
- `/ars trust <player>` puts someone on your trusted list: your drones never shoot them or their pets,
  the healing drone heals them and the shield drone protects them. The same list counts for your turrets and guns.
- Mortar shells and missiles deal the plugin's own damage where they explode, to everyone the drone may hurt
  there (checked again at the blast). The server's own explosion is only used when `break-blocks` or `set-fire` is
  turned on in the weapon file, and then it hurts nobody.

## Guns

Players can carry hand-held guns, grenades and stim injections. Each one is an item with its
own file in `guns/`, and its rounds are kept on the item itself, so nothing about guns is stored in the database. The
guns use the same ammo list (`ammo.yml`), protection rules, shop menu and money settings as turrets and drones.

### The weapons

| Weapon (`guns/` file) | What it does | Rounds | Ammo | Durability |
| --- | --- | --- | --- | --- |
| Assault Rifle (`rifle`) | Fully automatic, F switches to single shots, 1.5x scope | 30 | `rifle-round` | 3000 |
| Pistol (`pistol`) | Single shots, can be held in both hands | 7 | `pistol-round` | 1500 |
| Rivet Gun (`rivet-gun`) | A starter gun that fires with compressed air: single shots, short reach. Costs iron and copper ingots | 9 | `iron-nugget` or `copper-nugget`, also mixed | never wears out |
| Revolver (`revolver`) | Six heavy rounds loaded one at a time; a bullet can glance off a wall once; can be held in both hands | 6 | `pistol-round` | 1000 |
| Submachine Gun (`smg`) | Fully automatic, F switches to bursts | 32 | `pistol-round` | 3000 |
| Pump Shotgun (`shotgun`) | Ten pellets a shot, loaded one shell at a time (firing stops the reload) | 8 | `shotgun-shell` | 800 |
| Marksman Rifle (`marksman-rifle`) | Three-round bursts, F for single shots; a bullet goes through up to two creatures | 15 | `rifle-round` | 1500 |
| Sniper Rifle (`sniper`) | Single shots; each left click zooms further (1.5x, 4x, 10x), and a shot zooms back out | 5 | `rifle-round` (4/shot) | 500 |
| Light Machine Gun (`lmg`) | Fully automatic with a large belt | 100 | `rifle-round` | 4000 |
| Rocket Launcher (`rocket-launcher`) | A rocket that explodes where it lands | 1 | `rocket` | 100 |
| Guided Missile Launcher (`guided-launcher`) | Locks onto somebody or a place 10 to 96 blocks away, then its missile finds the way by itself; F switches between coming down from above and flying there in a low arc. See [below](#the-guided-missile-launcher) | 1 | `rocket` | 30 |
| Hand Grenade (`grenade`) | Thrown; bounces and goes off after a fuse | one per item | none | — |
| Cluster Grenade (`cluster-grenade`) | Thrown; throws out small bombs that go off a second later | one per item | none | — |
| Flashbang (`flashbang`) | Thrown; blinds the players who see it go off within 24 blocks (turn away and you keep your sight; `explosion.sight`) and makes everyone within 8 blocks dizzy and slow, except behind a wall. Mobs there stand still for up to 5 seconds and forget their target (`explosion.daze-mobs`; not the ender dragon, the wither and the warden), and enemy drones lose theirs (`explosion.daze-drones`). No damage | one per item | none | — |
| EMP grenade (`emp-grenade`) | Thrown; a pulse that passes through walls shuts down enemy turrets and drones within 10 blocks for 15 seconds (`explosion.pulse`; 0 seconds = until their owner turns them on). Drones drop to the ground unharmed. Vexes and allays without a name tag die, and sculk shriekers never summon a warden again. Anti-air turrets can shoot it down first (`intercept.hits.emp`). No damage to players | one per item | none | — |
| Airstrike Marker (`airstrike`) | Thrown; calls in two waves of bombs around where it lands | one per item | none | — |
| Stim Injection (`stim`) | Heals you at once and gives a short regeneration and speed; nothing happens at full health | one per item | none | — |

**How hard they hit.** The fast guns do little a shot, the slow ones a lot. Damage to the body at close range (2 = one heart),
before armour and without the time to reload; a turret of level 1 / 2 / 3 or a drone is there for comparison:

| | Damage a shot | A second |
| --- | --- | --- |
| Submachine gun / rifle / light machine gun | 4.5 / 7 / 5 | 63 / 70 / 60 |
| Pistol / revolver | 9 / 18 | 30 / 30 |
| Marksman rifle | 3 x 12 | 45 |
| Shotgun | 10 x 5 | 71 |
| Sniper rifle | 36 | 24 |
| Rocket launcher | 20, and 30 for the blast | - |
| Guided missile launcher | 40, and 30 for the blast | - |
| Machine-gun turret | 2.5 / 3 / 3 | 13 / 20 / 30 |
| Anti-air turret, gun | 0.75 / 1.125 / 1.625 | 13 / 20 / 31 |
| Anti-air turret, missiles | 12 / 16 / 22, in a small area | 4 / 6 / 11 |
| Rapid-fire turret | 5 / 6 / 7, in a small area | 8 / 12 / 17 |
| Siege turret | 20 / 28 / 36, in a large area | 6 / 9 / 14 |
| Machine-gun drone | 1.3 / 1.5 / 1.7 | 7 / 10 / 17 |
| Laser drone | 5 / 7 / 9 | 5 / 8 / 12 |
| F&F missile drone | 16 / 22 / 30 | 4 / 6 / 10 |
| Mortar drone | 12 / 16 / 22 | 3 / 5 / 7 |

Every value (damage, fire rate,
spread, recoil, magazine, reload time, scope, sounds, price) can be changed in the weapon's file, and a copy of a file
with a new name is a new weapon. A wrong value is reported and a safe one used instead. A file that can't be used as
written (an unknown ammo kind, two actions on one key) stops the reload like any other file, and the guns keep the
settings they had (see [Where the files are](#where-the-files-are-and-how-to-edit-them)).

### Controls

| Key | With a gun |
| --- | --- |
| Right click | Fire (hold it for automatic fire); throw a grenade; use a stim; hold it to lock on with the guided missile launcher |
| Left click | Aim down the scope (click again to zoom out; the sniper rifle zooms in three steps); fire the guided missile launcher once it has locked on |
| Drop key (Q) | Reload. Grenades and stims have no reload, so Q drops them as usual |
| Swap-hands key (F) | Switch fire mode, only on guns with more than one (assault rifle, submachine gun, marksman rifle, guided missile launcher) |

Each weapon file can move these to other keys (`shoot.trigger`, `scope.trigger`, `reload.trigger`,
`shoot.mode-trigger`, `reload.ammo-trigger` for switching between ammo kinds with sneak + F). A file that puts two
actions on one key is refused. Switching ammo kinds empties the magazine and gives back the rounds you loaded as
items; the full magazine a new gun comes with can be fired but is not given back.

<a id="the-guided-missile-launcher"></a>
**The guided missile launcher.** Hold the right mouse button on somebody or on a place: the launcher is raised and
beeps get faster for 2 seconds until the lock is there and a red arrow marks it. Left click then fires; a left click before
that does nothing. Letting go of the right button calls the lock off without firing (the server notices 0.1 to 0.3 seconds
later, more with a high ping), and so do looking elsewhere or a wall in between for more than half a second. After a shot, let
go before you lock on again. The missile is pushed out of the tube, lights its motor and flies on by itself, even if you turn
away. Coming from above it climbs to about a third of the distance (30 blocks at most, `guided.top-height`), then dives at
about 60 degrees without slowing down. Directly it arches a little, 7 blocks at 96 and hardly at all when near
(`guided.direct-arc`), and flies straight where a roof is in the way of that arc. It explodes at whatever it meets first, a roof over the target
too, and enemy anti-air turrets can shoot it down. A player who is being locked onto hears an alarm (`guided.warn-target`).
You can't lock onto those you couldn't shoot (friends, no-PvP areas). Everything is under `guided:` in the gun's file, which any
gun file with an explosion can have.

**Guns and the drone key.** If the server turns on the drone key (`drones.hotkey`), it is sneak + F. A gun with only
one fire mode leaves F alone, so the drone key works as before while holding it. With the assault rifle, submachine gun
or marksman rifle in hand, sneak + F switches the fire mode instead; switch to another item to use the drone key.

**Two guns at once.** The pistol and the revolver can be held in both hands (`dual-wield: true` in their files; any
gun file can set it). Put the second gun in your off hand from the inventory, because F doesn't move guns between
hands. Then right click fires the main hand's gun, left click fires the off hand's gun, Q reloads both, and neither
can aim. `guns.dual-wield.enabled: false` in `config.yml` turns this off for the server.

### Ammo, durability bar, wear and the gun shop

Guns load ammo items from the shared `ammo.yml` list (see [`ammo`](#ammo)). Each item is 1 round; a gun file can
set `reload.ammo-per-shot` (1 to 64) when one round in the magazine takes more than one item (the sniper rifle takes
4 `rifle-round` items per round). A gun with several kinds in `reload.ammo` changes kind only when empty, unless
`reload.mix-ammo: true` lets them share the magazine (the rivet gun); its rounds then can't be turned back into items. Carrying an `infinite-box` reloads guns without using ammo items, and
guns also load from an ammo bag or crate the player carries.

Players buy guns, ammo and repairs on the guns and ammo tabs of [the shop](#menus-and-the-shop) (`/ars shop`;
`/ars gun shop` still opens the guns tab). Item and shop tooltips show longer descriptions with live numbers read
from the loaded config (damage, fire rate, magazine, ammo, durability, etc., and the same for turrets and drones).
Ammo stays on sale while guns are switched off. Prices are set
in each gun file's `shop:` and each ammo kind's `shop:` and can be money, items or both. Money needs an
economy plugin with Vault or [arsenal vouchers](#arsenal-vouchers); without either the money prices can't be paid and item prices still work. Money from the shop goes to
`money.income-account`, like the other shops. A gun file can also take money instead of ammo items (`ammo: money` and
`reload.money-per-round`), or need no ammo at all (`ammo: none`); that money follows the same `money` settings
(`enabled`, `whole-amounts`, `income-account`).

**Ammo bar.** A gun item's durability bar shows rounds left in the magazine (full green when full, empty when empty;
items without a magazine such as throwables and stim show no bar). `guns.ammo-bar.enabled` (default `true`)
switches it; `update-ticks` (default `1`) and `update-ticks-without-pack` (default `20`, to avoid hand bobbing)
control how often it updates while firing. With `delivery: none` and a merged server pack, set
`guns.resource-pack.assume-loaded: true` so everyone gets live updates.

**Wear and repair.** `guns.durability.enabled` (default `true`) is the master switch for gun wear; when `false`, no
gun wears out, worn guns still fire and repair is hidden (stored wear is kept if switched back on). Guns with a
`durability:` in their file (the bundled defaults are in the table above; `0` = never wears) lose one point a use,
stop firing at 0 and are never destroyed. Players repair them in the shop or with `/ars gun repair`. By default a full
repair costs `guns.repair.price-share` (`0.5`, half the gun's shop money price, proportional to missing wear); a gun
file can override this with `repair-price:`, and guns without a shop money price fall back to
`guns.repair.money-per-health` (`0.05` per point).

### The resource pack (gun models and sounds)

The optional pack adds models for 16 handheld weapons, seven turrets and seven drones, plus original mono
Vorbis effects. Use a vanilla client with the default `custom-model-data` mode. No client mod is required.
The opt-in `item-model` mode leaves unit heads in their vanilla form and requires the pack for custom gun models.

Each player hears either the pack's sounds or vanilla ones, never both, for guns, turrets and drones alike. The game
doesn't tell the server which packs a player installed, so with `delivery: none` players say so themselves: they are
asked once in the chat, the first time they hold a gun, and can change the answer in the settings menu
(`/ars` → Settings). It is saved in the database, so it is remembered on every server that shares it. If everyone gets the
pack with your own server pack, set `guns.resource-pack.assume-loaded: true` and nobody is asked. When Ironroost-Arsenal
sends the pack, it goes by whether the download worked. Models, menu pictures and names always follow the pack by themselves.
Custom sounds in weapon or unit files are left untouched.

**Styles.** A pack style decides how everything looks, sounds and reads; the weapons work the same in all of them.
Two are bundled: `modern`, present-day military gear, and `vanilla`, crossbows, dispensers and golems made of the
game's own blocks. You can add your own. The server writes one zip per style,
`plugins/Ironroost-Arsenal/resourcepack/Ironroost-Arsenal-pack-<style>.zip`, again on every start and `/ars reload`; each release has
them attached too. Every player can install the style they like.

**Names come from the pack.** The server itself only uses neutral names such as "Auto Weapon" or "Standard Ammo".
A pack replaces the names and descriptions of weapons, ammo, turrets, drones and the drone controller in menus, messages and on items, in the
language each player set in Minecraft (English and Traditional Chinese are included; Simplified Chinese and Hong Kong players read the Traditional Chinese): the same item reads "Assault
Rifle" with `modern` and something else with another style. You can change the neutral texts in `lang/`. A `display-name` or
`lore` you set in a weapon, turret, drone or ammo file is shown to everyone as written, whatever pack they have. Placeholders and
other plugins that only take plain text get the neutral names.

**The menus** get the style's own background and button pictures. Players without the pack see the same layout with
ordinary items. A button whose item you changed in `menus.yml` shows your item to everyone.

**A style of your own** is a folder `plugins/Ironroost-Arsenal/resourcepack/styles/<id>/` with pack files and a `style.yml`
(`title`, and `based-on: modern` to fill in whatever the folder lacks). It gets its own zip on the next `/ars reload`.

**Players install it themselves.** By default (`delivery: none`) Ironroost-Arsenal sends no pack and opens no port. Give
players the zip; each one puts it in Minecraft: **Options → Resource Packs → Open Pack Folder**, drops the zip there,
and moves *Ironroost-Arsenal* to the selected packs. The guns are built for players with the pack, but everything works
without it:

- Players without the pack see each weapon as a vanilla item (an iron spear for the assault rifle, a wooden spear
  for the pistol, a fire charge for the grenade and so on; the pistol and the revolver share one, as do the two
  rifles), read the neutral names and hear vanilla sounds.
- Players with the pack see the gun models, and hear its sounds once they said they have it.

Other ways to deliver it (`guns.resource-pack` in `config.yml`; `theme` is the style the server sends, `vanilla` unless
you change it). A pack the server sends lies above the player's own packs, so everyone gets that style until they switch
it off for themselves:

| `delivery` | What happens |
| --- | --- |
| `none` (default) | Nothing is sent. Players install the zip, or you merge its files into your server's own resource pack |
| `url` | You upload the zip where players can download it directly and set `url`; it is sent to players when they join |
| `self-host` | Ironroost-Arsenal serves the zip from a small web server on `self-host.port` (8163); open that port, and behind Velocity or BungeeCord set `public-address` |

**The server sends `vanilla`, players may choose another.** To give everybody the style without modern guns and still
let players use a pack of their own:

1. Leave `theme: vanilla`, and choose `delivery: self-host`, or upload `Ironroost-Arsenal-pack-vanilla.zip` and choose
   `delivery: url`. Leave `required: false`.
2. Don't merge the pack into your own server resource pack: the game shows both next to each other, and a merged pack
   can't be switched off by itself.

A player who wants another style, such as `modern`:

1. Downloads its zip from the plugin's release page and puts it on in **Options → Resource Packs**.
2. Switches **Server resource pack** off in the settings menu (`/ars` → Settings). The server takes its pack back and
   doesn't send it to them again, on every server that shares the database, until they switch it on again.

With the companion mod it is enough to choose the style in **Options → Resource Packs**, as long as the mod's packs are the
same as the server's (same version, no `overrides/` of yours); otherwise use the switch too. A style only changes what that player sees,
hears and reads. A player who answers **No** when the game offers the server's pack sees their own pack too, but refuses every
pack of the server and hears vanilla shots until they switch it off as in step 2. Someone who switches the server's pack off without a pack of their own sees plain items and hears no shots.

> **For server owners.** Mojang reportedly asked a server to remove its guns in 2023
> ([PCGamesN](https://www.pcgamesn.com/minecraft/bans-guns)). By default Ironroost-Arsenal only sends players the `vanilla`
> style: crossbows, dispensers and other contraptions made of the game's own blocks, without the looks or names of modern
> guns. The `modern` style is optional. Players download and install it themselves, and it only changes their own screen.
> Whether you send or recommend `modern` is your decision; check for yourself that your server follows the
> [Minecraft usage guidelines](https://www.minecraft.net/en-us/usage-guidelines). Ironroost-Arsenal isn't affiliated with
> Mojang or Microsoft, and using it is no guarantee that your server follows their rules.

Files you put in `plugins/Ironroost-Arsenal/resourcepack/overrides/` replace the files of `modern` with the same path, or add new
ones; `overrides-<style>/` does that for another style. `/ars gun pack status` shows the zip, its SHA-1 and, when Ironroost-Arsenal sends the pack, whether each player loaded
it; `/ars gun pack rebuild` builds it again (and sends the new one when it changed).

**Holding a gun.** Others (and you in F5) see a gun held forward at the hip, and the arm follows where you look up and
down. The game does this for spears, so the bundled guns are spears underneath, without their attacks. With another
`item.material` in a gun's file the arm hangs down, and the pack's gun then points up too far. The guided missile launcher,
which can only be fired aimed, is no spear: it is carried in a lowered hand, muzzle to the ground, until it is aimed.

**Shots leave the muzzle.** What a bullet hits is decided from the shooter's eyes, but it is seen as a dot of light that
flies from the muzzle to the hit, and a rocket starts there too. The shooter sees it leave the gun on their screen (at the
game's default field of view, and also in F5), the others the gun in the shooter's hand. `shoot.projectile.trail` in a
gun's file is `tracer`, `"tracer #RRGGBB"` for another color, a particle such as `crit`, or `""` for nothing; a rocket's is `motor`, a flame and a line of smoke;
`effects.shoot.muzzle` is about how many blocks the muzzle is from the shooter.

**Aiming pose** (`guns.aim-pose`, on by default). While you aim, others (and you in F5) see you hold the gun out in
front with both hands, like a loaded crossbow. Your own first person view stays the same, and an item in your off hand
isn't shown until you stop aiming. The gun then uses the pack's `<model>_raised` model; a gun model of your own needs one
too. Clicking with a gun no longer swings your arm (a melee weapon of your own still does).

**Models that change with what you're doing** (`state-models`, off by default). With it on, the gun in hand shows
another model while it is being reloaded, aimed (only with `aim-pose: false`), empty or carried sprinting (the pack has 36 of these for the bundled
weapons). It is off because each change rewrites the item in hand, and players without the pack then see their hand
bob every time. Turn it on if every player has the pack. `model-mode: item-model` gives guns the pack's model directly,
so players without the pack see a missing-model cube; keep the default `custom-model-data` unless the pack is
required.

### Scopes and zooming

`guns.zoom.method` sets how scopes zoom. With `auto` (the default), Ironroost-Arsenal zooms through
PacketEvents if it is installed (up to 10x, no slowdown) and otherwise
slows the player down a little to zoom (at most about 1.8x, so the sniper rifle's 4x and 10x steps stay at that).
`/ars status` lists the scopes the current method can't reach. Scopes that ask for night vision get it while zoomed
(`guns.zoom.night-vision: false` turns that off).

### The companion mod for players

Players can install the optional Fabric mod [Ironroost-Arsenal Companion](companion-fabric/README.md). It has the resource
pack built in and adds a reload key, FPS controls, smooth zoom and recoil and a HUD. There is nothing to set up on the
server: the plugin notices the mod when a player joins and writes a line to the log. Good to know:

- The mod, the resource pack and the plugin belong together: use the same version of all three. If you run a
  development build, give your players its mod yourself, since the public download is the final version.
- The mod starts with the `vanilla` style. Players choose `modern` themselves in Options → Resource Packs.
- Everybody else plays as before. Damage, ammo and hits are always worked out by the server.
- For players with the mod, their own game carries out the recoil and the zoom, so a changed client could leave the
  recoil out. Their scopes reach every step and don't slow them down, with or without PacketEvents.
- With the mod's FPS controls a right click on a door or a chest opens it, even where a gun's `cancel.block-interactions`
  stops shots from doing so. Protection plugins still decide.

### Things to know

- **Stims and healing plugins.** A stim that heals calls the server's healing event (`EntityRegainHealthEvent`) before
  it is used up, so a plugin that blocks healing in combat can stop it. The player then keeps the stim, gets none of
  its effects and sees a message.
- **Piercing and glancing bullets cost more.** `pierce.entities` (up to 32) and `ricochet.max-bounces` (up to 16) in a
  gun file make each bullet travel further and check more. The bundled marksman rifle (2 creatures) and revolver (1
  bounce) are fine; high values on an automatic gun, with many players firing, can slow the server.
  `max-projectiles-in-air` (200) doesn't help here, because it only counts things that fly slowly enough to be seen:
  rockets, grenades and guns with `projectile-speed` under 60. When that many are in the air, a rocket or grenade
  isn't fired; slow bullets wait their turn instead, and only once as many wait as fly is a shot not fired. A shot that
  isn't fired uses nothing.
- **Friendly fire** is off: guns don't hurt the shooter's town, nation or allies (Towny) or land members (Lands),
  players on the shooter's trusted list, or the pets of the shooter and those friends (`guns.friendly-fire`).
  Which town and land relations count is set by `towny.protect-*` and `lands.protect-*`, the same switches turrets
  and drones use. Scoreboard teams aren't checked by Ironroost-Arsenal. Guns never hurt players where PvP is off, through the
  same protection hooks as turrets; a grenade or rocket fired from a no-PvP area hurts no player wherever it lands.
- **Guns against turrets**: a bullet that hits a turret does a tenth of its damage at that distance
  (`health.from-guns`), so explosives are the way to take turrets down. A melee weapon counts as a hit by hand (`health.from-players`), and a
  blast that does damage as an explosion (`health.from-explosions`), whether or not it breaks blocks; a rocket that hits
  the turret itself also does its direct damage, and the bomblets of a cluster grenade do less (`turret-damage`). All count in the
  shooter's name, so `health.who-can-damage` spares the owner's own turrets and peacekeeping turrets remember the attack.
- **Explosions don't break blocks** unless you turn on `guns.block-damage`. Then a block only breaks where the thrower
  may build, containers never break, and each gun file says when the blocks come back.
- **Several servers.** Guns travel with the player's inventory (HuskSync and similar plugins). Ironroost-Arsenal writes the
  rounds onto the gun when the player stops firing, switches items, opens an inventory or leaves, and starts before
  HuskSync so the rounds are saved first.
- **Don't install WeaponMechanics on the same server**: both would react to the same clicks and keys. `/ars status` warns when it is
  there.
- `guns.enabled: false` switches guns off for the server; gun items stay as they are and work again when it's back on.
- A bundled gun file you delete isn't put back.

---

## Storage and several servers

Out of the box Ironroost-Arsenal keeps its data in one file, `plugins/Ironroost-Arsenal/data/ironroost.db` (SQLite). Nothing
else needs to be installed and there is nothing to set up.

To have **several servers behind a proxy** (Velocity or BungeeCord) share turrets, drones and player data, use a
MySQL or MariaDB database instead. Nothing is installed on the proxy.

1. Create a database and a user for it on your MySQL or MariaDB server.
2. On **every** server, in `config.yml` under `storage:`, set `type: mysql`, fill in the `mysql:` connection
   settings, and give each server its own `server-id` (for example `lobby`, `survival`).
3. Copy the same `ammo.yml`, `weapons/`, `turrets/`, `drones/` and `guns/` to every server. A server whose files
   differ from the others says so in the console and in `/ars status`.
4. Restart the servers.

How sharing works:

- A turret belongs to the server it was placed on. Only that server loads and changes it; the others can see it
  in the database.
- A player's own data (drones, their ammo and the trusted list) can only be changed by the server the player is on. When a
  player moves, the new server waits until the old one has saved (usually a moment). If that takes longer than
  `storage.lease.wait-seconds`, the player is told their data is still being synced.
- If a server crashes, its players can carry on on another server after `storage.lease.seconds` (30 by default).
  Changes from at most `autosave-seconds` (5 by default) before the crash can be lost, such as ammo just used.
- Two running servers can't use the same `server-id`. A server that starts while its `server-id` was in use until
  a few seconds ago (typically a crashed server that a hosting panel restarts at once) waits up to
  `storage.lease.seconds` to see whether the other one is still running: if its entry isn't renewed, this server takes
  over and starts; if it is, this server refuses to start and says why. The wait holds up the server's start.
- When the database stops answering, changes wait and are saved as soon as it is back. If too many wait
  (`storage.write-queue-limit`), new turrets can't be placed until it catches up. Taking ammo out of a turret
  waits too (the turret is saved without the ammo before you get it). If the server stops while the database
  is still down, the waiting changes are kept in `data/pending-writes.dat` and written at the next start; a
  change something newer overtook meanwhile (another server, an admin) is not forced over it. If that file is
  damaged, Ironroost-Arsenal doesn't start (loading without those changes could undo ammo already taken out); move the
  file out of the data folder to start without them. A file kept for another database (the `storage` settings or the
  table prefix changed meanwhile) is not written into this one: it is kept as `data/pending-writes.dat.other-storage-<time>`
  and the console says how to write it.

**Moving from SQLite to MySQL.** With nobody online, run `/ars migrate-storage sqlite mysql <server-id>` in the
console. It copies everything into the (empty) MySQL database set in `storage.mysql`, with this server's turrets
belonging to `<server-id>`. Then set `type: mysql` and `server-id: <server-id>` and restart. The SQLite file is
kept. Don't let anyone join between the copy and the restart: the server is still on SQLite then, and what changes
there is not in the new database. Nothing is copied while changes are still waiting to be saved.

Storage settings are only read at start: `/ars reload` never switches databases. If they are wrong (for example
SQLite with a `server-id`, or a database that can't be reached), Ironroost-Arsenal doesn't start and the console says
what to fix, rather than starting with an empty database.

---

## Commands

The main command is `/arsenal`, shortened to `/ars`. `/ars help`, `/ars turret help`, `/drone help` and tab
completion offer the commands of the first two tables below, each to those who may use it. The older commands in
the third table still work as before; menus do the same things.

**For players**

| Command | Use | Permission (default) |
| --- | --- | --- |
| `/ars` or `/ars menu` | Open the main menu, which leads to everything else | everyone |
| `/ars shop [guns\|turrets\|drones\|ammo]` | Open the shop, on that tab (no tab = the first one) | `ironroost.arsenal.shop.use` and `ironroost.arsenal.shop.tab.<tab>` (everyone); with `shop.open-anywhere: false`, `ironroost.arsenal.shop.anywhere` (OP) |
| `/drone` or `/ars drone` | Open the page of the drone in use (`/drone …` = `/ars drone …`) | `ironroost.arsenal.drone.use` (everyone) |
| `/ars turret` | List your turrets (from the console: the turret help) | `ironroost.arsenal.turret.command.list` (everyone) |
| `/ars help` | List the commands you can use | everyone |

**Turrets, drones and administration**

| Command | Use | Permission (default) |
| --- | --- | --- |
| `/ars give <player> <gun\|turret\|drone\|ammo> <name> [amount]` | Give a gun, a turret, a drone type (unlocks it, no amount) or ammo | the permission of the older command for that kind: `ironroost.arsenal.gun.command.give`, `ironroost.arsenal.turret.command.give`, `ironroost.arsenal.drone.command.unlock`, `ironroost.arsenal.turret.command.giveammo` or `ironroost.arsenal.gun.command.giveammo` (OP) |
| `/ars shop open <store> <player>` | Open a [store](#stores-and-who-may-shop) for a player, who must be allowed to use it | console, command blocks, or `ironroost.arsenal.command.shop.open` (OP) |
| `/ars turret types` | List turret types | `ironroost.arsenal.turret.command.types` (everyone) |
| `/ars turret list [player\|all] [page]` | List turrets | `ironroost.arsenal.turret.command.list` (everyone); others' need `ironroost.arsenal.turret.command.list.others` (OP) |
| `/ars turret list network [page]` | Every turret of every server sharing the database, with its server | `ironroost.arsenal.turret.command.list.others` (OP) |
| `/ars turret info [id]` | Show a turret (no id = the one you're looking at) | `ironroost.arsenal.turret.command.info` (everyone) |
| `/ars turret setlevel [id] <level>` | Set a turret's level (free); no id = the one you're looking at | `ironroost.arsenal.turret.command.setlevel` (OP) |
| `/ars turret setammo [id] <shots>` | Set a turret's ammo (can't be taken out); no id = the one you're looking at | `ironroost.arsenal.turret.command.setammo` (OP) |
| `/ars turret sethealth [id] <health\|full>` | Set a turret's health; no id = the one you're looking at | `ironroost.arsenal.turret.command.sethealth` (OP) |
| `/ars turret tp <id>` | Teleport to a turret | `ironroost.arsenal.turret.command.tp` (OP) |
| `/ars turret remove [id]` | Remove a turret as an admin | `ironroost.arsenal.turret.command.remove` (OP) |
| `/ars turret pardon <player>` | Forgive a player so peacekeeping turrets stop attacking them for earlier aggression | `ironroost.arsenal.turret.command.pardon` (OP) |
| `/ars drone list [player]` | A player's drones | `ironroost.arsenal.drone.use`; others' need `ironroost.arsenal.drone.command.list.others` (OP) |
| `/ars drone unlock <player> <type>` / `lock <player> <type>` | Unlock or lock a drone type for a player (offline too) | `ironroost.arsenal.drone.command.unlock` (OP) |
| `/ars drone setlevel <player> <type> <level> [item]` | Set all upgrades of a player's drone, or one of them, to a level (free) | `ironroost.arsenal.drone.command.setlevel` (OP) |
| `/ars drone group <player> <group>` | Put a player in a drone group (`default` takes them out) | `ironroost.arsenal.drone.command.group` (OP) |
| `/ars drone prune` | Remove drone bodies left in the world that belong to no drone | `ironroost.arsenal.drone.command.prune` (OP) |
| `/ars drone controller [player]` | Give a drone controller | `ironroost.arsenal.drone.command.controller` (OP) |
| `/ars drone item <player> <type> [level]` | Give a drone as an item | `ironroost.arsenal.drone.command.item` (OP) |
| `/ars voucher give <player> <amount>` | Give [arsenal vouchers](#arsenal-vouchers), while they are on | `ironroost.arsenal.command.voucher` (OP) |
| `/ars gun pack [status\|rebuild]` | See the gun resource pack and who loaded it, or build it again | `ironroost.arsenal.gun.command.pack` (OP) |
| `/ars reload` | Reload all settings (gun files too) | `ironroost.arsenal.command.reload` (OP) |
| `/ars trust <player>` / `untrust <player>` / `trusted` | Your trusted list, for all your turrets, drones and guns (they needn't be online but must have joined before) | `ironroost.arsenal.command.trust` (everyone) |
| `/ars status` | Version, storage, database connection, other servers sharing it, and which optional plugins were found | `ironroost.arsenal.command.status` (OP) |
| `/ars migrate-storage sqlite mysql <server-id>` | Copy all data from SQLite to MySQL/MariaDB (console only, nobody online) | console |

**Older commands, still working**

| Command | Use | Permission (default) |
| --- | --- | --- |
| `/ars turret help` | List the commands you can use | `ironroost.arsenal.turret.command.help` (everyone) |
| `/ars ammo` | List the ammo kinds and what each item is worth | everyone |
| `/ars turret give <player> <type> [amount] [level]` | Give turret items (any level) | `ironroost.arsenal.turret.command.give` (OP) |
| `/ars turret giveammo <player> <ammo> [amount]` | Give ammo (codes are the kinds in `ammo.yml`) | `ironroost.arsenal.turret.command.giveammo` (OP) |
| `/ars drone activate <type>` | Summon your drone | `ironroost.arsenal.drone.use` (everyone) |
| `/ars drone deactivate` | Put your drone away | `ironroost.arsenal.drone.use` (everyone) |
| `/ars drone park` | Leave the drone where it is, or have it follow you again | `ironroost.arsenal.drone.use` (everyone) |
| `/ars drone load [type]` / `unload [type]` | Put the ammo you carry in, or take out the infinite ammo box (and the ammo, with `ammo.take-out`) | `ironroost.arsenal.drone.use` (everyone) |
| `/ars drone info` | Your drones: upgrades, health, ammo, whether one is out | `ironroost.arsenal.drone.use` (everyone) |
| `/ars drone target <players\|monsters\|animals\|others> <on\|off> [type]` | Choose what your drone shoots | `ironroost.arsenal.drone.use`; players also need `ironroost.arsenal.drone.target.players` (everyone) |
| `/ars drone menu` | Your drones' menu page | `ironroost.arsenal.drone.use` (everyone) |
| `/ars drone buy <type>` | Buy a drone type | `ironroost.arsenal.drone.use` and `ironroost.arsenal.drone.shop.<type>` or `ironroost.arsenal.drone.shop.all`, and the shop's drones tab (everyone) |
| `/ars drone upgrade [type] [item]` | Pay for the next level of one upgrade; without an item, open the page with all of them | `ironroost.arsenal.drone.upgrade` (everyone) |
| `/ars drone repair [type]` | Pay to repair your drone (when turned on) | `ironroost.arsenal.drone.repair` (everyone) |
| `/ars drone move` | Bring your parked drone to you | `ironroost.arsenal.drone.use` (everyone) |
| `/ars drone mode [type] <alert\|guard\|hold>` | Set a drone's attack mode (`alert`, `guard` or `hold`) | `ironroost.arsenal.drone.use` (everyone) |
| `/ars gun list` | List the guns on this server | `ironroost.arsenal.gun.command.list` (everyone) |
| `/ars gun shop` | Open the shop on the guns tab | `ironroost.arsenal.shop.use` and `ironroost.arsenal.shop.tab.guns` (everyone) |
| `/ars gun repair` | Repair the worn gun in your hand | `ironroost.arsenal.gun.repair` (everyone) |
| `/ars gun give <player> <gun> [amount]` | Give guns (with a full magazine) | `ironroost.arsenal.gun.command.give` (OP) |
| `/ars gun ammo <player> <ammo> [amount]` | Give ammo items | `ironroost.arsenal.gun.command.giveammo` (OP) |

The id is each turret's code, shown by `/ars turret list` and `/ars turret info`. The first few characters are enough
(for example `/ars turret info 3fa2`).

**Shortcuts.** Turn on `command-aliases` in config.yml for shortcuts such as `/st` (for `/ars turret`) and `/bd` (for
`/ars drone`). They are added when the server starts; a name another plugin uses (registered already, or written in
its plugin.yml even if that plugin starts after Ironroost-Arsenal) stays that plugin's and is skipped with a warning. If another plugin also uses `/ars`, `/arsenal` always works.

---

## Permissions

"OP" means only operators have it by default; `ironroost.arsenal.admin` includes these. A permissions plugin
(for example LuckPerms) can give them to any group.

| Permission | Use | Default |
| --- | --- | --- |
| `ironroost.arsenal.turret.use` | Open your own turrets' menus and change settings | everyone |
| `ironroost.arsenal.turret.place` | Place turrets | everyone |
| `ironroost.arsenal.turret.place.all` | Place every type | everyone |
| `ironroost.arsenal.turret.place.<type>` | Place one type (used when the type file's `permission` is empty) | follows `place.all` |
| `ironroost.arsenal.turret.shop.all` | Buy every turret type in the shop | everyone |
| `ironroost.arsenal.turret.shop.<type>` | Buy one type (set it to false to keep one type out of the shop for someone) | follows `shop.all` |
| `ironroost.arsenal.turret.upgrade` | Upgrade turrets | everyone |
| `ironroost.arsenal.turret.upgrade.free` | Upgrade without paying | nobody |
| `ironroost.arsenal.turret.repair` | Repair turrets (needs `repair.enabled`) | everyone |
| `ironroost.arsenal.turret.repair.free` | Repair without paying | nobody |
| `ironroost.arsenal.turret.ammo.infinite` | Your turrets need no ammo | nobody |
| `ironroost.arsenal.turret.ammo.infinite.toggle` | Toggle infinite ammo for one turret on its ammo page | OP |
| `ironroost.arsenal.turret.limit.<tier>` | Use the limit in `limits.tiers.<tier>` (bundled: vip, mvp, unlimited) and in a type's `placement.tiers.<tier>` | nobody |
| `ironroost.arsenal.trust.limit.<tier>` | Use the trusted list size in `trusted.tiers.<tier>` | nobody |
| `ironroost.arsenal.bypass` | Turrets and drones never attack this player (guns aren't affected) | nobody |
| `ironroost.arsenal.turret.bypass.world` | Place turrets in disallowed worlds | OP |
| `ironroost.arsenal.turret.bypass.limit` | Ignore turret limits | OP |
| `ironroost.arsenal.turret.bypass.spacing` | Ignore turret spacing | OP |
| `ironroost.arsenal.turret.bypass.towny` | Ignore Towny placement rules | OP |
| `ironroost.arsenal.turret.bypass.area` | Build next to other players' turrets | OP |
| `ironroost.arsenal.turret.bypass.region` | Place turrets in regions of `no-use-regions.turrets` | OP |
| `ironroost.arsenal.drone.use` | Summon, park and put away your drones, load ammo | everyone |
| `ironroost.arsenal.drone.pilot` | Fly your drone by hand | everyone |
| `ironroost.arsenal.drone.type.all` | Use every drone type you unlocked | everyone |
| `ironroost.arsenal.drone.type.<type>` | Use one drone type (set it to false to forbid one type) | follows `type.all` |
| `ironroost.arsenal.drone.target.players` | Let your drones shoot players where PvP is allowed | everyone |
| `ironroost.arsenal.drone.ammo.infinite.<type>` | That drone type needs no ammo | nobody |
| `ironroost.arsenal.drone.shop.all` | Buy every drone type in the shop | everyone |
| `ironroost.arsenal.drone.shop.<type>` | Buy one type (set it to false to keep one type out of the shop for someone) | follows `shop.all` |
| `ironroost.arsenal.drone.upgrade` / `ironroost.arsenal.drone.repair` | Upgrade / repair your drones | everyone |
| `ironroost.arsenal.drone.upgrade.free` / `ironroost.arsenal.drone.repair.free` | Upgrade / repair without paying | nobody |
| `ironroost.arsenal.drone.costs.free` | Park, pursue and switch drones without paying (`costs:` in type files) | nobody |
| `ironroost.arsenal.drone.group.<group>` | Be in a group listed in `drones.permission-groups` | nobody |
| `ironroost.arsenal.drone.bypass.limit` | Summon a drone when `drones.max-out` is reached | OP |
| `ironroost.arsenal.drone.bypass.cooldown` | Summon a drone without waiting for `drones.summon-cooldown-seconds` | OP |
| `ironroost.arsenal.drone.bypass.region` | Use drones in regions of `no-use-regions.drones` | OP |
| `ironroost.arsenal.gun.use` | Use guns | everyone |
| `ironroost.arsenal.gun.type.all` | Use every gun type | everyone |
| `ironroost.arsenal.gun.type.<gun>` | Use one gun type (set it to false to forbid one) | follows `type.all` |
| `ironroost.arsenal.gun.shop.all` | Buy every gun in the gun shop | everyone |
| `ironroost.arsenal.gun.shop.<gun>` | Buy one gun (set it to false to keep one out of the shop for someone) | follows `shop.all` |
| `ironroost.arsenal.gun.ammo.infinite` | Your guns use no rounds from their magazine | nobody |
| `ironroost.arsenal.gun.repair` | Pay to repair worn guns | everyone |
| `ironroost.arsenal.gun.repair.free` | Repair guns without paying | nobody |
| `ironroost.arsenal.shop.use` | Use the shop at all, stores included | everyone |
| `ironroost.arsenal.shop.tab.guns` / `.turrets` / `.drones` / `.ammo` | See and buy on that tab (the drones tab includes repairing broken drones) | everyone |
| `ironroost.arsenal.shop.store.all` | Use every store | everyone |
| `ironroost.arsenal.shop.store.<id>` | Use one store (set it to false to keep someone out) | follows `store.all` |
| `ironroost.arsenal.shop.discount.<name>` | The [discount](#discounts) of that name in `shop.discounts` | nobody |
| `ironroost.arsenal.shop.anywhere` | Use the whole shop anywhere although `shop.open-anywhere` is false | OP |
| `ironroost.arsenal.command.shop.open` | Open a store for a player (`/ars shop open`) | OP |
| `ironroost.arsenal.ammo.shop.all` | Buy every ammo kind and ammo bag sold | everyone |
| `ironroost.arsenal.ammo.shop.<kind>` | Buy one ammo kind or bag (set it to false and it isn't listed for them) | follows `shop.all` |
| `ironroost.arsenal.gun.bypass.world` | Use guns in worlds `guns.worlds` doesn't allow | OP |
| `ironroost.arsenal.gun.bypass.region` | Use guns in regions of `no-use-regions.guns` | OP |
| `ironroost.arsenal.command.status` | Use `/ars status` | OP |
| `ironroost.arsenal.admin` | Admin: open any turret's menu, change locked options, remove or repair any turret, use every command | OP |

`ironroost.arsenal.admin` **doesn't include** `ironroost.arsenal.bypass`, `upgrade.free`, `repair.free`, `ammo.infinite`,
`drone.ammo.infinite.*`, `drone.upgrade.free`, `drone.repair.free`, `drone.costs.free`, `gun.ammo.infinite`,
`gun.repair.free`, `limit.*` or `trust.limit.*`. Give those separately, so admins aren't accidentally immune or upgrading for free.

Command permissions are in the table in the previous section.

---

## Languages

The whole server uses **one language**, set by `language:` in `config.yml`:

```yaml
language: zh_tw   # en_us = English (default), zh_tw = Traditional Chinese
```

Menus, chat messages, holograms, damage numbers and item names all use it, for every player and the
console. Run `/ars reload` after changing it.

**Changing text**: every text is in `lang/<code>.yml`. Edit the file of the language you use and run
`/ars reload`. Setting a line to `""` turns that message off. Anything missing from your file comes from
the bundled file of the same language, and then from English.

**Prefix and colours**: messages start with `[Ironroost]` (`<white>[<aqua>Ironroost</aqua>]</white> `, or `[鐵巢]` in
Traditional Chinese), using `<white>` for body text, `<yellow>` for values, `<green>` for success, `<red>` for
failure and `<aqua>` for titles and names. Existing language files on a server aren't overwritten by an update.

**Adding a language**: copy `lang/en_us.yml` to `lang/<code>.yml` (for example `ja_jp.yml` for Japanese),
translate the quoted text, set `language: ja_jp` and run `/ars reload`. No code changes are needed.

**Each player in their own language**: this plugin doesn't do that itself. Use a translation plugin such
as Triton, which translates the plugin's messages for each player.

**What the language setting doesn't change**:

- **Items already in someone's inventory**: an item's name is written when the item is made, and doesn't
  change if you switch languages later. The plugin recognizes turrets and ammo by a hidden tag on the item,
  so they work whatever language their name is in.
- **Server logs and config error messages**: the list of config mistakes shown at startup and by
  `/ars reload` is in English, because the config files are in English and the messages quote the setting
  names so they can be matched up.
- **Command and permission descriptions in `plugin.yml`**: these are in English. The descriptions in
  `/ars turret help` follow the language.


---

## Peacekeeping

Peacekeeping turns a turret into a guard: it still attacks monsters, but only attacks players who are
causing trouble.

**How players turn it on:** right-click the turret → "Settings" → click the "Peacekeeping" button.
(With `peacekeeping.player-can-toggle: false`, only admins can switch it.)

**With it on, players are attacked when:**

1. **They struck first**: within the last 30 seconds (`aggression-seconds`) they attacked another player
   in the turret's range, or attacked the turret.
   - A victim hitting back within 30 seconds **doesn't** count by default (`retaliation-counts: false`),
     so victims aren't shot. That includes hitting someone who attacked your turret.
   - The owner and trusted players hitting their own turret don't count, and neither do the Towny friends the turret
     spares (`towny.protect-*`).
   - Whether attacking pets or villagers counts can be set (it doesn't by default).
   - With `only-in-range: false`, attacking anyone anywhere on the server counts.
2. **They hold a dangerous item**: flint and steel, TNT, a lava bucket, a fire charge, an end crystal or
   a respawn anchor in either hand (the list can be changed).

**Also:**
- `default-on: true` makes newly placed turrets start in peacekeeping mode.
- `spare-animals` and `spare-others` make peacekeeping turrets leave animals and other mobs alone too.
- Admins can run `/ars turret pardon <player>` so turrets stop attacking that player for what they just did.
- Trusted players and town members (with Towny) are still never attacked.
- To give one type different peacekeeping rules, add a `peacekeeping:` section to its `turrets/*.yml`.
- To remove the feature: `peacekeeping.enabled: false`, and the button disappears from the menu.

---

## Paying money for upgrades and repairs

### What you need
**Vault** and an **economy plugin** that works with Vault. The turret plugin takes and refunds money
through Vault; nothing else needs setting up. Or use [arsenal vouchers](#arsenal-vouchers), with or without an economy
plugin.

With neither, upgrades that cost money show as unavailable and can't be bought, and the repair button
explains that paying isn't possible right now. The console also warns at startup that money is
configured but no economy plugin was found.

### Arsenal vouchers
Vouchers are items that pay every price written in money: the shop, turret and drone upgrades, and repairs. One stands for
10 (`vouchers.worth` in `config.yml`). Admins, and quest, vote or kit plugins through the console, hand them out:

`/ars voucher give <player> <amount>`

- **Alone:** without an economy plugin (or with `money.enabled: false`), vouchers pay the whole price, rounded up to whole
  vouchers.
- **Together with money:** the vouchers a player carries are used first and money pays the rest. A price of 200 with 5
  vouchers costs 5 vouchers and 150. When the money doesn't cover the rest, one voucher more does, without change.
- The menus show what a purchase will take. Only vouchers in the inventory count, so a player who wants to keep some puts them
  in a chest. A refund gives back the same vouchers and money that were taken.
- They stack to 64, can't be used for crafting, and renamed paper isn't one.

`vouchers.enabled` starts as `auto`. A few seconds after the first start it is set once: `false` if there is an economy plugin,
`true` if there is none. After that only you change it. While it is `false`, vouchers players already have are kept but
pay nothing.

Guns that take money instead of ammo items (`ammo: money`) only take money.

### What an upgrade costs
Level 2 of every bundled turret costs 1000, level 3 costs 2500; the six upgrades of a drone cost 100 to 250 for level 2 and
250 to 600 for level 3 each. The price is `cost:` of the level in `turrets/*.yml`
or `drones/*.yml`, and can be items, money or both, for example:

```yaml
levels:
  2:
    damage: 5
    cost:
      items:
        IRON_INGOT: 16
      money: 1000
```

Level 2 then costs 16 iron ingots **and** 1000. With only `money:` it costs only money.

**Payment order:** first check that the player has all the items and the money, then take the items,
and take the money last. If any step fails, everything already taken is refunded and the turret doesn't
level up.

**A mistake in a price never makes it free.** If part of a price can't be read (an unknown kind such as `mony:`, a
number that isn't one, an item that isn't an item), the console reports it and that level (or drone price) can't be
paid at all until the file is fixed. This is the same for turrets and drones.

### Turning on repairs
Set `repair.enabled` to `true` in `config.yml` and an anvil "Repair" button appears in the main menu.
The button shows the price. If the player can't afford a full repair, by default they repair as much as
they can pay for (`allow-partial`). A turret can only be repaired 10 seconds after it was last hit
(`wait-after-damage-seconds`), so it can't be healed over and over during a fight. To price one type
differently, add a `repair:` section to its `turrets/*.yml`, for example `money-per-health: 5`.
`money-per-health: 0` makes repairs free and needs no economy plugin.

### Where the money goes
Money goes through Vault to your economy plugin. Whether a payment disappears or goes into an account
(for example a server treasury) is decided by that plugin. Some economy plugins only use whole numbers;
with those, keep `money.whole-amounts` set to `true` so prices with decimals are rounded up and the menu
shows the amount actually charged.

If a refund really fails (for example the economy plugin errors), the console logs who should have been
refunded and how much, asking an admin to pay it by hand. The player also gets a message. Please pay
them the amount shown in the console.

---

## Making your own turret types

1. Open `plugins/Ironroost-Arsenal/turrets/example-custom.yml` (a poison turret template with a comment on
   every setting).
2. **Copy** the file under any name, for example `poison.yml`.
3. Change its `id` (unique per type; lowercase letters, digits, `_` and `-` only) and set `enabled` to `true`.
4. Change the block, the weapon and the stats (don't reuse another type's block). Write the name and description
   under `turret-types.<id>` in the language file you use (a language file without it uses English, and
   with no English name the id is shown).
5. Run `/ars reload`. Mistakes are listed in chat and the console.
6. Get the new turret with `/ars turret give <player> <id>`.

**What you can change (the template has examples of all of these):**

| Section | Contents |
| --- | --- |
| `block`, `item-model` | Looks: block and resource pack model |
| `display-name`, `lore` | Optional. If set, everyone sees this text whatever their language; if not, the language files' `turret-types.<id>` is used |
| `weapon` | The weapon from `weapons/` it fires: `machine_gun` (instant hit), `rapid` (small exploding shell), `siege` (lobbed shell), `freeze` (a beam that bursts and freezes), `healing` (heals), or one of your own |
| `permission` | Permission needed to place it; `place.all` doesn't replace one named here (empty = `ironroost.arsenal.turret.place.<id>`, which follows `place.all`) |
| `damage-type` | Damage type, which affects armor and death messages (for example `minecraft:magic` ignores armor). Comes from the weapon unless set here |
| `defaults`, `player-can-change`, `allowed-priorities` | Who it targets when placed and whether players can change that |
| `ammo` | Starting ammo; whether it needs ammo, which kinds and shots used per attack come from the weapon unless set here |
| `levels` | Per level: range, damage, attack interval, targets at once, accuracy, ammo capacity, health, crits, upgrade cost (`items:` and `money:` under `cost:`) and the permission needed. Unset values carry over from the level before |
| `effects` | Particles and sounds for firing and hits (from the weapon unless set here) |
| `on-hit` | Effects on hit (potions, fire, freezing, knockback, pulling, commands) |
| `head` | The head's item, size and height |
| `targeting`, `peacekeeping`, `owner-offline`, `health`, `critical`, `armor`, `kills`, `repair` | Override the `config.yml` section of the same name for this type only |
| `damage-scale` | Multiplies this type's damage, to `players` and to `mobs` (files in `drones/` and `guns/` can have it too); see [`damage-scale`](#damage-scale-how-hard-turrets-drones-and-guns-hit-per-type) |
| `placement` | Most turrets of this type per player, and the fewest blocks from other turrets |

You can also change the six bundled types by editing their files. To drop one, set its `enabled` to
`false` (or delete the file; deleted bundled files aren't put back).

**Your own weapon.** Copy a file in `weapons/`, change its `id`, pick a `behavior` (`hitscan` instant hit,
`siege` lobbed shell, `freeze` a beam that bursts and freezes, `healing` heal friends), and set its damage, `cooldown-ticks`,
`accuracy`, `targeting.max-targets`, `ammo` and `effects`. Damage can also be a range:
`damage: {min: 1.75, max: 2.5, bonus-roll-chance: 0.45}` hits for 1.75, and with a 45% chance for a random
amount up to 2.5 (accuracy decides whether it hits at all). A turret type or level that sets only part of it,
such as `damage: {max: 6}`, keeps the rest from the weapon; a plain `damage: 5` is a fixed damage with no roll.
Then name it in a turret type with
`weapon: <id>`. One weapon can serve many types, and each type can change any of its values.

---

## Placeholders (PlaceholderAPI)

With PlaceholderAPI installed, these work in any plugin that shows placeholders (scoreboards, tab lists, chat). They
read what the server holds in memory, so they are cheap; the drone ones are empty while the player has no drone out.
`turrets_total` is counted from the database in the background (at most every 30 seconds), never while a scoreboard
waits.

| Placeholder | Shows |
| --- | --- |
| `%ironroostarsenal_active%` | The type id of the drone that is out (empty when none) |
| `%ironroostarsenal_health%` / `_health_max` / `_health_percent` | Its health (the same as the `drone_health` ones) |
| `%ironroostarsenal_ammo%` / `_ammo_max` / `_ammo_percent` | Its rounds (the same as the `drone_ammo` ones) |
| `%ironroostarsenal_parked%` / `%ironroostarsenal_stationary%` | `true` when it is parked / is a type that stays where it is |
| `%ironroostarsenal_group%` | The player's drone group |
| `%ironroostarsenal_turrets_total%` | How many turrets the player has on every server sharing the database |
| `%ironroostarsenal_drone%` / `%ironroostarsenal_drone_name%` | The type id / name of the drone that is out |
| `%ironroostarsenal_drone_level%` / `%ironroostarsenal_drone_max_level%` | The level all its upgrades have reached / the highest level |
| `%ironroostarsenal_drone_upgrades%` / `%ironroostarsenal_drone_max_upgrades%` | How many upgrades it has had / can have |
| `%ironroostarsenal_drone_health%` / `_health_max` / `_health_percent` | Its health |
| `%ironroostarsenal_drone_ammo%` / `_ammo_max` / `_ammo_percent` | Its rounds |
| `%ironroostarsenal_drone_mode%` | `follow`, `park`, `pursue` or `return` |
| `%ironroostarsenal_drone_group%` | The player's drone group |
| `%ironroostarsenal_drones_unlocked%` | How many drone types the player has |
| `%ironroostarsenal_turrets%` | How many turrets the player has on this server |
| `%ironroostarsenal_gun%` / `%ironroostarsenal_gun_name%` | The type id / name of the gun in the main hand (empty when none) |
| `%ironroostarsenal_gun_ammo_left%` / `%ironroostarsenal_gun_magazine%` | Rounds in its magazine / the most it holds (for grenades and stims: how many are in the stack / 1) |
| `%ironroostarsenal_gun_ammo_type%` / `%ironroostarsenal_gun_ammo_available%` | The name of the ammo loaded / how many more rounds the player could load (empty for weapons that need no ammo) |
| `%ironroostarsenal_gun_reloading%` | `true` while it is being reloaded |
| `%ironroostarsenal_gun_mode%` | Its fire mode, in the server's language |
| `%ironroostarsenal_gun_durability%` / `_durability_max` / `_durability_percent` | Its wear (empty for guns that don't wear out) |

---

## For plugin developers

Other plugins can use Ironroost-Arsenal through `tw.sunlittown.ironroost.api.IronroostApi.get()` (add Ironroost-Arsenal to
`softdepend`): read players' drones, turrets and guns, make their items, set turret and drone levels, add ammo,
unlock drones, repair both, remove turrets and put drones away, add their protection rules (claims, towns, arenas), add drone weapons of their own (`registerDroneWeapon` with a
`tw.sunlittown.ironroost.api.weapon.CustomDroneWeapon`; Ironroost-Arsenal picks the targets, pays for each action the weapon
reports with `shot.fired()` and deals damage in the owner's name through `shot.strike`), and listen to events in
`tw.sunlittown.ironroost.api.event`: turrets placed and removed, units firing, hitting and killing, drone purchases and
upgrades of drones and turrets, shop purchases (`ShopPurchaseEvent`) and repairs (`RepairEvent`) (all of these can be
cancelled; nothing is paid then), a player's drone data being loaded, and
guns firing, hitting, killing and reloading (`GunShootEvent`, `GunHitEvent`, `GunKillEvent`, `GunReloadEvent`).
Placing a turret, bringing out a drone, the damage of a turret's or drone's hit and the damage a turret takes can be changed or stopped too.
Everything an addon needs is in the `tw.sunlittown.ironroost.api` packages; other packages are Ironroost-Arsenal's own and can
change in any version. The API has its own version (`IronroostApi.VERSION`, now 1.0); a new minor version only adds
things. There is no API for adding turret weapons yet. The full reference, with examples, is in
[docs/API.md](docs/API.md).

---

## Coming from BattleDrones

- Remove `BattleDrones` from the `plugins/` folder. Ironroost-Arsenal refuses to start while it is installed.
- Nothing is imported: drones, coins and items from BattleDrones don't carry over.
- BattleDrones permissions don't carry over either. The table below lists the closest Ironroost-Arsenal permission for each.

**What changes for players and server owners coming from BattleDrones**
- There are no flamethrower, lightning, rocket and teleport drones, and weapon files can't use those behaviors.
- The drones that used to fire without paying for it (laser, mortar, F&F missile, shield) now really use ammo, and only for what really happened.
- Drones don't wear out by firing. At zero health one breaks down and can be repaired in the shop.
- Range and protection are checked the same way for every shot: a drone never shoots past its range, through walls or
  at someone a protection plugin protects, also when aimed by hand.
- BattleDrones' own coins are gone: prices are Vault money, items, or both.
- Old drone items, controllers, coins and permissions no longer work; there is a new drone controller
  (`/ars drone controller`).
- Mortar shells and missiles deal the plugin's own explosion damage.

| BattleDrones permission | Ironroost-Arsenal | Note |
| --- | --- | --- |
| `battledrones.player.help` | none needed | `/ars help` lists what you may use |
| `battledrones.player.drone`, `.activate`, `.deactivate`, `.park`, `.move` | `ironroost.arsenal.drone.use` | everyone by default |
| `battledrones.player.menu`, `battledrones.gui.menu.<type>` | `ironroost.arsenal.drone.use`, `ironroost.arsenal.drone.type.<type>` | `type.all` is everyone by default |
| `battledrones.player.shop`, `battledrones.gui.shop.<type>` | `ironroost.arsenal.drone.shop.all`, `ironroost.arsenal.drone.shop.<type>` | everyone by default |
| `battledrones.gui.toggle.players` | `ironroost.arsenal.drone.target.players` | monsters, animals and others need no permission |
| `battledrones.gui.toggle.monsters`, `.animals` | none needed | |
| `battledrones.player.controller`, `.controller.follow` | none needed | holding a controller is enough; the drone shop sells it |
| `battledrones.bypass.controller.durability` | none | controllers never wear out |
| `battledrones.bypass.ammo.<type>` | `ironroost.arsenal.drone.ammo.infinite.<type>` | the drone still wears down |
| `battledrones.bypass.drone-amount` | `ironroost.arsenal.drone.bypass.limit` | for `drones.max-out` |
| `battledrones.bypass.activate`, `.drone-worlds.*` | none | allowed worlds are config.yml `drones.worlds` |
| `battledrones.admin.unlock`, `.lock` | `ironroost.arsenal.drone.command.unlock` | `/ars drone unlock` / `lock`, offline players too |
| `battledrones.admin.group` | `ironroost.arsenal.drone.command.group` | |
| `battledrones.admin.prune` | `ironroost.arsenal.drone.command.prune` | |
| `battledrones.admin.give` | `ironroost.arsenal.drone.command.controller` | `/ars drone controller`; ammo with `ironroost.arsenal.turret.command.giveammo` |
| `battledrones.admin.reload` | `ironroost.arsenal.command.reload` | `/ars reload` reloads everything |
| `battledrones.admin.deactivate` | none | |
| `battledrones.admin.coins` | none | use your economy plugin |
| `battledrones.admin.save`, `.update` | none | data is saved on its own; there is no update check |
| `battledrones.admin.message`, `.actionbar`, `.broadcast`, `.sound` | none | use another plugin for these |
| `battledrones.*`, `battledrones.admin.*` | `ironroost.arsenal.admin` | `ironroost.arsenal.admin` doesn't include the free and infinite permissions |

---

## Known limits

- Much of the plugin has so far only been tested automatically: on a simulated server, and against real MySQL 8.0 and
  MariaDB 10.11 databases. That includes the resource pack on many different clients, PacketEvents and `walkspeed`
  zooming, HuskSync between servers, and the server's speed with many players firing. Try a new version on a test server
  first; the checklists are the `docs/real-server-test-*.md` files.
- Slow bullets don't count the grenades and rockets in the air against `max-projectiles-in-air`, so with both in the
  air at once there can be up to twice that many.
- BattleDrones' `ability-commands` and `chance-commands` were not brought over; only commands on a kill
  (`commands: on-kill:` in a drone file) are.
- A turret's health and damage don't count as its owner's attack (drones' do), so protection plugins without a hook
  in Ironroost-Arsenal can cancel turret damage but can't tell which player owns the turret.
- Command shortcuts (`command-aliases`) can't see commands that Paper plugins register in code (with a
  `paper-plugin.yml` and no commands in it); if such a plugin uses one of the names, remove it from the list.
- If a running server stops renewing its `server-id` for longer than `storage.lease.seconds` (the database was
  unreachable, or the server froze) and another server takes that id meanwhile, the first one warns once in the console
  and carries on; version checks keep the two from overwriting each other's data, but give each server its own id.
- How busy the homing missile drone is on a large server (it checks its target every tick) hasn't been measured.
- How mortar shells, missiles and the shield look and feel in the game
  hasn't been seen yet. Projectiles in the air are shown with particles only (no flying head).
- The Towny, WorldGuard, Lands, GriefPrevention and Vault (economy) hooks were only tested with simulated data or
  stand-ins of their APIs, not on a server with those plugins installed.
- Whether a hit was cancelled by another plugin is read from the server's damage event; this hasn't been checked on a
  real server yet.
- The drone's look (a small invisible armor stand wearing a textured head) and its flying haven't been seen in the
  game yet.
- Turning heads, holograms and damage numbers use the game's display entities, and haven't been seen
  with different resource packs.

---

## License

Ironroost-Arsenal, its companion mod and its resource packs are free software under the [GPL-3.0 or later](LICENSE). You may use,
change and share them; if you share a modified version, share its source code under the same license. The
[NOTICE](NOTICE) file adds three terms:

- Keep the credit to Ironroost-Arsenal and its authors.
- Don't use the Ironroost-Arsenal name or logo for your own version.
- Addons that only use the [public API](docs/API.md) may have any license.

**Members get development builds.** Every final version is free for everybody on the day it is released. While the next
one is being made (1.1.0 after 1.0.0), members can already use its development builds, `1.1.0-dev.1`, `1.1.0-dev.2` and
so on: the plugin, the companion mod and the resource packs together, under a
[license of its own](build-support/member/MEMBER-LICENSE.txt). Use them on all your servers and give the mod and the
packs to your players, but don't pass them on otherwise. When 1.1.0 is released, its development builds become free under
the GPL as well. No feature stays members-only, and fixes for security holes, item duplication and data loss come to the
free version right away.

A development build isn't finished and can have bugs. Make a backup first, and better not use it on your main server. Your
data is meant to carry over to the final version.

---

Developer notes (building, project structure, tests, releases): [CONTRIBUTING.md](CONTRIBUTING.md)
