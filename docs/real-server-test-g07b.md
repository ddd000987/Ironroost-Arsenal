# Real-server test script: dual wielding and state models (G07b)

Everything added in G07b was tested on the simulated server only (`gun/DualWieldTest`, `gun/StateModelTest`,
`gun/WriteBackTest`, `gun/pack/ItemDefinitionTest`). Nobody has yet held two pistols or watched a gun change its pose
in a real game. This script is what is worth checking by hand on a **test** server. Each step says what to look for;
write down anything that feels wrong and what happened.

## Setup

- Paper 26.4.1, Java 25, the Ironroost 0.11 test jar, SQLite. Two accounts: P (operator) and Q (a normal player), and a
  few zombies to shoot at (`/summon zombie ~ ~ ~5 {NoAI:1b}` keeps one still).
- Put the new `Ironroost-pack-0.11.0-SNAPSHOT.zip` (89 files) in P's `resourcepacks` folder; leave Q without it.
- A server that ran an earlier 0.11 test build gets `dual-wield: true` added to `guns/pistol.yml` and
  `guns/revolver.yml`, and `guns.dual-wield.enabled: true` and `guns.resource-pack.state-models: false` added to
  config.yml, on start.
- Give: `/ir gun give P pistol 2`, `/ir gun give P revolver`, `/ir gun give P rifle`, `/ir gun ammo P pistol-round 64`,
  and the same to Q.

## Dual wielding

1. **Starting.** Hold a pistol and put the second pistol in the off hand through the inventory (F is the pistol's own
   key, so it doesn't swap). The action bar says that the right
   click fires one and the left click the other. With the rifle in the main hand and a pistol in the off hand, nothing
   is said and the left click aims the rifle as before.
2. **Firing.** Right-click: the main hand's pistol fires (its magazine in the action bar or `/papi parse me
   %ironroost_gun_ammo%` goes down). Left-click: the off hand's pistol fires. Click both quickly: each keeps its own
   rate. Left-clicking a zombie at close range fires too, and doesn't punch it.
3. **No aiming.** While holding two pistols, no click zooms. Zoom with one pistol first (left click), then put the
   second in the off hand: the zoom ends.
4. **Reloading.** Empty both a little, press Q: both reload at the same time, and the ammo taken from the inventory
   equals the rounds that went in (count the pistol rounds before and after).
5. **Moving guns between hands.** Fire the off hand's pistol, then quickly swap the two pistols in the inventory and
   left-click: it waits for the pistol's delay. Open the inventory with rounds fired and close it, swap hands, drop one,
   pick it up: count the rounds on each pistol (hover the item) before and after; nothing should ever go up without a
   reload.
6. **Base items.** Q (no pack) holds two pistols (stone hoes): right-clicking grass with the off hand's stone hoe never
   tills it; dual wielding a pistol and a revolver (wooden hoe) works the same.
7. **Switch.** Set `guns.dual-wield.enabled: false`, `/ir reload`: the left click aims again and the off hand's gun
   does nothing.

## Aiming pose (`guns.aim-pose`)

- P holds each gun with a scope and aims, in F5 and with Q watching: both arms are out in front, the barrel points where
  P looks (also up and down), and the arm doesn't swing. Firing while aiming never drops the gun in first person.
- The pose ends when the zoom ends: aiming again, a reload, another slot, dropping the gun, dying, leaving.
- With a shield in the off hand: it is hidden while aiming, back afterwards, and still in its slot. The same in creative
  mode with the inventory opened and the off hand slot clicked while aiming: the shield is never replaced.

## State models (`guns.resource-pack.state-models`)

Set `guns.aim-pose: false` for the aimed state below; with it on, an aimed gun shows its raised model instead.

8. **Off by default.** With the setting off, nothing below happens: the gun keeps its one pose.
9. **On.** Set `state-models: true`, `/ir reload`. P (with the pack) holds the rifle:
   - sprints: the muzzle points down and across the body;
   - aims (left click): the rifle comes to the middle of the screen;
   - reloads (Q): it tips up and rolls towards P;
   - fires the magazine empty: it is held lower and canted;
   - each pose ends when the state ends, and there is no hand bob for P. Note whether any pose looks wrong (the poses
     are first tries: the numbers are in `build-support/gun-assets/generate.py`, `state_poses`).
10. **Third person.** Q watches P do the same: P's arm pose changes a little in each state.
11. **Without the pack.** Q (no pack) sprints and stops with a pistol: the hand bobs at every change (this is why the
    setting is off by default). Note how often it bothers.
12. **Leaving the hand.** In a state, switch slots, drop the gun, die with it: the gun in the inventory, on the ground
    and in an item frame always shows the plain model.
13. **Two hands.** Dual wield two pistols and sprint: both show the sprint pose (the off hand's mirrored).
