# Real-server test script: aiming pose and state models (G07b)

Everything added in G07b was tested on the simulated server only (`gun/StateModelTest`,
`gun/WriteBackTest`, `gun/pack/ItemDefinitionTest`). Nobody has yet watched a gun change its pose
in a real game. This script is what is worth checking by hand on a **test** server. Each step says what to look for;
write down anything that feels wrong and what happened.

## Setup

- Paper 26.4.1, Java 25, the Ironroost 0.11 test jar, SQLite. Two accounts: P (operator) and Q (a normal player), and a
  few zombies to shoot at (`/summon zombie ~ ~ ~5 {NoAI:1b}` keeps one still).
- Put the new `Ironroost-pack-0.11.0-SNAPSHOT.zip` (89 files) in P's `resourcepacks` folder; leave Q without it.
- A server that ran an earlier 0.11 test build gets `guns.resource-pack.state-models: false` added to config.yml on start.
- Give: `/ir gun give P pistol 2`, `/ir gun give P revolver`, `/ir gun give P rifle`, `/ir gun ammo P pistol-round 64`,
  and the same to Q.

## Aiming pose (`guns.aim-pose`)

- P holds each gun with a scope and aims, in F5 and with Q watching: both arms are out in front, the barrel points where
  P looks (also up and down), and the arm doesn't swing. Firing while aiming never drops the gun in first person.
- The pose ends when the zoom ends: aiming again, a reload, another slot, dropping the gun, dying, leaving.
- With a shield in the off hand: it is hidden while aiming, back afterwards, and still in its slot. The same in creative
  mode with the inventory opened and the off hand slot clicked while aiming: the shield is never replaced.

## State models (`guns.resource-pack.state-models`)

Set `guns.aim-pose: false` for the aimed state below; with it on, an aimed gun shows its raised model instead.

1. **Off by default.** With the setting off, nothing below happens: the gun keeps its one pose.
2. **On.** Set `state-models: true`, `/ir reload`. P (with the pack) holds the rifle:
   - sprints: the muzzle points down and across the body;
   - aims (left click): the rifle comes to the middle of the screen;
   - reloads (Q): it tips up and rolls towards P;
   - fires the magazine empty: it is held lower and canted;
   - each pose ends when the state ends, and there is no hand bob for P. Note whether any pose looks wrong (the poses
     are first tries: the numbers are in `build-support/gun-assets/generate.py`, `state_poses`).
3. **Third person.** Q watches P do the same: P's arm pose changes a little in each state.
4. **Without the pack.** Q (no pack) sprints and stops with a pistol: the hand bobs at every change (this is why the
    setting is off by default). Note how often it bothers.
5. **Leaving the hand.** In a state, switch slots, drop the gun, die with it: the gun in the inventory, on the ground
    and in an item frame always shows the plain model.
