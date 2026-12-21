# Real-server test script: the 1.1 acceptance cases that need a real server (G08b)

[`acceptance-1.1.md`](acceptance-1.1.md) maps every gun acceptance case (V01 to V16) to its automated tests. A few
things no simulated test can show: how a real client feels and looks, real protection plugins, real TPS, and setups
with several servers. This script lists them. None of it is required before release; each step says what to look for.
Write down anything that feels wrong and what happened. Steps 4 and 8 need several servers and are only for owners
who have them.

## Setup

- Paper 26.4.1, Java 25, the Ironroost 1.1 test jar, SQLite. Two accounts: P (operator) and Q (a normal player).
- Put the Ironroost pack zip in P's `resourcepacks` folder; leave Q without it. The shipped default
  `guns.resource-pack.delivery: none` sends nothing, as on SunlitTown, where players install the pack themselves.
- Give: `/ir gun give P rifle`, `pistol`, `shotgun`, `sniper`, `rocket-launcher`; rounds with
  `/ir turret giveammo P rifle-round 64` (and `pistol-round`, `shotgun-shell`, `sniper-round`). The same for Q.

## Steps

1. **V01, feel.** Hold right click with the rifle: it keeps firing about 10 a second, the view climbs and comes back
   after you let go. Sneak and aim: the shots group tighter; jump: they spread. Q reloads; the sniper's left click
   zooms in three steps (1.5, 4, 10) and the next press zooms out. Nothing here should stutter or jump.
2. **V07, creative copy.** In creative mode, middle-click a rifle to copy it. Empty one; the other is still full.
   Reload one; only it is filled.
3. **V11, TPS.** Every bundled gun's bullets hit at once, so they never fill the limit. To get 100 bullets in the air,
   copy `plugins/Ironroost/guns/rifle.yml` to `guns/slow-rifle.yml` and set its `shoot.projectile-speed: 20` (under 60
   makes bullets fly). Set `guns.max-projectiles-in-air: 100` in `config.yml` and `/ir reload`; give
   `/ir gun give P slow-rifle` (and Q). Check TPS with `/tps` (or `/spark tps` with spark). With two or three players,
   hold right click into the sky for half a minute. TPS should stay close to 20; note the lowest you see. Once 100 fly
   and 100 wait, further shots simply don't fire and use no rounds (the magazine stops going down). Delete
   `slow-rifle.yml` afterwards.
4. **V12, HuskSync (several servers only).** With HuskSync syncing inventories between two servers, fire part of a
   rifle's magazine on server A, then switch to server B at once (while still holding the key, if you can). On B the
   rifle has the same rounds as when you left A, never more. Ironroost loads before HuskSync (`loadbefore` in
   `plugin.yml`), so its quit listener writes the magazine onto the item before HuskSync, whose quit listener is also
   at the earliest priority by default, saves the inventory. If the rifle comes back with more rounds, check in the
   startup log that Ironroost was enabled before HuskSync.
5. **V13, with and without the pack.** P (with the pack) sees each gun's model and hears the pack's gun sounds; Q
   (without it) sees a different plain vanilla item for each gun and hears vanilla sounds. Both can shoot, reload and
   aim the same way.
6. **V14, two packs.** If the server also has a pack in `server.properties`, P loads both and both work. Owners who let
   Ironroost send the pack (`delivery: url` or `self-host`): change a texture in
   `plugins/Ironroost/resourcepack/overrides/`, run `/ir gun pack rebuild`; P gets the new pack without leaving and the
   server pack stays. With `delivery: none` the command only writes a new zip and says its SHA-1.
7. **V15, PacketEvents.** Without PacketEvents, aiming zooms and slows you. Install PacketEvents and restart: aiming
   zooms further and doesn't slow you. With a scope zoomed in, stop PacketEvents (for example with a plugin manager):
   the zoom ends at once and the view and walking speed are normal again.
8. **V16, Velocity (several servers only).** With Ironroost on two backends behind Velocity sending the pack
   (`delivery: url` with the same address on both, or `self-host`), switch between the backends: the client should not
   download the pack again (no download screen after the first time). With `delivery: none` there is nothing to check.
9. **V02 and V03, real protection plugins.** With WorldGuard: in a region with `pvp deny`, guns and rockets don't hurt
   Q but do hurt a zombie. With Towny: in a town with PvP off, the same; and two members of one town can't hurt each
   other while `guns.friendly-fire` is off.
