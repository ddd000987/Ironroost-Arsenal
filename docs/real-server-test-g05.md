# Real-server test script: explosions, grenades and rockets (G05)

Everything added in G05 was tested on the simulated server only (`gun/explode/ExplosionShapeTest`,
`gun/explode/ExposureTest`, `gun/ThrowableTest`, `gun/BlockDamageProtectionTest`, `gun/PackSoundsBothTest`,
`hooks/ProtectionHookTest`). Nobody has yet thrown a grenade or fired a rocket in a real game client. This script is
what is worth checking by hand on a **test** server. Each step says what to look for; write down anything that feels
wrong and what happened.

## Setup

- Paper 26.4.1, Java 25, the Ironroost 1.1 test jar in `plugins/`, SQLite, no other plugins (WorldGuard is added in
  step 9). Two accounts: P (operator) and Q.
- For the models and sounds, put `Ironroost-pack-1.1.0-SNAPSHOT.zip` in P's `resourcepacks` folder and switch it on.
  Leave Q **without** the pack: Q shows what players without it get.
- A server that ran an earlier 1.1 test build doesn't need to delete anything: on start each old gun file goes to
  `config-version: 2`, and a base item or sound still at the old default (a feather, a firework blast…) becomes the new
  one; a value you changed stays yours. Check that `guns/rifle.yml` now says `material: iron_hoe`.
- `/ir turret giveammo P rocket 16`.

## Steps

1. **Telling the guns apart without the pack.** `/ir gun give Q rifle` … `lmg`, `grenade`, `rocket-launcher`: Q sees
   eight different vanilla items (iron, stone, golden, diamond and netherite hoes, an iron and a diamond shovel, a fire
   charge) with the gun names, and no attack-damage lines in the tooltip. Right-clicking dirt with a hoe or shovel gun
   doesn't till it or make a path. P (with the pack) sees the gun models instead.
2. **Sounds, both ways.** P and Q stand next to each other; P fires the rifle:
   - P hears only the pack's gunshot (no metal clank on top);
   - Q hears only a metallic clank (a zombie hitting an iron door, sped up);
   - **write down** if P hears both, or Q hears nothing.
   - Side effect to confirm: with the pack, P no longer hears these vanilla events anywhere: a zombie hitting an iron
     door, the ender dragon's fireball hitting, a trial vault's shutters and its "wrong key" click, a witch throwing a
     potion, the wither shooting a skull. Check one (a vault in a trial chamber).
3. **Grenades stack and throw.** `/ir gun give P grenade 5`: one stack of 5. Right-click: one grenade flies (P with the
   pack sees the grenade model fly, Q sees a fire charge), the stack shows 4. Right-click again at once: nothing (one
   second between throws). Q drops (Q key) a grenade: it really drops, it doesn't "reload".
4. **Fuse, bounce and roll.** Throw a grenade at a wall a few blocks away: it bounces back, lands, rolls and stops, and
   goes off 3 seconds after the throw wherever it is. Throw one straight down: it bounces up and down. Throw one at a
   zombie: it flies past it. **Write down** whether bounces look right and whether it ever falls through a block or
   sticks in one (the most likely problems).
5. **Grenade damage.** Stand a zombie 2 blocks from where a grenade lies; it is hurt badly (up to 19) and set on fire;
   one behind a solid wall takes nothing; one behind a low wall takes some. P is never hurt by P's own grenade.
   The kill message names P ("blown up by P").
6. **Rockets.** `/ir gun give P rocket-launcher`: it holds one rocket. Fire at a zombie 10 blocks away: a firework
   rocket flies (with smoke), hits the zombie (hurt by the hit) and explodes there (hurt again, others nearby too).
   Fire again: it clicks empty; Q (drop key) reloads in about 3.5 seconds and takes one `rocket` from the inventory.
7. **No block damage by default.** Fire rockets and throw grenades at a stone wall: no block breaks
   (`guns.block-damage: false`).
8. **Block damage switched on.** Set `guns.block-damage: true` in `config.yml`, `/ir reload`:
   - a rocket makes a crater in the stone wall; obsidian, bedrock, chests, furnaces, signs and other blocks with
     contents never break; nothing drops;
   - after 15 seconds the blocks come back a few at a time, bottom layer first;
   - put a block of your own in the crater before it comes back: yours stays;
   - make a crater and stop the server at once: after a restart the wall is whole (blocks are put back when the plugin
     stops). **A server crash** (kill the process) leaves the crater: that is known.
9. **Protection plugins.** Install WorldGuard, make a region over the wall (P not a member), `/ir reload`:
   - a rocket breaks nothing inside the region (`guns.block-damage: true`), but still hurts zombies there;
   - set the region's `pvp` to deny and stand Q in it: the blast doesn't hurt or push Q;
   - make P a member: blocks break again (unless the region's `other-explosion` flag is denied).
   - Repeat with Towny, Lands or GriefPrevention if you use one (a plot, land or claim P may not build in).
10. **Leaving.** P throws a grenade and logs out at once: it vanishes and never goes off.

## Known limits (not tested on a real server)

- Falling-block effects from craters (WeaponMechanics' `Spawn_Falling_Block_Chance`) are not made; blocks just vanish.
- Blocks with contents or data (chests, furnaces, signs …) are never broken, so a crater can have holes around them.
- A grenade lying on a block that is then broken by another explosion stays in the air until its fuse runs out.
- Bounce off entities, sticky grenades and cluster bombs are G07.
