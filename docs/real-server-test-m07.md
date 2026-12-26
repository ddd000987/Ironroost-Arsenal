# Real-server test script: the first playable scenario (M07)

Everything in M07 was tested on the simulated server (`FakePlatform`) and, for storage, against real MySQL 8.0 and
MariaDB 10.11. Nothing has run on a real Paper 26.4 server yet: the build environment can't download a Paper
server jar. This script is the plan's section 10.2, written as steps to run by hand on a **test** server. Every
step says what to record; particles on screen alone don't prove that ammo or damage were right.

## Setup

- Paper 26.4, Java 25, only `Ironroost-0.7.0.jar` in `plugins/` (a clean start also checks X09: `/ir status` lists
  every optional plugin as not detected and storage as SQLite).
- Two accounts, P and Q. P is an operator for the setup commands only; take OP away again before step 2
  (`/deop P`) so P plays with the default permissions.
- Test settings (put the defaults back afterwards):
  - `turrets/burst.yml`: `targeting` monsters only, `starting-ammo: 0`.
  - `drones/machine_gun.yml`: `wear-every-rounds: 0`, `regen.amount: 0`.
  - `config.yml`: `health.regen` off for turrets.
  - `/ir reload` after editing.

## Steps

1. `/ir turret give P burst`, `/ir drone unlock P machine_gun`, `/ir drone controller P`,
   `/ir turret giveammo P light 3`. P places the burst turret.
2. P opens the turret's ammo page and puts in 2 boxes, then runs `/ir drone load` (1 box).
   `/ir drone activate machine_gun`. With no enemy near for 10 seconds, the turret's page shows 64 rounds and
   `/ir drone info` shows 32. P's inventory has no boxes left.
3. Put two mobs that don't move and don't die at once (for example zombies with high health in boats, or with
   NoAI set by command): one about 3 blocks away behind a solid wall from both the turret and the drone, one
   about 6 blocks away in plain sight of both. `/ir turret trust Q` and `/ir drone trust Q`. Record which mob each
   one shoots: both must shoot the second one only.
4. Kill or remove the mobs and compare each one's rounds with its starting rounds minus the shots fired (one
   round per shot). In a PvP-allowed area, P switches the controller to aiming by hand (shift + right-click) and
   left-clicks Q: it must be refused because Q is a friend. `/ir drone untrust Q` and try again: it is picked.
5. Note both ammo counts. P leaves: the drone disappears at once. Check that a turret with `owner-offline` set
   stops firing. P joins again: the drone comes back by itself (`resume-on-join`), with the same ammo. Stop the
   server completely, start it again and check the turret's place, the friends lists and both ammo counts.
6. Put the drone's defaults back (`wear-every-rounds: 15`, regen on). Against a mob that doesn't die, check H01:
   after 15 rounds the drone has 49 of 50 health. Check T05: the machine gun fires 10 times in 20 ticks.
7. Second server on one MySQL or MariaDB database (`storage.type: mysql`, its own `server-id`, same `ammo.yml`,
   `weapons/`, `turrets/`, `drones/`). P moves to it with the drone out: the drone is gone on the first server, the
   turret stays there, and on the second server the drone comes back with the same ammo (X01). Repeat step 2's
   ammo check there.

## Things to watch for that the simulated server can't show

- The drone's look: a small invisible armor stand wearing the textured head, flying beside P and turning towards
  its target. Nothing is left behind in the world after a restart or a crash (the stand is not saved with the
  chunk; stray stands tagged by Ironroost are removed when found).
- Damage from the drone counts as P's attack: kills are credited to P, mobs hit turn on P, a target with Thorns
  hurts P. Check this is acceptable for your server.
- Protection plugins see the drone's damage as P hitting the target (WorldGuard `pvp: deny` must stop it).
- Hits on the drone: Q (in survival, where PvP is allowed) hits P's drone with a sword and then with an arrow.
  Each counts once per `hit-cooldown-ticks` (P is told the drone's health), the arrow disappears, and the armor
  stand itself never breaks or drops its head. P's own hits and arrows do nothing. The plugin reads these from
  Paper's attack event and the projectile hit event, because the server sends no damage event for an
  invulnerable armor stand.
- The controller (a golden spear by default) loses durability per action and its left click on a mob doesn't
  also hit the mob.
