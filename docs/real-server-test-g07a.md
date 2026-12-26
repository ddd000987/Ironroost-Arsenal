# Real-server test script: the other weapons, piercing and ricochets, guns against drones (G07a)

Everything added in G07a was tested on the simulated server only (`gun/SpecialWeaponsTest`, `gun/PierceRicochetTest`,
`gun/GunDroneHitTest`, `gun/WeaponMatrixGunTest`). Nobody has yet stabbed, flashed or called an airstrike in a real
game. This script is what is worth checking by hand on a **test** server. Each step says what to look for; write down
anything that feels wrong and what happened.

## Setup

- Paper 26.4.1, Java 25, the Ironroost 0.11 test jar, SQLite. Two accounts: P (operator) and Q (a normal player), and a
  few zombies or armour stands to shoot at (`/summon zombie ~ ~ ~5 {NoAI:1b}` keeps one still).
- Put `Ironroost-pack-0.11.0-SNAPSHOT.zip` in P's `resourcepacks` folder; leave Q without it.
- A server that ran an earlier 0.11 test build gets the six new weapon files written into `guns/` on start (once:
  a file you delete afterwards isn't written again). `/ir gun list` shows 14 weapons.
- Give each weapon: `/ir gun give P stim 4`, `flashbang 4`, `cluster-grenade 4`, `airstrike 2`,
  `revolver`, `marksman-rifle`, and the same to Q. Give ammo: `/ir gun ammo P pistol-round 64`,
  `/ir gun ammo P rifle-round 64`.

## Steps

1. **How they look.** P sees each new weapon's model in hand and in the inventory (the angle in hand is a guess and
   may need turning). Q sees six different vanilla items: a blaze rod (stim), quartz
   (flashbang), a brick (cluster grenade), red dye (airstrike), a wooden hoe (revolver)
   and a stone shovel (marksman rifle), each with its name and one line of description.
2. **Stim.** With full health, right-click: nothing happens and the stim stays. Take some damage (fall from a few
   blocks), right-click: 4 hearts come back at once, regeneration and speed show in the effects list, one stim is
   gone. Check that a stim can't be put into a brewing stand or used as furnace fuel.
3. **Flashbang.** Throw one so it lands next to Q: after 2 seconds Q's screen goes black (blindness) and wobbles
   (nausea) for a few seconds; P, looking at it, too. Stand behind a solid wall: nothing. Nobody loses health. In a
   WorldGuard region with PvP off, Q is not blinded (a zombie still is). Note whether the blindness feels too long or
   too short.
4. **Cluster grenade.** Throw it: it goes off after 2.5 seconds, five bomblets fly out and each goes off a second
   later. With `guns.block-damage: true`, blocks break and come back after 15 seconds.
5. **Airstrike.** Throw the marker on open ground: after 2 seconds a goat horn sounds and red smoke rises; 2 seconds
   later six bombs (TNT seen falling) drop within 7 blocks of it, and another six shortly after. Stand under a roof:
   the bombs go off on the roof. Throw one and leave the server at once: no bombs fall. Watch the TPS with
   `/spark tps` or `/tps` while two airstrikes fall at once.
6. **Revolver.** Six rounds, reloaded one by one (the cylinder swings out first); firing stops the reload. Shoot a
   wall at an angle with a zombie behind you: the bullet glances off once and can hit it. Note whether a ricochet that
   comes straight back feels odd.
7. **Marksman rifle.** Three-round bursts; F switches to single shots. Line up three zombies: a bullet goes through the
   first two (each hurt less) and stops in the third.
8. **Guns against drones.** Q summons a drone (`/ir drone`), P shoots it with the rifle: Q is told the drone was hit
    and its health goes down by one hit (the drone's `hit-damage`); another shot within half a second doesn't count.
    A grenade next to it counts too; a flashbang next to it doesn't. Q's own shots fly through Q's drone to whatever is
    behind it. Add P to Q's drone friends
    (`/ir drone trust P`): P's shots no longer count. In a PvP-off region: no hits count.
9. **Sounds.** P (with the pack) hears the pack's own sounds for the throwables, revolver and marksman rifle, and no
    vanilla dragon fireball, witch or iron door sound with them; Q hears the vanilla ones. The stim and the
    airstrike horn sound the same for both.
