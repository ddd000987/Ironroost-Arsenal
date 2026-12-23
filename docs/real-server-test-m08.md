# Real-server test script: the other nine drones (M08)

Version 0.7.0 passed `real-server-test-m07.md` on a real Paper 26.4 test server. The nine drone types added in
0.8.0 were tested on the simulated server only (`drone/DroneWeaponsTest`, `drone/WeaponMatrixTest`). This script is
what is worth checking by hand on a **test** server. Each step says what to look for; record anything that looks
wrong with the drone type and what happened.

## Setup

- Paper 26.4, Java 25, `Ironroost-0.8.0.jar` in `plugins/` (it replaces 0.7.0; the new weapon files, drone files and
  ammo kinds are added to the plugin folder on start, nothing you changed is overwritten).
- Two accounts, P and Q, and a flat area with a few zombies that don't move (NoAI) and a wall.
- As an operator: `/ir drone unlock P <type>` for each type below, `/ir drone controller P`, and the ammo with
  `/ir turret giveammo P <kind> 16` (`energy-cell`, `heavy-shell`, `rocket`).
  P loads the drone with `/ir drone load` after summoning it with `/ir drone activate <type>`.

## Steps

1. **Laser** (`laser`, `energy-cell`): a line of particles to the zombie about every 23 ticks; each shot uses 1 round
   (`/ir drone info`). A zombie behind the wall isn't shot.
2. **Healing** (`healing`, `energy-cell`): hurt P (fall damage) and Q (`/ir drone trust Q`, then hurt Q). It heals the one
   with the smaller share of health first, about every 5 seconds, 1 to 3 health each, 1 round per heal. A zombie is
   never healed; at full health no rounds are used.
3. **Flamethrower** (`flamethrower`, `energy-cell`): a jet of flame particles flies to the zombie, hits it once and may set
   it alight. One round per jet. The jet stops at the wall. Put the drone away while a jet flies: the jet vanishes
   and does nothing. Walk the zombie sideways so the jets miss: each jet goes out about 11 blocks from the drone and
   the drone keeps firing (it must not stop after eight misses).
4. **Lightning** (`lightning`, `energy-cell`): a lightning bolt on the zombie (no fire on the ground, no extra damage from
   the bolt itself). A second zombie right next to it is hurt too; Q standing next to it (trusted) is not. Two rounds
   per bolt. The drone loses 1 health per bolt (`wear-every-rounds: 1`).
5. **Rocket** (`rocket`, `rocket`): a smoke trail flies straight to the zombie and explodes: zombies within 3 blocks
   are hurt, Q and P are not, **no blocks break and nobody is knocked back by the explosion**. Shoot at a zombie
   behind the wall: the rocket explodes in front of it.
6. **Mortar** (`mortar`, `heavy-shell`): a high arc (about 2.5 seconds) down to where the zombie stood. With
   `/ir drone target players on` and Q not trusted, in a PvP area: Q may get nausea (shell shock).
7. **F&F missile** (`faf_missile`, `rocket`, 2 per shot): fireworks trail turning after a zombie that you push around. It
   explodes on it and deals 1 to 6 damage within 3 blocks (a change from the original, whose damage came from the
   server's explosion). `/ir drone target monsters off` while it flies: it falls away without exploding.
8. **Shield generator** (`shield_generator`, `energy-cell`): let a zombie hit P. P is told the shield took 20 to 30 %
   of the hit (compare with a hit without the shield, ideally with and without armour: armour must not count twice).
   Two rounds per softened hit; then about 8 seconds without the message. A hit cancelled by another plugin (for
   example in a WorldGuard region with `pvp: deny` when Q hits P) uses no round. Let Q's machine-gun drone shoot P
   (Q not trusting P, `/ir drone target players on`, in a PvP area): the shield softens those hits too.
9. **Teleport** (`teleport`, `energy-cell`): left-click a zombie about 20 blocks away with the controller (no need to
   switch to aiming by hand). The drone flies straight at it and, at 7 blocks, P is moved just above the drone; 5
   rounds used (12 at level 2). Try it with the drone inside a tree or under a low roof: P is told there is no room and nothing is
   used. With fewer than 5 rounds left, picking a target tells P it needs 5 rounds.
10. **All types**: `/ir reload` while a rocket flies, then a server restart: rounds and unlocks are kept, nothing
   stays in the world (no stray armor stands, no particles that keep going).

## Things the simulated server can't show

- How the particles, sounds and the lightning bolt look; whether the flame jet, rockets and missiles look smooth.
- Whether `damageBy` with the owner as the attacker (rockets use `minecraft:player_explosion`, the others
  `minecraft:player_attack`) gives the right death messages, armour and protection-plugin behaviour.
- The shield takes its share by changing the damage before armour (Paper scales armour to the new damage); check the
  final damage with and without armour.
- The teleport goes through Paper as a plugin teleport, so protection plugins may refuse it; then nothing is used.
- Projectiles end quietly instead of flying into an unloaded chunk (the wall check would load it). With a low
  `simulation-distance`, fire rockets towards the edge of the loaded area: no lag spike, no chunk loaded.
- Explosions only break blocks or light fires when `break-blocks` or `set-fire` is turned on in the weapon file, and
  even then the explosion hurts nobody (the drone's own damage is dealt by the plugin).
