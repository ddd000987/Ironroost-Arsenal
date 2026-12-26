# Real-server test script: recoil, scopes and the first playable round (G04)

Everything added in G04 was tested on the simulated server only (`gun/RecoilControllerTest`, `gun/ScopeTest`,
`gun/ZoomDriversTest`, `gun/PacketEventsIsolationTest`, `gun/FirstPlayableTest`). Nobody has yet felt the recoil or
looked through a scope in a real game client. This script is what is worth checking by hand on a **test** server.
Each step says what to look for; write down anything that feels wrong and what happened.

## Setup

- Paper 26.4.1, Java 25, the Ironroost 0.11 test jar in `plugins/`, SQLite, no other plugins (PacketEvents is added in
  step 7, WorldGuard in step 10). Two accounts: P (operator) and Q.
- For the gun models, put `Ironroost-pack-0.11.0-SNAPSHOT.zip` in the client's `resourcepacks` folder and switch it on
  (Options → Resource Packs). Without it the guns are feathers and everything below works the same.
- Give P ammo: `/ir turret giveammo P rifle-round 64` (and `pistol-round`, `shotgun-shell`), or buy it in the
  shop (the sniper rifle uses 4 `rifle-round` items per round).

## Steps

1. **Every gun.** `/ir gun give P rifle`, `pistol`, `smg`, `shotgun`, `sniper`, `lmg`: six guns, each loaded
   (30, 7, 32, 14, 5, 75 rounds). With the pack, the sniper and the machine gun show their own models.
2. **Recoil feel (R1).** Hold right-click with the rifle for two seconds, aiming at a wall:
   - the aim climbs and drifts a little to the right, and stays where it is after you let go (it never sinks back
     by itself);
   - **write down** whether the climb looks smooth or steppy (the view is turned 20 times a second; WeaponMechanics
     turns it 50 times a second), and whether moving the mouse while firing fights the recoil or adds to it cleanly;
   - try the pistol (one strong kick a shot), the smg (small kicks), the shotgun and the sniper (big kicks), the
     machine gun (strong climb). Note any gun whose recoil feels far too strong or weak.
3. **Recoil while moving and riding.** Fire the rifle while walking, jumping, on a horse and in a boat. The view should
   kick the same way; note any jump, snap back or stutter.
4. **Scope without PacketEvents (attribute way, the default).** Left-click with the rifle:
   - the view narrows a little (1.5x) and P walks slower while scoped; left-click again: back to normal speed;
   - `/ir status` says "Scopes zoom: by slowing the player down" and lists `sniper (1.5, 4→1.82, 10→1.82)`;
   - the sniper's three left-clicks: 1.5x, then about 1.8x twice (the attribute way can't go further), then out;
   - set Options → Accessibility → "FOV Effects" to 0%: the scope no longer narrows the view at all (expected; note it).
5. **Scope rules.**
   - Sniper: right-click right after scoping in does nothing for about 0.8 s, then fires; every shot zooms out; scoping
     in again only works once the lever is worked;
   - pressing the drop key (reload) while scoped zooms out; scoping in during a reload does nothing;
   - starting to sprint while scoped zooms out; switching the hotbar slot, dying, `/ir reload` and leaving zoom out;
   - after zooming out P walks at normal speed again in every case. **Write down any way to end up slow.**
6. **Spread.** With the smg at a wall 20 blocks away: crouching and scoping make the bullet holes (crit particles)
   group tighter; jumping spreads them.
7. **Scope with PacketEvents.** Install PacketEvents 2.15.1 or newer for 26.4 and restart:
   - the console says "Scopes zoom through PacketEvents"; `/ir status` lists no scopes as zooming less than set;
   - the sniper zooms 1.5x, 4x, 10x and P **keeps walking at normal speed**;
   - open the creative inventory, switch game mode, start and stop flying while scoped: the zoom stays;
   - **note whether 26.4.1 works** (PacketEvents 2.15.1 lists 26.4, not 26.4.1 by name).
   - Remove PacketEvents while the server runs (or `/plugman unload packetevents`): the zoom ends, the view goes back
     to normal and the console says scopes now slow the player down (V15).
8. **Night vision.** In a gun file add `night-vision: true` under `scope:` and `/ir reload`; at night, scope in: P sees
   in the dark, and loses it on zooming out. Drink a night-vision potion first: it is kept after zooming out. With
   PacketEvents the effect icon never shows and the potion's icon comes back afterwards.
9. **The walk-speed way (opt-in, not tried on a client yet).** Set `guns.zoom.method: walkspeed`, `/ir reload`:
   - the sniper zooms 1.5x, 4x, 10x and P keeps walking at normal speed (no PacketEvents);
   - after zooming out `/speed` (or the F3 screen) shows the normal walk speed;
   - **crash test:** scope in, kill the server process (not /stop), start again, join: P walks normally;
   - with EssentialsX: `/speed walk 5` while scoped, then zoom out: the speed stays at 5;
   - note any anti-cheat kicks, rubber-banding or a view that jumps while sprinting.
   If all of this works, the walk-speed way could become the fallback instead of the slowdown (user decision).
10. **WorldGuard.** With WorldGuard and a region with `pvp deny`: shots at Q inside it do nothing; a zombie in the same
    place is hit.
11. **The first playable round (plan 1.1).** Walls stop bullets, a far zombie takes less damage than a near one, a head
    shot hurts more; an empty magazine says "needs reloading"; without rounds the drop key doesn't reload; the
    magazine count is right after switching slots, rejoining and restarting; the shotgun loads shell by shell and a
    shot stops the loading.

## What to send back

For each step: OK, or what happened instead. For steps 2, 3 and 9, a few words on how it felt are the most useful.
