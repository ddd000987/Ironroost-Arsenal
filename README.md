# Ironroost 1.0.0

English | [繁體中文](README.zh-TW.md)

> **Ironroost is the merge of two plugins: [SunlitTurrets](https://github.com/SunlitTown/SunlitTurrets) and
> [BattleDrones](https://github.com/MathiasMC/BattleDrones) by MathiasMC** (through its
> [Paper 26.4 port](https://github.com/SunlitTown/BattleDrones-Paper26.4)).
>
> Differences from the originals:
> - One plugin instead of two: turrets and drones share one ammo system, one set of targeting rules and one menu.
> - One command, `/ironroost` (short `/ir`), and one permission prefix, `ironroost.`.
> - No usage statistics are sent anywhere and there is no update check (BattleDrones had both).
> - Drones will pay with Vault money or items instead of BattleDrones' own coins.
> - Data from SunlitTurrets or BattleDrones is not imported: servers start fresh.
> - Licensed under GPL-3.0, like BattleDrones. See [NOTICE](NOTICE).

A turret and drone plugin for Paper 26.4 servers. Players place a turret block and the turret attacks
targets in range on its own. Right-clicking a turret opens its menu, where the owner chooses whether it
attacks players, monsters, animals or other mobs, who it attacks first, turns peacekeeping on or off,
manages the trusted list, loads ammo, upgrades and repairs it. Drones fly beside their owner and shoot
nearby targets with the same ammo and targeting rules.

**Status: 1.0.0, the first complete version.** Every feature of both original plugins that was planned is in, with
811 automated tests (plus 57 more against real MySQL 8.0 and MariaDB 10.11 databases). Only part of it has been tried
on a real server so far (see [Known limits](#known-limits)), so try it on a test server before a live one.

![The /ir status page on a Paper 26.4 test server](docs/images/status.png)

*`/ir status` on a Paper 26.4 test server (version 0.7.0): storage, database, units and the optional plugins found.*

This guide is written for server owners and needs no programming.

---

## Contents

1. [Features](#features)
2. [Installing](#installing)
3. [Required and optional plugins](#required-and-optional-plugins)
4. [Where the files are and how to edit them](#where-the-files-are-and-how-to-edit-them)
5. [What each config.yml section does](#what-each-configyml-section-does)
6. [Drones](#drones)
7. [Storage and several servers](#storage-and-several-servers)
8. [Commands](#commands)
9. [Permissions](#permissions)
10. [Languages](#languages)
11. [Peacekeeping](#peacekeeping)
12. [Paying money for upgrades and repairs](#paying-money-for-upgrades-and-repairs)
13. [Making your own turret types](#making-your-own-turret-types)
14. [Placeholders (PlaceholderAPI)](#placeholders-placeholderapi)
15. [For plugin developers](#for-plugin-developers)
16. [Coming from SunlitTurrets or BattleDrones](#coming-from-sunlitturrets-or-battledrones)
17. [Known limits](#known-limits)

---

## Features

- **Ten drone types** (`drones/*.yml`): machine gun, laser, healing, flamethrower, lightning, rocket, mortar,
  F&F missile, shield generator and teleport. A drone follows its owner and, by default, attacks monsters in range;
  it can be parked, aimed by hand with a drone controller, or sent after a target. See [Drones](#drones).
- **Thirteen bundled weapons** (`weapons/*.yml`). A weapon says how a unit fires: damage, shots per second, accuracy,
  ammo, effects. Turret and drone types name a weapon and can change any of its values.
- **Five bundled turret types** (one `turrets/*.yml` file each, every value can be changed, 5 levels each):
  - **Burst turret** (`burst.yml`, block: lodestone): a basic turret that hits instantly.
  - **Siege turret** (`siege.yml`, block: chiseled polished blackstone): fires a lobbed shell that
    explodes over an area, with less damage towards the edge. It **doesn't break blocks** by default.
  - **Slowness turret** (`slowness.yml`, block: packed ice): applies Slowness, and targets mobs that
    aren't slowed yet first.
  - **Healing turret** (`healing.yml`, block: sea lantern): heals the owner, trusted players, town
    members and pets. Needs no ammo by default.
  - **Custom example** (`example-custom.yml`, disabled by default): a fully commented template to copy
    for a new turret.
  - **Machine-gun turret** (`mg_example.yml`, block: dispenser, disabled by default): uses the drone's
    machine-gun weapon, to show that turrets and drones can share a weapon.
- **Menu**: right-click a turret. Turn it on or off, choose targets (players / monsters / animals /
  other), priority (nearest, farthest, lowest health, highest health), peacekeeping, trusted list,
  ammo, upgrade, repair and removal.
- **Peacekeeping**: only attacks players who struck first or hold dangerous items; monsters are still
  attacked. See [Peacekeeping](#peacekeeping).
- **Trusted list**: players on it and their pets are never attacked.
- **Ammo**: each type can require ammo and choose which kinds, from one list of ammo kinds that turrets and
  drones share (`ammo.yml`). A turret with no ammo stops firing. Only shots really fired are paid for (a miss
  still is), only whole items of the kind put in come back out, and the rounds a turret starts with never do.
- **Upgrades**: pay items, money or both to raise the level (range, damage, health, ammo capacity and so on).
- **Turret health**: players, arrows and explosions can damage turrets; they heal slowly after a while
  without being hit.
- **Repair** (off by default): pay money to restore a damaged turret's health.
- **Critical hits, armor, on-hit effects, kill drops, damage numbers, turning heads, holograms**: each
  can be turned on or off and tuned.
- **Server rules**: Towny town protection, world blacklist or whitelist, per-player limits (tiered by
  permission), spacing between turrets, an area around each turret that others can't build in,
  holding fire while the owner is offline, and never shooting players where PvP is off (world setting,
  Towny towns, WorldGuard regions, Lands, GriefPrevention claims).
- **Protection plugins are optional**: Ironroost runs with none. WorldGuard, Towny, Lands and GriefPrevention are
  hooked in automatically when installed, and units check their rules before firing, so no ammo is spent on a shot
  they would stop. Damage still goes through the server's normal damage events, so other protection plugins can
  cancel it too; a cancelled hit has no side effects (no slowness, knockback, commands or damage numbers).
- **Language files**: all text (menus, messages, holograms, damage numbers, item names) is in a language
  file you can edit. The whole server uses one language, chosen in `config.yml` (English and Traditional
  Chinese are bundled). To show each player their own language, use a translation plugin such as Triton.
  See [Languages](#languages).

---

## Installing

1. Check that the server runs **Paper 26.4** on **Java 25**.
2. Put `Ironroost-1.0.0.jar` in the server's `plugins/` folder.
3. (Only to charge money for upgrades or repairs) install Vault and an economy plugin too. See the next section.
4. Restart the server. The first start creates `plugins/Ironroost/` with every config file.
5. Give yourself a turret to try: `/ir turret give <your name> burst`, place it and right-click it.

If a config file has a mistake, the console lists it at startup and the plugin carries on with the
default value rather than failing.

---

## Required and optional plugins

| Plugin | Required? | Used for |
| --- | --- | --- |
| Paper 26.4 | Yes | The server itself |
| Vault | No | Only for paying money for upgrades or repairs |
| An economy plugin that works with Vault | No | Installed with Vault so there is money to take |
| Towny | No | Hooked in automatically: limits where turrets go, and spares town, nation and ally members |
| WorldGuard | No | Hooked in automatically: turrets don't shoot players in regions where PvP is denied, and a region list can keep a target group out |
| Lands | No | Hooked in automatically: follows the owner's role in a land (attacking players, attacking animals) and spares land and nation members |
| GriefPrevention | No | Hooked in automatically: spares players in claims kept free of PvP and animals in claims where the owner has no container trust |
| Triton (or another translation plugin) | No | Only if you want each player to see their own language |

The plugin works with none of them. Without Vault or an economy plugin, anything that costs money shows
as unavailable in the menu. Nothing breaks and nobody upgrades for free.

---

## Where the files are and how to edit them

Everything is in `plugins/Ironroost/`:

| File | Contents |
| --- | --- |
| `config.yml` | Shared settings (explained section by section below) |
| `menus.yml` | Menu layout: which slot each button uses, its icon, and whether it's hidden |
| `lang/en_us.yml`, `lang/zh_tw.yml` | All text seen in the game, one file per language. The server uses the one set in `config.yml`; see [Languages](#languages) |
| `ammo.yml` | The ammo kinds: which item, how many rounds one item is worth, and whether only the special item from `/ir turret giveammo` counts |
| `weapons/*.yml` | One file per weapon: how it fires, damage, cooldown, accuracy, ammo, effects |
| `turrets/*.yml` | One file per turret type: block, the weapon it uses, stats per level, upgrade costs. It can change any value of its weapon |
| `drones/*.yml` | One file per drone type: look, flight, the weapon it uses, targets it never shoots, health, wear, what happens when it is destroyed, stats per level |
| `data/ironroost.db` | Placed turrets and other data (SQLite; see [Storage and several servers](#storage-and-several-servers)). **Don't edit by hand** |

After editing any file, run `/ir reload` in game. There is no need to restart. Turrets already placed
follow the new settings.

A reload is all or nothing. Every file is read and checked first; if one can't be used (a format error, a
missing weapon, two types with one id…), nothing changes, turrets keep working with the settings they had,
and the problems are listed with the file, the setting, the wrong value and how to fix it. Fix them and
reload again. Values that are only out of range (a range of 500, for example) are fixed to a safe value,
reported, and the reload goes ahead.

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
have been handed out); `/ir turret info` says so, and an admin removes it with `/ir turret remove <id>`.

### `interaction`: right-clicking a turret
Whether right-clicking opens the menu, whether sneaking with a block in hand places the block as
normal, and whether admins can open anyone's turret menu.

### `removal`: removing from the menu
Whether removal gives the turret item back, whether it drops on the ground when the inventory is full,
whether to ask for confirmation, and whether trusted players who can open the menu may remove the
turret (`trusted-can-remove`, off by default: only the owner and admins can remove it).

### `commands`
Entries per page in `/ir turret list` and the most items `/ir turret give` hands out at once.

### `targeting`: choosing targets (per type)
Whether to shoot through walls, whether to attack invisible or vanished players, creative or spectator
players, the owner and their pets, named mobs, mob types never to attack (armor stands by default), and
moving a mob type into another category. `keep-target` keeps shooting the same target while it is still allowed and
in sight (off by default: the best target is picked for every shot). `excluded-regions` lists WorldGuard region ids
where a group (players, monsters, animals, others) is never shot; `__global__` means everywhere.

Before every shot the target is checked again (still alive, in the same world, in range, in sight, still allowed);
a target that just stepped behind a wall is waited for, never shot through. A siege shell checks the rules again where
it lands, also for the target it was aimed at, and does nothing if its turret was removed while it flew.

### `peacekeeping` (per type)
See [Peacekeeping](#peacekeeping).

### `trusted`: trusted list
The most players on a list, whether they can open the menu or change the list, and whether their pets
are spared too.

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

`required-plugins` lists protection plugins that must be installed and working before units hurt players at all
(for example `[WorldGuard]`). While one is missing, or calling any protection plugin fails, units leave players alone,
keep shooting mobs, and the console is warned now and then; `/ir status` shows a missing one.

### `lands` (only with Lands installed)
Whether players trusted in a land the owner is trusted in, and players of the owner's nation, are spared, and whether
animals in land where the owner's role may not attack animals are spared.

### `griefprevention` (only with GriefPrevention installed)
Whether animals in claims where the owner has no container trust are spared (as GriefPrevention protects them).

### `worlds`
A blacklist (listed worlds can't have turrets) or whitelist (only listed worlds can), and whether
turrets already in a disallowed world hold fire.

### `limits`
10 turrets per player by default. Permissions raise it in tiers (bundled: VIP 20, MVP 40, unlimited);
you can add tiers. You can also limit turrets per chunk. Per-type limits are `placement.max-per-player`
in `turrets/*.yml`.

### `spacing`
The fewest blocks between two turrets (default 3), optionally only for the same owner's turrets.

### `near-turret`: the area around a turret
Within a few blocks of a turret others can't place or break blocks, and explosions, pistons, fire,
water, lava and endermen can't change it. The owner and trusted players can be exempt.

### `ammo`
The switch for the whole ammo feature, default capacity, telling the owner when ammo runs out, what
happens to ammo when a turret is removed or destroyed, whether trusted players can load or take ammo,
whether starting ammo comes only with brand-new turret items (`starting-ammo-only-new-items`, on by
default, so picking a turret up and placing it again doesn't give it again).

The **ammo kinds** are in `ammo.yml`: arrows (1 round), spectral arrows (2), TNT (4), a special "turret
magazine" and a special "light ammo box" (32 each, only the ones `/ir turret giveammo` hands out), and seven special
drone ammo items (1 round each: `energy`, `warhead`, `guided`, `fuel`, `medical`, `shield_cell`, `phase_cell`). Special
items are recognised by a mark stored on them and their item, never by their name; ordinary ammo and item
costs only take ordinary items (renamed items, items with lore, a custom model or enchantments, and items
from other plugins are left alone). You can add kinds. Which kinds a weapon takes, in the order they are
used up, is `ammo.items` in `weapons/*.yml` (a turret type can change it); `accept-all: true` instead of a list
takes every kind. A misspelt kind, an empty list on a weapon that needs ammo, or a list together with
`accept-all` is an error, and the reload is refused, so a mistake never makes a turret take more than you meant.
A reload also refuses to change the item or the rounds per item of a kind that already exists (the rounds already
in turrets would come out as different items); add a new kind with its own code instead. Change an existing kind
only with the server stopped and no turret holding that kind.

How rounds are used and given back:

- Rounds nobody put in (the starting ammo, rounds set with `/ir turret setammo`) are used first and never come
  out as items.
- Then the kinds in the weapon's list, in that order. Rounds of a kind a turret doesn't take (or one deleted
  from `ammo.yml`) are kept but not fired, and can't be turned into another kind.
- Taking out gives only whole items of the kind that was put in, no more than fit in your inventory (the rest
  stays in the turret).
- A volley sets the rounds it needs aside first and pays only for the shots really fired: a miss is paid for, a
  shell is paid for once when launched however many it hits, a healing beam only when it really heals.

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
Numbers float up on hits, crits, heals, misses, shield blocks and damage to turrets; each kind can be
turned off. They can be limited to the owner and the mob or player hit. Their look is in `numbers` in
the language files.

### `animations`: turning heads
A "head" on top of the turret turns towards its target. Turning speed, idle turning, and how far the
siege turret raises its head to fire. Turning this off removes the head. The head's item and size are
`head` in `turrets/*.yml`.

### `drones`: drones on this server
Whether drones can be summoned here (`enabled`; players keep their drones on other servers either way), which worlds
they may be out in, whether a drone that was out comes back when its owner joins (`resume-on-join`), how often hits on a
drone count (`hit-cooldown-ticks`), the drone controller item (material, reach, durability per action) and the rings a
pursuing drone flies around its target. Also: how many drones may be out at once (`max-out`), groups given by
permission (`permission-groups`), the swap-hands key (`hotkey`), health and ammo warnings (`warnings`), the kill
message, whether new drones keep the peace (`peacekeeping-default`) and drone repairs (`repair`). See [Drones](#drones).

### `menus.yml`
For each menu page, each button's slot (`slot`, from 0, 9 per row), item (`material`), icons for
different states (for example `material-on` / `material-off`, `material-max`, `material-denied`), and
`hidden: true` for buttons you don't want. Button text is under `menu:` in the language files.

---

## Drones

A drone is a small flying head that stays beside its owner and works on nearby targets. Each drone type has its own
file in `drones/` (looks, flight, health, numbers per level) and names a weapon in `weapons/`; every value can be
changed there. The numbers are those of the original BattleDrones drones (level 1).

| Drone (`drones/`) | What it does | Ammo (`ammo.yml`) |
|---|---|---|
| `machine_gun` | Fast instant shots at one target | `light` (32 rounds a box) |
| `laser` | An instant laser beam every second or so | `energy` |
| `healing` | Heals you, your drone friends and your pets (the most hurt first); never attacks | `medical` |
| `flamethrower` | A jet of flame that flies at the target and may set it alight | `fuel` |
| `lightning` | A bolt on the target; the discharge also hits those standing right next to it | `energy` |
| `rocket` | A rocket that flies straight and explodes where it hits | `warhead` |
| `mortar` | A shell in a high arc to where the target stood; may shell-shock players | `warhead` |
| `faf_missile` | A missile that follows its target and explodes on it | `guided` |
| `shield_generator` | When something hurts you, it takes 20 to 30 % of the hit, then rests 8 seconds | `shield_cell` |
| `teleport` | Flies to a target you pick with the controller and brings you there (2 rounds) | `phase_cell` |

The new ammo items are marked items (`/ir turret giveammo <player> <kind>` gives them); an ordinary item of the same
material doesn't count. A drone pays only for what really happened: a shot fired, a rocket launched, a friend really
healed, a hit the shield really softened, a teleport that really happened.

**Getting one.** Players buy drone types in the shop (`/ir shop`, or the shop button of the `/ir` menu) at the price
in the type file's `shop:` section (100 by default, paid through Vault; without an economy plugin only item prices
work). An admin can also give one with `/ir drone unlock <player> <type>`, for offline players too: the change is
written to the database. A player who is online on another server is changed on that server.

**Levels and groups.** Each type has the levels of the original BattleDrones files (2 to 4). `/ir drone upgrade
[type]`, or the upgrade button on the drone's menu page, pays for the next level (1000, 2000 and 3000 by default).
Every level can change any number and the drone's head, and can need a permission of its own (`permission:` under the
level). `groups:` in a type file gives a group its own levels. A player is in the group an admin set with
`/ir drone group <player> <group>`, or in a group listed in config.yml `drones.permission-groups` whose
`ironroost.drone.group.<group>` permission they have; a type without that group uses its `default` group.

**Menus.** `/ir` on its own opens the main menu: your turrets, your drones and the shop. On your drones' page a left
click brings a drone out or puts it away, and a right click opens its page (ammo, upgrade, repair, targets,
peacekeeping). Sneaking and right-clicking your own drone opens its page too.

**More you can turn on or change.**
- The swap-hands key (F) brings your last drone out or puts it away (`drones.hotkey`; with `sneak: true` only while
  sneaking, so F keeps swapping items otherwise).
- Warnings when a drone's health or ammo falls below set percentages (`drones.warnings`).
- `/ir drone repair` mends a drone for a price per health point (off by default: `drones.repair`).
- `/ir drone peacekeeping on` makes a drone shoot only players who attacked someone first.
- `/ir drone move` brings a parked drone to you.
- Prices for parking, sending a drone after its target and switching drones (`costs:` in a type file; free by default).
- `drones.max-out` limits how many drones can be out on the server at once (`ironroost.drone.bypass.limit` ignores it).
- `commands: on-kill:` in a type file runs console commands when the drone kills something (needs `commands` turned
  on in config.yml).

**Using it.**
1. Carry the ammo kind the type takes and run `/ir drone load` to put it in. `/ir drone unload` takes whole items back
   out. A drone with no ammo stops working.
2. `/ir drone activate <type>` summons it. It follows you, attacks monsters within range and only attacks players if
   you turn that on with `/ir drone target players on` (and PvP is allowed there). The healing drone looks for hurt
   friends instead, the shield generator waits for something to hurt you, and the teleport drone waits for you to pick
   a target with the controller (no need to switch to aiming by hand).
3. `/ir drone park` leaves it hovering where it is; run it again to have it follow you. `/ir drone deactivate` puts it
   away.

**Drone controller** (`/ir drone controller [player]`, an admin command): shift + right-click switches between
automatic and aiming by hand; left-click picks the mob or player you look at; right-click lets go; shift + left-click
sends the drone after its target and back. The usual target rules still apply to a target picked by hand. Each action
uses a little durability.

**What happens to it.**
- Other players can hit a drone where PvP is allowed. It heals slowly, and every few rounds it uses wear it down by
  one point (`wear-every-rounds`: 15 for the machine gun, 1 for lightning, 0 for teleport). At zero health it is destroyed: by default it goes back to level 1, has to be unlocked again and its
  ammo is lost (`dead:` in the type file).
- A drone goes away when its owner leaves, dies or enters a world drones aren't allowed in. With `resume-on-join` it
  comes back when the owner joins again, also on another server that shares the database.
- Damage a drone deals counts as the owner's attack: protection plugins treat it like the owner hitting the target,
  kills are credited to the owner, and mobs it hits turn on the owner.
- `/ir drone trust <player>` puts someone on your drone friends list: your drones never shoot them or their pets,
  and the healing drone heals them.
- Rockets, mortar shells and missiles deal the plugin's own damage where they explode, to everyone the drone may hurt
  there (checked again at the blast). The server's own explosion is only used when `break-blocks` or `set-fire` is
  turned on in the weapon file, and then it hurts nobody. The F&F missile now deals 1 to 6 damage within 3 blocks
  this way; the original did its damage with the server's explosion.

---

## Storage and several servers

Out of the box Ironroost keeps its data in one file, `plugins/Ironroost/data/ironroost.db` (SQLite). Nothing
else needs to be installed and there is nothing to set up.

To have **several servers behind a proxy** (Velocity or BungeeCord) share turrets, drones and player data, use a
MySQL or MariaDB database instead. Nothing is installed on the proxy.

1. Create a database and a user for it on your MySQL or MariaDB server.
2. On **every** server, in `config.yml` under `storage:`, set `type: mysql`, fill in the `mysql:` connection
   settings, and give each server its own `server-id` (for example `lobby`, `survival`).
3. Copy the same `ammo.yml`, `weapons/`, `turrets/` and `drones/` to every server. A server whose files
   differ from the others says so in the console and in `/ir status`.
4. Restart the servers.

How sharing works:

- A turret belongs to the server it was placed on. Only that server loads and changes it; the others can see it
  in the database.
- A player's own data (drones, their ammo and the drone friends list) can only be changed by the server the player is on. When a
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
  damaged, Ironroost doesn't start (loading without those changes could undo ammo already taken out); move the
  file out of the data folder to start without them. A file kept for another database (the `storage` settings or the
  table prefix changed meanwhile) is not written into this one: it is kept as `data/pending-writes.dat.other-storage-<time>`
  and the console says how to write it.

**Moving from SQLite to MySQL.** With nobody online, run `/ir migrate-storage sqlite mysql <server-id>` in the
console. It copies everything into the (empty) MySQL database set in `storage.mysql`, with this server's turrets
belonging to `<server-id>`. Then set `type: mysql` and `server-id: <server-id>` and restart. The SQLite file is
kept.

Storage settings are only read at start: `/ir reload` never switches databases. If they are wrong (for example
SQLite with a `server-id`, or a database that can't be reached), Ironroost doesn't start and the console says
what to fix, rather than starting with an empty database.

Ironroost 0.1 to 0.3 kept turrets in `data/turrets.yml`. The first start of this version moves them into the
database and keeps the old file as `data/turrets.yml.imported`.

---

## Commands

The main command is `/ironroost`, shortened to `/ir`. Turret commands are under `/ir turret`;
`/ir help` and `/ir turret help` list the commands you can use.

| Command | Use | Permission (default) |
| --- | --- | --- |
| `/ir turret help` | List the commands you can use | `ironroost.turret.command.help` (everyone) |
| `/ir turret types` | List turret types | `ironroost.turret.command.types` (everyone) |
| `/ir` or `/ir menu` | Open the main menu (turrets, drones, shop) | everyone |
| `/ir shop` | Open the drone shop | everyone |
| `/ir ammo` | List the ammo kinds and what each item is worth | everyone |
| `/ir turret list [player\|all] [page]` | List turrets | `ironroost.turret.command.list` (everyone); others' need `ironroost.turret.command.list.others` (OP) |
| `/ir turret list network [page]` | Every turret of every server sharing the database, with its server | `ironroost.turret.command.list.others` (OP) |
| `/ir turret info [id]` | Show a turret (no id = the one you're looking at) | `ironroost.turret.command.info` (everyone) |
| `/ir turret trust <player> [id\|all]` | Add someone to the trusted list (`all` = all your turrets; they needn't be online but must have joined before) | `ironroost.turret.command.trust` (everyone) |
| `/ir turret untrust <player> [id\|all]` | Remove someone from the trusted list | `ironroost.turret.command.untrust` (everyone) |
| `/ir turret trusted [id]` | Show the trusted list | `ironroost.turret.command.trusted` (everyone) |
| `/ir turret give <player> <type> [amount] [level]` | Give turret items (any level) | `ironroost.turret.command.give` (OP) |
| `/ir turret giveammo <player> <ammo> [amount]` | Give ammo (codes are the kinds in `ammo.yml`) | `ironroost.turret.command.giveammo` (OP) |
| `/ir turret setlevel <id> <level>` | Set a turret's level (free) | `ironroost.turret.command.setlevel` (OP) |
| `/ir turret setammo <id> <shots>` | Set a turret's ammo (can't be taken out) | `ironroost.turret.command.setammo` (OP) |
| `/ir turret sethealth <id> <health\|full>` | Set a turret's health | `ironroost.turret.command.sethealth` (OP) |
| `/ir turret tp <id>` | Teleport to a turret | `ironroost.turret.command.tp` (OP) |
| `/ir turret remove [id]` | Remove a turret as an admin | `ironroost.turret.command.remove` (OP) |
| `/ir turret pardon <player>` | Forgive a player so peacekeeping turrets stop attacking them for earlier aggression | `ironroost.turret.command.pardon` (OP) |
| `/ir drone activate <type>` | Summon your drone | `ironroost.drone.use` (everyone) |
| `/ir drone deactivate` | Put your drone away | `ironroost.drone.use` (everyone) |
| `/ir drone park` | Leave the drone where it is, or have it follow you again | `ironroost.drone.use` (everyone) |
| `/ir drone load [type]` / `unload [type]` | Put the ammo you carry in, or take it back out as whole items | `ironroost.drone.use` (everyone) |
| `/ir drone info` | Your drones: level, health, ammo, whether one is out | `ironroost.drone.use` (everyone) |
| `/ir drone trust <player>` / `untrust <player>` / `trusted` | Your drone friends list (up to 100 players) | `ironroost.drone.use` (everyone) |
| `/ir drone target <players\|monsters\|animals\|others> <on\|off> [type]` | Choose what your drone shoots | `ironroost.drone.use`; players also need `ironroost.drone.target.players` (everyone) |
| `/ir drone menu` | Your drones' menu page | `ironroost.drone.use` (everyone) |
| `/ir drone buy <type>` | Buy a drone type | `ironroost.drone.shop.<type>` or `ironroost.drone.shop.all` (everyone) |
| `/ir drone upgrade [type]` | Pay for the next level | `ironroost.drone.upgrade` (everyone) |
| `/ir drone repair [type]` | Pay to repair your drone (when turned on) | `ironroost.drone.repair` (everyone) |
| `/ir drone move` | Bring your parked drone to you | `ironroost.drone.use` (everyone) |
| `/ir drone peacekeeping [on\|off] [type]` | Shoot only players who attacked first | `ironroost.drone.use` (everyone) |
| `/ir drone list [player]` | A player's drones | `ironroost.drone.use`; others' need `ironroost.drone.command.list.others` (OP) |
| `/ir drone unlock <player> <type>` / `lock <player> <type>` | Unlock or lock a drone type for a player (offline too) | `ironroost.drone.command.unlock` (OP) |
| `/ir drone setlevel <player> <type> <level>` | Set a player's drone level (free) | `ironroost.drone.command.setlevel` (OP) |
| `/ir drone group <player> <group>` | Put a player in a drone group (`default` takes them out) | `ironroost.drone.command.group` (OP) |
| `/ir drone prune` | Remove drone bodies left in the world that belong to no drone | `ironroost.drone.command.prune` (OP) |
| `/ir drone controller [player]` | Give a drone controller | `ironroost.drone.command.controller` (OP) |
| `/ir reload` | Reload all settings | `ironroost.turret.command.reload` (OP) |
| `/ir status` | Version, storage, database connection, other servers sharing it, and which optional plugins were found | `ironroost.command.status` (OP) |
| `/ir migrate-storage sqlite mysql <server-id>` | Copy all data from SQLite to MySQL/MariaDB (console only, nobody online) | console |

The id is each turret's code, shown by `/ir turret list` and `/ir turret info`. The first few characters are enough
(for example `/ir turret info 3fa2`).

**Shortcuts.** Turn on `command-aliases` in config.yml for shortcuts such as `/st` (for `/ir turret`) and `/bd` (for
`/ir drone`). They are added when the server starts; a name another plugin uses (registered already, or written in
its plugin.yml even if that plugin starts after Ironroost) stays that plugin's and is skipped with a warning. If another plugin also uses `/ir`, `/ironroost` always works.

---

## Permissions

"OP" means only operators have it by default; `ironroost.admin` includes these. A permissions plugin
(for example LuckPerms) can give them to any group.

| Permission | Use | Default |
| --- | --- | --- |
| `ironroost.turret.use` | Open your own turrets' menus and change settings | everyone |
| `ironroost.turret.place` | Place turrets | everyone |
| `ironroost.turret.place.all` | Place every type | everyone |
| `ironroost.turret.place.<type>` | Place one type (used when the type file's `permission` is empty) | follows `place.all` |
| `ironroost.turret.upgrade` | Upgrade turrets | everyone |
| `ironroost.turret.upgrade.free` | Upgrade without paying | nobody |
| `ironroost.turret.repair` | Repair turrets (needs `repair.enabled`) | everyone |
| `ironroost.turret.repair.free` | Repair without paying | nobody |
| `ironroost.turret.ammo.infinite` | Your turrets need no ammo | nobody |
| `ironroost.turret.ammo.infinite.toggle` | Toggle infinite ammo for one turret on its ammo page | OP |
| `ironroost.turret.limit.<tier>` | Use the limit in `limits.tiers.<tier>` (bundled: vip, mvp, unlimited) | nobody |
| `ironroost.bypass` | Turrets never attack this player | nobody |
| `ironroost.turret.bypass.world` | Place turrets in disallowed worlds | OP |
| `ironroost.turret.bypass.limit` | Ignore turret limits | OP |
| `ironroost.turret.bypass.spacing` | Ignore turret spacing | OP |
| `ironroost.turret.bypass.towny` | Ignore Towny placement rules | OP |
| `ironroost.turret.bypass.area` | Build next to other players' turrets | OP |
| `ironroost.drone.use` | Summon, park and put away your drones, load ammo, keep a drone friends list | everyone |
| `ironroost.drone.type.all` | Use every drone type you unlocked | everyone |
| `ironroost.drone.type.<type>` | Use one drone type (set it to false to forbid one type) | follows `type.all` |
| `ironroost.drone.target.players` | Let your drones shoot players where PvP is allowed | everyone |
| `ironroost.drone.ammo.infinite.<type>` | That drone type needs no ammo (it still wears down) | nobody |
| `ironroost.drone.shop.all` | Buy every drone type in the shop | everyone |
| `ironroost.drone.shop.<type>` | Buy one type (set it to false to keep one type out of the shop for someone) | follows `shop.all` |
| `ironroost.drone.upgrade` / `ironroost.drone.repair` | Upgrade / repair your drones | everyone |
| `ironroost.drone.upgrade.free` / `ironroost.drone.repair.free` | Upgrade / repair without paying | nobody |
| `ironroost.drone.costs.free` | Park, pursue and switch drones without paying (`costs:` in type files) | nobody |
| `ironroost.drone.group.<group>` | Be in a group listed in `drones.permission-groups` | nobody |
| `ironroost.drone.bypass.limit` | Summon a drone when `drones.max-out` is reached | OP |
| `ironroost.command.status` | Use `/ir status` | OP |
| `ironroost.admin` | Admin: open any turret's menu, change locked options, remove or repair any turret, use every command | OP |

`ironroost.admin` **doesn't include** `ironroost.bypass`, `upgrade.free`, `repair.free`, `ammo.infinite`,
`drone.ammo.infinite.*`, `drone.upgrade.free`, `drone.repair.free`, `drone.costs.free` or `limit.*`. Give those separately, so admins aren't accidentally immune or upgrading for free.

Command permissions are in the table in the previous section.

---

## Languages

The whole server uses **one language**, set by `language:` in `config.yml`:

```yaml
language: zh_tw   # en_us = English (default), zh_tw = Traditional Chinese
```

Menus, chat messages, holograms, damage numbers and item names all use it, for every player and the
console. Run `/ir reload` after changing it.

**Changing text**: every text is in `lang/<code>.yml`. Edit the file of the language you use and run
`/ir reload`. Setting a line to `""` turns that message off. Anything missing from your file comes from
the bundled file of the same language, and then from English.

**Adding a language**: copy `lang/en_us.yml` to `lang/<code>.yml` (for example `ja_jp.yml` for Japanese),
translate the quoted text, set `language: ja_jp` and run `/ir reload`. No code changes are needed.

**Each player in their own language**: this plugin doesn't do that itself. Use a translation plugin such
as Triton, which translates the plugin's messages for each player.

**What the language setting doesn't change**:

- **Items already in someone's inventory**: an item's name is written when the item is made, and doesn't
  change if you switch languages later. The plugin recognizes turrets and ammo by a hidden tag on the item,
  so they work whatever language their name is in.
- **Server logs and config error messages**: the list of config mistakes shown at startup and by
  `/ir reload` is in English, because the config files are in English and the messages quote the setting
  names so they can be matched up.
- **Command and permission descriptions in `plugin.yml`**: these are in English. The descriptions in
  `/ir turret help` follow the language.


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
     so victims aren't shot.
   - The owner and trusted players hitting their own turret don't count.
   - Whether attacking pets or villagers counts can be set (it doesn't by default).
   - With `only-in-range: false`, attacking anyone anywhere on the server counts.
2. **They hold a dangerous item**: flint and steel, TNT, a lava bucket, a fire charge, an end crystal or
   a respawn anchor in either hand (the list can be changed).

**Also:**
- `default-on: true` makes newly placed turrets start in peacekeeping mode.
- `spare-animals` and `spare-others` make peacekeeping turrets leave animals and other mobs alone too.
- Admins can run `/ir turret pardon <player>` so turrets stop attacking that player for what they just did.
- Trusted players and town members (with Towny) are still never attacked.
- To give one type different peacekeeping rules, add a `peacekeeping:` section to its `turrets/*.yml`.
- To remove the feature: `peacekeeping.enabled: false`, and the button disappears from the menu.

---

## Paying money for upgrades and repairs

### What you need
**Vault** and an **economy plugin** that works with Vault. The turret plugin takes and refunds money
through Vault; nothing else needs setting up.

Without them, upgrades that cost money show as unavailable and can't be bought, and the repair button
explains that paying isn't possible right now. The console also warns at startup that money is
configured but no economy plugin was found.

### Making an upgrade cost money
Add `money:` under a level's `cost:` in `turrets/*.yml`, for example:

```yaml
levels:
  2:
    damage: 5
    cost:
      items:
        IRON_INGOT: 16
      money: 1000
```

Level 2 then costs 16 iron ingots **and** 1000. With only `money:` it costs only money. The bundled
turrets only cost items; add money yourself if you want it.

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

1. Open `plugins/Ironroost/turrets/example-custom.yml` (a poison turret template with a comment on
   every setting).
2. **Copy** the file under any name, for example `poison.yml`.
3. Change its `id` (unique per type; lowercase letters, digits, `_` and `-` only) and set `enabled` to `true`.
4. Change the block, the weapon and the stats (don't reuse another type's block). Write the name and description
   under `turret-types.<id>` in the language file you use (a language file without it uses English, and
   with no English name the id is shown).
5. Run `/ir reload`. Mistakes are listed in chat and the console.
6. Get the new turret with `/ir turret give <player> <id>`.

**What you can change (the template has examples of all of these):**

| Section | Contents |
| --- | --- |
| `block`, `item-model` | Looks: block and resource pack model |
| `display-name`, `lore` | Optional. If set, everyone sees this text whatever their language; if not, the language files' `turret-types.<id>` is used |
| `weapon` | The weapon from `weapons/` it fires: `burst` (instant hit), `siege` (lobbed shell), `slowness` (potion effect), `healing` (heals), or one of your own |
| `permission` | Permission needed to place it (empty = `ironroost.turret.place.<id>`) |
| `damage-type` | Damage type, which affects armor and death messages (for example `minecraft:magic` ignores armor). Comes from the weapon unless set here |
| `defaults`, `player-can-change`, `allowed-priorities` | Who it targets when placed and whether players can change that |
| `ammo` | Starting ammo; whether it needs ammo, which kinds and shots used per attack come from the weapon unless set here |
| `levels` | Per level: range, damage, attack interval, targets at once, accuracy, ammo capacity, health, crits, upgrade cost (`items:` and `money:` under `cost:`) and the permission needed. Unset values carry over from the level before |
| `effects` | Particles and sounds for firing and hits (from the weapon unless set here) |
| `on-hit` | Effects on hit (potions, fire, freezing, knockback, pulling, commands) |
| `head` | The head's item, size and height |
| `targeting`, `peacekeeping`, `owner-offline`, `health`, `critical`, `armor`, `kills`, `repair` | Override the `config.yml` section of the same name for this type only |
| `placement` | Most turrets of this type per player, and the fewest blocks from other turrets |

You can also change the five bundled types by editing their files. To drop one, set its `enabled` to
`false` (or delete the file; deleted bundled files aren't put back).

**Your own weapon.** Copy a file in `weapons/`, change its `id`, pick a `behavior` (`hitscan` instant hit,
`siege` lobbed shell, `slowness` hit and slow, `healing` heal friends), and set its damage, `cooldown-ticks`,
`accuracy`, `targeting.max-targets`, `ammo` and `effects`. Damage can also be a range:
`damage: {min: 3.5, max: 5, bonus-roll-chance: 0.45}` hits for 3.5, and with a 45% chance for a random
amount up to 5 (accuracy decides whether it hits at all). A turret type or level that sets only part of it,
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
| `%ironroost_active%` | The type id of the drone that is out (empty when none) |
| `%ironroost_health%` / `_health_max` / `_health_percent` | Its health (the same as the `drone_health` ones) |
| `%ironroost_ammo%` / `_ammo_max` / `_ammo_percent` | Its rounds (the same as the `drone_ammo` ones) |
| `%ironroost_parked%` / `%ironroost_stationary%` | `true` when it is parked / is a type that stays where it is |
| `%ironroost_group%` | The player's drone group |
| `%ironroost_turrets_total%` | How many turrets the player has on every server sharing the database |
| `%ironroost_drone%` / `%ironroost_drone_name%` | The type id / name of the drone that is out |
| `%ironroost_drone_level%` / `%ironroost_drone_max_level%` | Its level / highest level |
| `%ironroost_drone_health%` / `_health_max` / `_health_percent` | Its health |
| `%ironroost_drone_ammo%` / `_ammo_max` / `_ammo_percent` | Its rounds |
| `%ironroost_drone_mode%` | `follow`, `park` or `pursue` |
| `%ironroost_drone_group%` | The player's drone group |
| `%ironroost_drones_unlocked%` | How many drone types the player has |
| `%ironroost_turrets%` | How many turrets the player has on this server |

---

## For plugin developers

Other plugins can use Ironroost through `tw.sunlittown.ironroost.api.IronroostApi.get()` (add Ironroost to
`softdepend`): read players' drones and turrets, add drone weapons of their own (`registerDroneWeapon` with a
`tw.sunlittown.ironroost.api.weapon.CustomDroneWeapon`; Ironroost picks the targets, pays for each action the weapon
reports with `shot.fired()` and deals damage in the owner's name through `shot.strike`), and listen to events in
`tw.sunlittown.ironroost.api.event`: turrets placed and removed, units firing, hitting and killing, drone purchases and
upgrades of drones and turrets (both can be cancelled; nothing is paid then) and a player's drone data being loaded.
Everything an addon needs is in the `tw.sunlittown.ironroost.api` packages; other packages are Ironroost's own and can
change in any version. The API has its own version (`IronroostApi.VERSION`, now 1.0); a new minor version only adds
things. There is no API for adding turret weapons yet. The full reference, with examples, is in
[docs/API.md](docs/API.md).

---

## Coming from SunlitTurrets or BattleDrones

- Remove `SunlitTurrets` and `BattleDrones` from the `plugins/` folder. Ironroost refuses to start while either is installed.
- Nothing is imported: turrets, drones, coins and items from those plugins don't carry over.
- The command is now `/ir turret ...` instead of `/st ...`, and `/ir reload` reloads everything.
- Permissions are renamed: `sunlitturrets.admin` → `ironroost.admin`, `sunlitturrets.bypass` → `ironroost.bypass`,
  and every other `sunlitturrets.<name>` → `ironroost.turret.<name>`. Update your permissions plugin.
- BattleDrones permissions don't carry over either. The table below lists the closest Ironroost permission for each.

**What changes for players and server owners coming from BattleDrones**
- The seven drones that used to fire without paying for it (laser, flamethrower, lightning, rocket, mortar, F&F missile,
  shield) now really use ammo, and only for what really happened.
- Wear works as the drone files say: every `wear-every-rounds` rounds take one health point.
- Range and protection are checked the same way for every shot: a drone never shoots past its range, through walls or
  at someone a protection plugin protects, also when aimed by hand.
- BattleDrones' own coins are gone: prices are Vault money, items, or both.
- Old drone items, controllers, coins and permissions no longer work; there is a new drone controller
  (`/ir drone controller`).
- Rockets, mortar shells and missiles deal the plugin's own explosion damage, the lightning's explosion is only a visual,
  and the teleport drone doesn't wear down (it used to lose health on every tick).

| BattleDrones permission | Ironroost | Note |
| --- | --- | --- |
| `battledrones.player.help` | none needed | `/ir help` lists what you may use |
| `battledrones.player.drone`, `.activate`, `.deactivate`, `.park`, `.move` | `ironroost.drone.use` | everyone by default |
| `battledrones.player.menu`, `battledrones.gui.menu.<type>` | `ironroost.drone.use`, `ironroost.drone.type.<type>` | `type.all` is everyone by default |
| `battledrones.player.shop`, `battledrones.gui.shop.<type>` | `ironroost.drone.shop.all`, `ironroost.drone.shop.<type>` | everyone by default |
| `battledrones.gui.toggle.players` | `ironroost.drone.target.players` | monsters, animals and others need no permission |
| `battledrones.gui.toggle.monsters`, `.animals` | none needed | |
| `battledrones.player.controller`, `.controller.follow` | none needed | holding a controller is enough; admins give it |
| `battledrones.bypass.controller.durability` | none | set `drones.controller.durability` values to 0 |
| `battledrones.bypass.ammo.<type>` | `ironroost.drone.ammo.infinite.<type>` | the drone still wears down |
| `battledrones.bypass.drone-amount` | `ironroost.drone.bypass.limit` | for `drones.max-out` |
| `battledrones.bypass.activate`, `.drone-worlds.*` | none | allowed worlds are config.yml `drones.worlds` |
| `battledrones.admin.unlock`, `.lock` | `ironroost.drone.command.unlock` | `/ir drone unlock` / `lock`, offline players too |
| `battledrones.admin.group` | `ironroost.drone.command.group` | |
| `battledrones.admin.prune` | `ironroost.drone.command.prune` | |
| `battledrones.admin.give` | `ironroost.drone.command.controller` | `/ir drone controller`; ammo with `ironroost.turret.command.giveammo` |
| `battledrones.admin.reload` | `ironroost.turret.command.reload` | `/ir reload` reloads everything |
| `battledrones.admin.deactivate` | none | |
| `battledrones.admin.coins` | none | use your economy plugin |
| `battledrones.admin.save`, `.update` | none | data is saved on its own; there is no update check |
| `battledrones.admin.message`, `.actionbar`, `.broadcast`, `.sound` | none | use another plugin for these |
| `battledrones.*`, `battledrones.admin.*` | `ironroost.admin` | `ironroost.admin` doesn't include the free and infinite permissions |

---

## Known limits

- Version 0.7.0 (turrets and the machine-gun drone) was tried on a real Paper 26.4 test server. The nine drone types
  added in 0.8.0, the shop, levels, menus, placeholders and API added in 0.9.0, and the changes of 1.0.0 were only
  tested automatically on a simulated server (all 811 tests pass) and against real MySQL 8.0.46 and MariaDB 10.11.14
  databases (868 tests each, two or three plugin copies sharing one database), not yet on a real server. Try a new
  version on a test server first; the checklists are in `docs/real-server-test-m07.md`, `-m08.md` and `-m09.md`.
- A server that already has `drones/` files from 0.7.0 or 0.8.0 keeps them as they are, so it has no drone levels,
  head per level or shop prices. The console names each such file at start and on `/ir reload`; rename it (keep your
  own edits) and reload to get the new one.
- BattleDrones' `ability-commands` and `chance-commands` were not brought over; only commands on a kill
  (`commands: on-kill:` in a drone file) are.
- A turret's health and damage don't count as its owner's attack (drones' do), so protection plugins without a hook
  in Ironroost can cancel turret damage but can't tell which player owns the turret.
- Command shortcuts (`command-aliases`) can't see commands that Paper plugins register in code (with a
  `paper-plugin.yml` and no commands in it); if such a plugin uses one of the names, remove it from the list.
- If a running server stops renewing its `server-id` for longer than `storage.lease.seconds` (the database was
  unreachable, or the server froze) and another server takes that id meanwhile, the first one warns once in the console
  and carries on; version checks keep the two from overwriting each other's data, but give each server its own id.
- How busy the homing missile drone is on a large server (it checks its target every tick) hasn't been measured.
- How rockets, mortar shells, missiles, flame jets, lightning, the shield and the teleport look and feel in the game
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

Developer notes (building, project structure, tests, releases): [CONTRIBUTING.md](CONTRIBUTING.md)
