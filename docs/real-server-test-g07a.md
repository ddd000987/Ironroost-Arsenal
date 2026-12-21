# Real-server test script: the other weapons, piercing and ricochets, guns against drones (G07a)

Everything added in G07a was tested on the simulated server only (`gun/G07WeaponsTest`, `gun/PierceRicochetTest`,
`gun/GunDroneHitTest`, `gun/WeaponMatrixGunTest`). Nobody has yet stabbed, flashed or called an airstrike in a real
game. This script is what is worth checking by hand on a **test** server. Each step says what to look for; write down
anything that feels wrong and what happened.

## Setup

- Paper 26.4.1, Java 25, the Ironroost 1.1 test jar, SQLite. Two accounts: P (operator) and Q (a normal player), and a
  few zombies or armour stands to shoot at (`/summon zombie ~ ~ ~5 {NoAI:1b}` keeps one still).
- Put `Ironroost-pack-1.1.0-SNAPSHOT.zip` in P's `resourcepacks` folder; leave Q without it.
- A server that ran an earlier 1.1 test build gets the eight new weapon files written into `guns/` on start (once:
  a file you delete afterwards isn't written again). `/ir gun list` shows 16 weapons.
- Give each weapon: `/ir gun give P knife`, `stim 4`, `flashbang 4`, `cluster-grenade 4`, `airstrike 2`, `semtex 4`,
  `revolver`, `marksman-rifle`, and the same to Q. Give ammo: `/ir gun ammo P pistol-round 64`,
  `/ir gun ammo P rifle-round 64`.

## Steps

1. **How they look.** P sees each new weapon's model in hand and in the inventory (the angle in hand is a guess and
   may need turning). Q sees eight different vanilla items: an iron sword (knife), a blaze rod (stim), quartz
   (flashbang), a brick (cluster grenade), red dye (airstrike), a slime ball (sticky grenade), a wooden hoe (revolver)
   and a stone shovel (marksman rifle), each with its name and one line of description.
2. **Knife.** Left-click a zombie within 3 blocks: it takes about 7 damage (twice that from behind). Right-click does
   nothing. Stabs come at most every half second. The sword's own attack never happens (no sweep particles, no
   vanilla damage on top). Left-click the air: the swing sound only. Try left-clicking an item frame and a painting
   with the knife: note what happens.
3. **Stim.** With full health, right-click: nothing happens and the stim stays. Take some damage (fall from a few
   blocks), right-click: 4 hearts come back at once, regeneration and speed show in the effects list, one stim is
   gone. Check that a stim can't be put into a brewing stand or used as furnace fuel.
4. **Flashbang.** Throw one so it lands next to Q: after 2 seconds Q's screen goes black (blindness) and wobbles
   (nausea) for a few seconds; P, looking at it, too. Stand behind a solid wall: nothing. Nobody loses health. In a
   WorldGuard region with PvP off, Q is not blinded (a zombie still is). Note whether the blindness feels too long or
   too short.
5. **Cluster grenade.** Throw it: it goes off after 2.5 seconds, five bomblets fly out and each goes off a second
   later. With `guns.block-damage: true`, blocks break and come back after 15 seconds.
6. **Airstrike.** Throw the marker on open ground: after 2 seconds a goat horn sounds and red smoke rises; 2 seconds
   later six bombs (TNT seen falling) drop within 7 blocks of it, and another six shortly after. Stand under a roof:
   the bombs go off on the roof. Throw one and leave the server at once: no bombs fall. Watch the TPS with
   `/spark tps` or `/tps` while two airstrikes fall at once.
7. **Sticky grenade.** Throw it at a wall: it sticks there (no bounce) and goes off 2.5 seconds after the throw. Throw
   it at a walking zombie or at Q: it sticks and moves with them, then goes off where they are. The hit itself does no
   damage.
8. **Revolver.** Six rounds, reloaded one by one (the cylinder swings out first); firing stops the reload. Shoot a
   wall at an angle with a zombie behind you: the bullet glances off once and can hit it. Note whether a ricochet that
   comes straight back feels odd.
9. **Marksman rifle.** Three-round bursts; F switches to single shots. Line up three zombies: a bullet goes through the
   first two (each hurt less) and stops in the third.
10. **Guns against drones.** Q summons a drone (`/ir drone`), P shoots it with the rifle: Q is told the drone was hit
    and its health goes down by one hit (the drone's `hit-damage`); another shot within half a second doesn't count.
    A grenade next to it counts too; a flashbang next to it doesn't. Q's own shots fly through Q's drone to whatever is
    behind it. Add P to Q's drone friends
    (`/ir drone trust P`): P's shots no longer count. In a PvP-off region: no hits count.
11. **Sounds.** P (with the pack) hears the pack's own sounds for the throwables, revolver and marksman rifle, and no
    vanilla dragon fireball, witch or iron door sound with them; Q hears the vanilla ones. The knife, the stim and the
    airstrike horn sound the same for both.
