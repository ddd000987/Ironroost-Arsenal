# Real-server test script: shop, levels, menus, placeholders and the API (M09)

Everything added in 0.9.0 was tested on the simulated server only (`drone/DronePlayerFeaturesTest`,
`drone/DroneCommandsAndMenusTest`, `drone/PlaceholderTest`, `com.example.irtest.ExternalApiTest`,
`turrets/ammo/AmmoRateChangeTest`, `turrets/ammo/StaleWithdrawTest`). This script is what is worth checking by hand on
a **test** server. Each step says what to look for; record anything that looks wrong and what happened.

## Setup

- Paper 26.4, Java 25, `Ironroost-0.9.0.jar` in `plugins/`, plus Vault and an economy plugin (for example
  EssentialsX), and PlaceholderAPI with a plugin that shows placeholders (a scoreboard plugin, or `/papi parse`).
- **If this server ran 0.7.0 or 0.8.0:** rename `plugins/Ironroost/drones/` (keep it if you changed anything) before
  starting, so the new drone files with levels, heads per level and shop prices are written. `menus.yml` and the
  language files get the new entries by themselves.
- Two accounts, P and Q. Give P money (`/eco give P 10000`).

## Steps

1. **Main menu.** P runs `/ir` with nothing after it: a menu with turrets, drones and the shop. Each button opens its
   page; the back button returns. The drone pages show heads with the right textures.
2. **Shop.** `/ir shop`: every drone type with its price (100). Click one: 100 is taken and the type shows as owned.
   Click it again: nothing is taken. With the economy plugin removed (or Vault off) the shop says payment isn't
   available and the console warned at start that drone prices in money need Vault.
3. **Upgrade.** Summon the machine gun (`/ir drone activate machine_gun`), then `/ir drone upgrade`: 1000 is taken,
   the drone gets a new head (level 2 texture) and more health (`/ir drone info`). A second upgrade says it is at its
   highest level. Do the same from the drone's page (right-click it on the drones page): the upgrade button.
4. **Levels feel.** Compare level 1 and level 3 of the laser or the mortar: range, damage and fire rate should be
   noticeably higher (numbers in `drones/<type>.yml`).
5. **Swap-hands key.** Set `drones.hotkey` to `enabled: true` and `sneak: false`, then `/ir reload`. Press F with no drone out: the last drone comes out. F again: it goes away. With
   `drones.hotkey.sneak: true` and `/ir reload`, F only does this while sneaking.
6. **Warnings.** Let a zombie hurt the drone below 60 %, 30 %…: P is told once per step. Unload all ammo while it is
   out: P is told it is out of ammo.
7. **Attack modes (`auto`, `peacekeeping`, `guard`).** `/ir drone target players on`, then `/ir drone mode peacekeeping`.
   In a PvP area Q walks past: the drone ignores Q. Q hits another player: the drone now shoots Q. Switch to
   `/ir drone mode guard`: the drone ignores everyone until P attacks a mob/player or someone attacks P or P's drone,
   and forgets the fight after `drones.guard.forget-seconds` (15 s). Switch back with `/ir drone mode auto` (or click
   the attack mode button on the drone's menu page).
8. **Move.** `/ir drone park`, walk 30 blocks away, `/ir drone move`: the drone appears beside P, still parked.
9. **Sneak + right-click** P's own drone: its page opens. Q doing the same opens nothing.
10. **Repair.** Set `drones.repair.enabled: true`, `/ir reload`. Hurt the drone, wait 10 seconds, `/ir drone repair`:
    money per health point is taken and the drone is full. Right after a hit it says to wait.
11. **Admin, offline.** With Q offline: `/ir drone unlock Q laser`, `/ir drone setlevel Q laser 3`,
    `/ir drone group Q vip`. Q joins: `/ir drone info` shows the laser at level 3 and the group `vip`.
12. **Kill commands.** Set `commands.enabled: true` in config.yml and add to `drones/machine_gun.yml`:
    `commands: {on-kill: ["say {owner} got one"]}`, `/ir reload`. A zombie the drone kills: the message appears once,
    and P sees the kill message above the hotbar.
13. **Placeholders.** `/papi parse P %ironroost_drone% %ironroost_drone_health_percent% %ironroost_drone_ammo%`:
    the type, health percent and rounds of the drone that is out; empty with no drone out.
14. **Shortcuts.** Set `command-aliases.enabled: true` and restart: `/bd park` and `/st list` work. If another plugin
    already has `/st`, the console says it was skipped and that plugin's `/st` still works.
15. **Network turret list** (only with MySQL and two servers): `/ir turret list network` on one server lists the
    other server's turrets with its server name.
16. **Hidden players.** With the drone controller, try to pick a player in spectator mode, and one hidden
    by a vanish plugin: neither can be picked.
17. **Ammo rates (careful, on a test server).** Load 2 `heavy-shell` items into a siege turret, stop the server, change
    `heavy-shell` to `rounds: 2` in `ammo.yml`, start: the console says the ammo rounds were changed; the turret holds
    4 rounds and gives back at most 2 `heavy-shell` items.

## What to report

For each step: works / doesn't work, and what you saw. Console warnings or errors (copy the lines).
