# SunlitTurrets 1.3.0

English | [繁體中文](README.zh-TW.md)

A turret plugin for Paper 26.4 servers. Players place a turret block and the turret attacks targets in
range on its own. Right-clicking a turret opens its menu, where the owner chooses whether it attacks
players, monsters, animals or other mobs, who it attacks first, turns peacekeeping on or off, manages
the trusted list, loads ammo, upgrades and repairs it.

This guide is written for server owners and needs no programming.

---

## Contents

1. [Features](#features)
2. [Installing](#installing)
3. [Required and optional plugins](#required-and-optional-plugins)
4. [Where the files are and how to edit them](#where-the-files-are-and-how-to-edit-them)
5. [What each config.yml section does](#what-each-configyml-section-does)
6. [Commands](#commands)
7. [Permissions](#permissions)
8. [Languages](#languages)
9. [Peacekeeping](#peacekeeping)
10. [Paying money for upgrades and repairs (with SunlitEconomy)](#paying-money-for-upgrades-and-repairs-with-sunliteconomy)
11. [Making your own turret types](#making-your-own-turret-types)
12. [Upgrading from an older version](#upgrading-from-an-older-version)
13. [Known limits](#known-limits)

---

## Features

- **Five bundled turret types** (one `types/*.yml` file each, every value can be changed, 5 levels each):
  - **Burst turret** (`burst.yml`, block: lodestone): a basic turret that hits instantly.
  - **Siege turret** (`siege.yml`, block: chiseled polished blackstone): fires a lobbed shell that
    explodes over an area, with less damage towards the edge. It **doesn't break blocks** by default.
  - **Slowness turret** (`slowness.yml`, block: packed ice): applies Slowness, and targets mobs that
    aren't slowed yet first.
  - **Healing turret** (`healing.yml`, block: sea lantern): heals the owner, trusted players, town
    members and pets. Needs no ammo by default.
  - **Custom example** (`example-custom.yml`, disabled by default): a fully commented template to copy
    for a new turret.
- **Menu**: right-click a turret. Turn it on or off, choose targets (players / monsters / animals /
  other), priority (nearest, farthest, lowest health, highest health), peacekeeping, trusted list,
  ammo, upgrade, repair and removal.
- **Peacekeeping**: only attacks players who struck first or hold dangerous items; monsters are still
  attacked. See [Peacekeeping](#peacekeeping).
- **Trusted list**: players on it and their pets are never attacked.
- **Ammo**: each type can require ammo and choose which kinds. A turret with no ammo stops firing.
- **Upgrades**: pay items, money or both to raise the level (range, damage, health, ammo capacity and so on).
- **Turret health**: players, arrows and explosions can damage turrets; they heal slowly after a while
  without being hit.
- **Repair** (off by default): pay money to restore a damaged turret's health.
- **Critical hits, armor, on-hit effects, kill drops, damage numbers, turning heads, holograms**: each
  can be turned on or off and tuned.
- **Server rules**: Towny town protection, world blacklist or whitelist, per-player limits (tiered by
  permission), spacing between turrets, an area around each turret that others can't build in,
  holding fire while the owner is offline, and never shooting players where PvP is off (world setting,
  Towny towns, WorldGuard regions).
- **Language files**: all text (menus, messages, holograms, damage numbers, item names) is in a language
  file you can edit. The whole server uses one language, chosen in `config.yml` (English and Traditional
  Chinese are bundled). To show each player their own language, use a translation plugin such as Triton.
  See [Languages](#languages).

---

## Installing

1. Check that the server runs **Paper 26.4** on **Java 25**.
2. Put `SunlitTurrets-1.3.0.jar` in the server's `plugins/` folder.
3. (Only to charge money for upgrades or repairs) install Vault and an economy plugin too. See the next section.
4. Restart the server. The first start creates `plugins/SunlitTurrets/` with every config file.
5. Give yourself a turret to try: `/st give <your name> burst`, place it and right-click it.

If a config file has a mistake, the console lists it at startup and the plugin carries on with the
default value rather than failing.

---

## Required and optional plugins

| Plugin | Required? | Used for |
| --- | --- | --- |
| Paper 26.4 | Yes | The server itself |
| Vault | No | Only for paying money for upgrades or repairs |
| An economy plugin (for example SunlitEconomy) | No | Installed with Vault so there is money to take |
| Towny | No | Hooked in automatically: limits where turrets go, and spares town, nation and ally members |
| WorldGuard | No | Hooked in automatically: turrets don't shoot players in regions where PvP is denied |
| Triton (or another translation plugin) | No | Only if you want each player to see their own language |

The plugin works with none of them. Without Vault or an economy plugin, anything that costs money shows
as unavailable in the menu. Nothing breaks and nobody upgrades for free.

---

## Where the files are and how to edit them

Everything is in `plugins/SunlitTurrets/`:

| File | Contents |
| --- | --- |
| `config.yml` | Shared settings (explained section by section below) |
| `menus.yml` | Menu layout: which slot each button uses, its icon, and whether it's hidden |
| `lang/en_us.yml`, `lang/zh_tw.yml` | All text seen in the game, one file per language. The server uses the one set in `config.yml`; see [Languages](#languages) |
| `types/*.yml` | One file per turret type: block, attack, stats per level, upgrade costs, ammo |
| `data/turrets.yml` | Placed turrets. **Don't edit by hand** |

After editing any file, run `/st reload` in game. There is no need to restart. Turrets already placed
follow the new settings.

Text uses MiniMessage for colors, for example `<gold>gold text` or `<gray>gray text`.

Every setting has a comment in the file. This guide says what each section is for; the comments give the details.

---

## What each config.yml section does

Many sections can also be written in a `types/*.yml` file under the same name to change just that type
(marked "per type" below).

### Basics

| Setting | Use |
| --- | --- |
| `language` | The language of everything the plugin shows, for the whole server (`en_us` or `zh_tw`, default `en_us`). See [Languages](#languages) |
| `scan-interval-ticks` | How often turrets look for targets (20 ticks = 1 second). Lower reacts faster and costs more |
| `max-sight-checks-per-scan` | The most mobs checked for a wall in the way per scan (default 24). Prevents lag next to mob farms |
| `autosave-seconds` | The longest time between saves of turret data |
| `debug` | Logs more to the console, for troubleshooting |

### `protection`: the turret block itself
Who can break a turret directly (only from the menu / the owner / anyone), whether breaking drops the
turret item, and protection against explosions, fire and block-moving mobs such as endermen. With turret
health on, explosions damage the turret instead.

### `interaction`: right-clicking a turret
Whether right-clicking opens the menu, whether sneaking with a block in hand places the block as
normal, and whether admins can open anyone's turret menu.

### `removal`: removing from the menu
Whether removal gives the turret item back, whether it drops on the ground when the inventory is full,
whether to ask for confirmation, and whether trusted players who can open the menu may remove the
turret (`trusted-can-remove`, off by default: only the owner and admins can remove it).

### `commands`
Entries per page in `/st list` and the most items `/st give` hands out at once.

### `targeting`: choosing targets (per type)
Whether to shoot through walls, whether to attack invisible or vanished players, creative or spectator
players, the owner and their pets, named mobs, mob types never to attack (armor stands by default), and
moving a mob type into another category.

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
too). Checked at the turret and where the player stands. On by default; each source can be switched off:
the world's own pvp setting, Towny towns with PvP off, and WorldGuard regions with the `pvp` flag denied.

### `worlds`
A blacklist (listed worlds can't have turrets) or whitelist (only listed worlds can), and whether
turrets already in a disallowed world hold fire.

### `limits`
10 turrets per player by default. Permissions raise it in tiers (bundled: VIP 20, MVP 40, unlimited);
you can add tiers. You can also limit turrets per chunk. Per-type limits are `placement.max-per-player`
in `types/*.yml`.

### `spacing`
The fewest blocks between two turrets (default 3), optionally only for the same owner's turrets.

### `near-turret`: the area around a turret
Within a few blocks of a turret others can't place or break blocks, and explosions, pistons, fire,
water, lava and endermen can't change it. The owner and trusted players can be exempt.

### `ammo`
The switch for the whole ammo feature, default capacity, telling the owner when ammo runs out, what
happens to ammo when a turret is removed or destroyed, whether trusted players can load or take ammo,
whether starting ammo comes only with brand-new turret items (`starting-ammo-only-new-items`, on by
default, so picking a turret up and placing it again doesn't give it again), and the **ammo list**
`ammo.items`: arrows (1 shot), spectral arrows (2), TNT (4) and a special "turret magazine" (32, only
the ones `/st giveammo` hands out). Ammo and item costs only take ordinary items: renamed items, items
with lore, a custom model or enchantments, and items from other plugins are left alone. You can add
ammo kinds. Which ammo each type uses is in `ammo` in
`types/*.yml`.

### `upgrade`
The switch for upgrades, who can upgrade (only the owner / anyone who can open the menu), confirmation,
the upgrade sound, telling the owner when someone else upgrades their turret, and whether the level is
kept when a turret is picked up and placed again. Stats and costs per level are in `levels` in `types/*.yml`.

### `money`
Whether paying money is allowed, and whether amounts with decimals are rounded up to whole numbers
(keep this `true` with SunlitEconomy). See [Paying money](#paying-money-for-upgrades-and-repairs-with-sunliteconomy).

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
`types/*.yml`.

### `critical`: critical hits (per type)
The switch, default chance and multiplier, whether healing turrets can crit, and the crit sound and
particles. Chance and multiplier per level are `crit-chance` and `crit-multiplier` in `types/*.yml`.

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
`head` in `types/*.yml`.

### `menus.yml`
For each menu page, each button's slot (`slot`, from 0, 9 per row), item (`material`), icons for
different states (for example `material-on` / `material-off`, `material-max`, `material-denied`), and
`hidden: true` for buttons you don't want. Button text is under `menu:` in the language files.

---

## Commands

The main command is `/sunlitturrets`, shortened to `/st`, `/turret` or `/turrets`. `/st help` lists the
commands you can use.

| Command | Use | Permission (default) |
| --- | --- | --- |
| `/st help` | List the commands you can use | `sunlitturrets.command.help` (everyone) |
| `/st types` | List turret types | `sunlitturrets.command.types` (everyone) |
| `/st list [player\|all] [page]` | List turrets | `sunlitturrets.command.list` (everyone); others' need `sunlitturrets.command.list.others` (OP) |
| `/st info [id]` | Show a turret (no id = the one you're looking at) | `sunlitturrets.command.info` (everyone) |
| `/st trust <player> [id\|all]` | Add someone to the trusted list (`all` = all your turrets; they needn't be online but must have joined before) | `sunlitturrets.command.trust` (everyone) |
| `/st untrust <player> [id\|all]` | Remove someone from the trusted list | `sunlitturrets.command.untrust` (everyone) |
| `/st trusted [id]` | Show the trusted list | `sunlitturrets.command.trusted` (everyone) |
| `/st give <player> <type> [amount] [level]` | Give turret items (any level) | `sunlitturrets.command.give` (OP) |
| `/st giveammo <player> <ammo> [amount]` | Give ammo (codes are in `ammo.items` in `config.yml`) | `sunlitturrets.command.giveammo` (OP) |
| `/st setlevel <id> <level>` | Set a turret's level (free) | `sunlitturrets.command.setlevel` (OP) |
| `/st setammo <id> <shots>` | Set a turret's ammo (can't be taken out) | `sunlitturrets.command.setammo` (OP) |
| `/st sethealth <id> <health\|full>` | Set a turret's health | `sunlitturrets.command.sethealth` (OP) |
| `/st tp <id>` | Teleport to a turret | `sunlitturrets.command.tp` (OP) |
| `/st remove [id]` | Remove a turret as an admin | `sunlitturrets.command.remove` (OP) |
| `/st pardon <player>` | Forgive a player so peacekeeping turrets stop attacking them for earlier aggression | `sunlitturrets.command.pardon` (OP) |
| `/st reload` | Reload all settings | `sunlitturrets.command.reload` (OP) |

The id is each turret's code, shown by `/st list` and `/st info`. The first few characters are enough
(for example `/st info 3fa2`).

---

## Permissions

"OP" means only operators have it by default; `sunlitturrets.admin` includes these. A permissions plugin
(for example LuckPerms) can give them to any group.

| Permission | Use | Default |
| --- | --- | --- |
| `sunlitturrets.use` | Open your own turrets' menus and change settings | everyone |
| `sunlitturrets.place` | Place turrets | everyone |
| `sunlitturrets.place.all` | Place every type | everyone |
| `sunlitturrets.place.<type>` | Place one type (used when the type file's `permission` is empty) | follows `place.all` |
| `sunlitturrets.upgrade` | Upgrade turrets | everyone |
| `sunlitturrets.upgrade.free` | Upgrade without paying | nobody |
| `sunlitturrets.repair` | Repair turrets (needs `repair.enabled`) | everyone |
| `sunlitturrets.repair.free` | Repair without paying | nobody |
| `sunlitturrets.ammo.infinite` | Your turrets need no ammo | nobody |
| `sunlitturrets.ammo.infinite.toggle` | Toggle infinite ammo for one turret on its ammo page | OP |
| `sunlitturrets.limit.<tier>` | Use the limit in `limits.tiers.<tier>` (bundled: vip, mvp, unlimited) | nobody |
| `sunlitturrets.bypass` | Turrets never attack this player | nobody |
| `sunlitturrets.bypass.world` | Place turrets in disallowed worlds | OP |
| `sunlitturrets.bypass.limit` | Ignore turret limits | OP |
| `sunlitturrets.bypass.spacing` | Ignore turret spacing | OP |
| `sunlitturrets.bypass.towny` | Ignore Towny placement rules | OP |
| `sunlitturrets.bypass.area` | Build next to other players' turrets | OP |
| `sunlitturrets.admin` | Admin: open any turret's menu, change locked options, remove or repair any turret, use every command | OP |

`sunlitturrets.admin` **doesn't include** `bypass`, `upgrade.free`, `repair.free`, `ammo.infinite` or
`limit.*`. Give those separately, so admins aren't accidentally immune or upgrading for free.

Command permissions are in the table in the previous section.

---

## Languages

The whole server uses **one language**, set by `language:` in `config.yml`:

```yaml
language: zh_tw   # en_us = English (default), zh_tw = Traditional Chinese
```

Menus, chat messages, holograms, damage numbers and item names all use it, for every player and the
console. Run `/st reload` after changing it.

**Changing text**: every text is in `lang/<code>.yml`. Edit the file of the language you use and run
`/st reload`. Setting a line to `""` turns that message off. Anything missing from your file comes from
the bundled file of the same language, and then from English.

**Adding a language**: copy `lang/en_us.yml` to `lang/<code>.yml` (for example `ja_jp.yml` for Japanese),
translate the quoted text, set `language: ja_jp` and run `/st reload`. No code changes are needed.

**Each player in their own language**: this plugin doesn't do that itself. Use a translation plugin such
as Triton, which translates the plugin's messages for each player.

**What the language setting doesn't change**:

- **Items already in someone's inventory**: an item's name is written when the item is made, and doesn't
  change if you switch languages later. The plugin recognizes turrets and ammo by a hidden tag on the item,
  so they work whatever language their name is in.
- **Server logs and config error messages**: the list of config mistakes shown at startup and by
  `/st reload` is in English, because the config files are in English and the messages quote the setting
  names so they can be matched up.
- **Command and permission descriptions in `plugin.yml`**: these are in English. The descriptions in
  `/st help` follow the language.

**Coming from an older version**: the `language:` section that 1.1.0 to 1.2.0 used (each player in their
own language) is replaced automatically by `language: <code>`, using the old `default` (normally `en_us`).
A one-time note is shown in the console. The old bundled Chinese names written into `types/*.yml` and the
ammo in `config.yml` are treated as unset and replaced by the language files. Names you changed yourself
are shown as you wrote them.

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
- Admins can run `/st pardon <player>` so turrets stop attacking that player for what they just did.
- Trusted players and town members (with Towny) are still never attacked.
- To give one type different peacekeeping rules, add a `peacekeeping:` section to its `types/*.yml`.
- To remove the feature: `peacekeeping.enabled: false`, and the button disappears from the menu.

---

## Paying money for upgrades and repairs (with SunlitEconomy)

### What you need
**Vault** and an **economy plugin** (for example SunlitEconomy). The turret plugin takes and refunds money
through Vault; nothing else needs setting up.

Without them, upgrades that cost money show as unavailable and can't be bought, and the repair button
explains that paying isn't possible right now. The console also warns at startup that money is
configured but no economy plugin was found.

### Making an upgrade cost money
Add `money:` under a level's `cost:` in `types/*.yml`, for example:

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

### Turning on repairs
Set `repair.enabled` to `true` in `config.yml` and an anvil "Repair" button appears in the main menu.
The button shows the price. If the player can't afford a full repair, by default they repair as much as
they can pay for (`allow-partial`). A turret can only be repaired 10 seconds after it was last hit
(`wait-after-damage-seconds`), so it can't be healed over and over during a fight. To price one type
differently, add a `repair:` section to its `types/*.yml`, for example `money-per-health: 5`.
`money-per-health: 0` makes repairs free and needs no economy plugin.

### Where the money goes with SunlitEconomy
We read SunlitEconomy's code. What it does:

- **Money taken goes back to the treasury.** Upgrade and repair payments don't disappear.
- **Refunds come from the treasury.** When a failed upgrade is refunded, the treasury pays the player
  back; no money is created.
- SunlitEconomy has a daily payout limit per plugin, but **money paid into the treasury the same day
  offsets refunds**, so refunding a payment that was just taken isn't blocked by the limit.
- SunlitEconomy only uses whole numbers. Prices with decimals (for example a 2.5 repair) are **rounded
  up** (to 3), and the menu shows the amount actually charged. Keep `money.whole-amounts` set to `true`.
- SunlitEconomy needs no special settings; going through Vault is the right way.

If a refund really fails (for example the economy plugin errors), the console logs who should have been
refunded and how much, asking an admin to pay it by hand. The player also gets a message. Please pay
them the amount shown in the console.

---

## Making your own turret types

1. Open `plugins/SunlitTurrets/types/example-custom.yml` (a poison turret template with a comment on
   every setting).
2. **Copy** the file under any name, for example `poison.yml`.
3. Change its `id` (unique per type; lowercase letters, digits, `_` and `-` only) and set `enabled` to `true`.
4. Change the block, attack and stats (don't reuse another type's block). Write the name and description
   under `turret-types.<id>` in the language file you use (a language file without it uses English, and
   with no English name the id is shown).
5. Run `/st reload`. Mistakes are listed in chat and the console.
6. Get the new turret with `/st give <player> <id>`.

**What you can change (the template has examples of all of these):**

| Section | Contents |
| --- | --- |
| `block`, `item-model` | Looks: block and resource pack model |
| `display-name`, `lore` | Optional. If set, everyone sees this text whatever their language; if not, the language files' `turret-types.<id>` is used |
| `attack` | How it attacks: `burst` (instant hit), `siege` (lobbed shell), `slowness` (potion effect), `healing` (heals) |
| `permission` | Permission needed to place it (empty = `sunlitturrets.place.<id>`) |
| `damage-type` | Damage type, which affects armor and death messages (for example `minecraft:magic` ignores armor) |
| `defaults`, `player-can-change`, `allowed-priorities` | Who it targets when placed and whether players can change that |
| `ammo` | Whether it needs ammo, which kinds, shots used per attack, and starting ammo |
| `levels` | Per level: range, damage, attack interval, targets at once, accuracy, ammo capacity, health, crits, upgrade cost (`items:` and `money:` under `cost:`) and the permission needed. Unset values carry over from the level before |
| `effects` | Particles and sounds for firing and hits |
| `on-hit` | Effects on hit (potions, fire, freezing, knockback, pulling, commands) |
| `head` | The head's item, size and height |
| `targeting`, `peacekeeping`, `owner-offline`, `health`, `critical`, `armor`, `kills`, `repair` | Override the `config.yml` section of the same name for this type only |
| `placement` | Most turrets of this type per player, and the fewest blocks from other turrets |

You can also change the five bundled types by editing their files. To drop one, set its `enabled` to
`false` (or delete the file; deleted bundled files aren't put back).

---

## Upgrading from an older version

From 1.2.0 to 1.3.0:

1. Stop the server, delete `SunlitTurrets-1.2.0.jar`, add `SunlitTurrets-1.3.0.jar` and start the server.
   Turrets and settings are kept.
2. What changes: the whole server now uses one language. The `language:` section in `config.yml` is
   replaced automatically by `language: <code>`, taking the old `default` (normally `en_us`). To show
   Chinese to everyone, set `language: zh_tw` and run `/st reload`. To show each player their own
   language, use a translation plugin such as Triton.

From 1.1.1 to 1.2.0:

1. Stop the server, delete `SunlitTurrets-1.1.1.jar`, add `SunlitTurrets-1.2.0.jar` and start the server.
   Turrets and settings are kept, and the new `no-pvp-areas` section is added to `config.yml`.
2. What changes:
   - **No-PvP areas** (on by default): turrets no longer shoot players where PvP is off. To keep the old
     behaviour, set `no-pvp-areas.enabled: false`.
   - **Ammo and item costs** now leave special items alone (renamed, with lore, a custom model,
     enchantments, or made by another plugin). Ordinary arrows, TNT and the like work as before, and
     ammo already loaded in turrets is kept. If you used a renamed or custom item as ammo on purpose,
     make it a `custom: true` ammo kind and hand it out with `/st giveammo`.
   - **Towny errors**: before, one error switched the town rules off until the next restart (everything
     was allowed). Now turrets can't be placed where the town rules apply and leave players alone while
     Towny fails, and the plugin tries again every minute.

From 1.1.0 to 1.1.1:

1. Stop the server, delete `SunlitTurrets-1.1.0.jar`, add `SunlitTurrets-1.1.1.jar` and start the server.
   Turrets and settings are kept; no settings change.
2. 1.1.1 fixes these problems:
   - After `/st reload`, turrets stopped shooting for as long as the server had been running. They now
     keep firing normally.
   - If another plugin let a turret placement through after this plugin said no (limits, Towny, worlds,
     permissions), the turret was still made. Now the rules are checked again and the placement is undone.
   - Players who left were remembered until the next restart, so the list grew on busy servers. Now only
     turret owners are kept, and only as long as the owner-offline grace time needs.
   - Damage numbers are only made when a player is close enough to see them, and players far away or in
     other worlds no longer cause extra copies in their language.
   - The floating text above turrets is only rebuilt when something on it changed.

From 1.0.1 to 1.1.0:

1. Stop the server, delete `SunlitTurrets-1.0.1.jar`, add `SunlitTurrets-1.1.0.jar` and start the server.
   Turrets and settings are kept.
2. `language: zh_tw` in `config.yml` is replaced automatically by the new `language:` section (see
   [Languages](#languages)), with a one-time note in the console. From then on each player sees their
   own game language, and English when there is no file for it. (1.3.0 goes back to one language for
   the whole server; see above.)
3. The language files gain the new `turret-types` (turret names and descriptions) and `ammo-items`
   (ammo names) automatically.
4. Newly created config files have English comments. Files already on your server aren't changed.

From 1.0.0 to 1.0.1:

1. Stop the server, delete `SunlitTurrets-1.0.0.jar`, add `SunlitTurrets-1.0.1.jar` and start the server.
   Turrets and settings are kept.
2. New settings are added to `config.yml` automatically: `max-sight-checks-per-scan`,
   `removal.trusted-can-remove` and `ammo.starting-ammo-only-new-items`. The defaults are the fixed
   behaviour; nothing needs changing.
3. 1.0.1 fixed these problems:
   - When another protection plugin blocks placing or breaking, there are no more turrets without a
     block, or items and ammo dropped while the block stays.
   - Picking a turret up and placing it again no longer gives starting ammo again (it could be farmed
     for free ammo before).
   - Trusted players who can open the menu can no longer remove the owner's turret from the menu (it
     can be allowed in the config).
   - The siege turret's `EVERYONE_EXCEPT_FRIENDS` blast no longer hits players with the bypass
     permission, players in creative or spectator mode, or players protected by peacekeeping.
   - Next to big groups of mobs, the wall checks per scan are capped to reduce lag.

From 0.x to 1.0.0:

1. Stop the server, delete the old `SunlitTurrets-0.x.jar`, add `SunlitTurrets-1.0.0.jar` and start the server.
2. **Placed turrets, levels, ammo, health and trusted lists are kept** (in `data/turrets.yml`).
3. New settings in `config.yml` and `menus.yml` (for example `money` and `repair`) **are added
   automatically**, and values you changed aren't overwritten.
4. New bundled turret types and ammo kinds are **added once only**; ones you deleted aren't put back.
5. New text in the language files (for example repair and money messages) is added automatically.
   **Lists of lines aren't updated**, though, such as the hologram's `display.lines`: an old server's
   language files don't gain the health line. To show health, either:
   - add a `- "<health>"` line to `display.lines` and `display.lines-no-ammo` in each language file
     (how health looks is set by `display.health` in the same section), or
   - delete the language files and run `/st reload` or restart, so new ones are created (your text
     changes are lost, so back them up first).
6. Repair is off by default; set `repair.enabled` to `true` to use it. The bundled turrets' upgrade
   costs haven't changed and still only cost items.

---

## Known limits

- This plugin **hasn't run on a real Paper 26.4 server yet**. Everything was tested automatically on a
  simulated server (all 296 tests pass). Try it on a test server first.
- The Towny, WorldGuard and Vault (economy) hooks were only tested with simulated data, not on a server with those
  plugins installed.
- Turning heads, holograms and damage numbers use the game's display entities, and haven't been seen
  with different resource packs.

---

Developer notes (building, project structure, tests, releases): [CONTRIBUTING.md](CONTRIBUTING.md)
