# Real-server test script: gun shop, wear, repair, placeholders and API (G06)

Everything added in G06 was tested on the simulated server only (`gun/GunShopTest`, `gun/RepairTest`,
`gun/PlaceholderTest`, `gun/ExplosionEventsTest`, `com/example/irtest/ApiGunTest`). Nobody has yet bought a gun or
repaired one in a real game. This script is what is worth checking by hand on a **test** server. Each step says what
to look for; write down anything that feels wrong and what happened.

## Setup

- Paper 26.4.1, Java 25, the Ironroost 1.1 test jar, SQLite. Vault and an economy plugin (EssentialsX Economy, or the
  server's own) for steps 1 to 6; PlaceholderAPI for step 8. Two accounts: P (operator) and Q (a normal player).
- Put `Ironroost-pack-1.1.0-SNAPSHOT.zip` in P's `resourcepacks` folder; leave Q without it.
- Give Q some money (`/eco give Q 2000` or your economy's command).
- A server that ran an earlier 1.1 test build gets the gun prices added to its gun files on start (`shop:` at the end
  of each bundled gun file), and the ammo prices to the gun ammo kinds in `ammo.yml` that have no `shop:` yet (once:
  a `shop:` you delete afterwards isn't added back).

## Steps

1. **Opening the shop.** Q types `/ir` (the first page): a fourth button, "Gun shop" (an iron hoe), on the right.
   Click it, or type `/ir gun shop`. The page lists the eight bundled guns. P (with the pack) sees each gun's model,
   Q sees eight different vanilla items. Each shows its description and price ("120 coins" and how much Q has).
2. **Buying a gun.** Q clicks the rifle: the money goes down by 120, a rifle with a full magazine (30) is in Q's
   inventory, the chat says it was bought. With a full inventory it drops at Q's feet. Click the grenade: four
   grenades in one stack for 40.
3. **Buying ammo.** The gold nugget button opens the ammo page: pistol rounds (30), rifle rounds (30), shotgun shells
   (8), sniper rounds (5), rockets (1). Each shows its rounds and which guns take it. Q buys rifle rounds and reloads
   the rifle with them.
4. **Money goes to the treasury.** Set `money.income-account` in config.yml to an account your economy plugin keeps
   (for example a bank or treasury), `/ir reload`, buy something: the treasury goes up by the price. (Not every economy
   plugin has such accounts; the console says so when the deposit fails, and the money is still taken.)
5. **Without an economy.** Stop the server, remove the economy plugin (or Vault), start it. The console and
   `/ir status` say gun prices in money can't be paid. The shop still opens; each gun says it can't be bought now;
   clicking takes nothing and gives nothing. Change one gun's price to items only, for example
   `shop: {cost: {items: {IRON_INGOT: 3}}}` in `guns/pistol.yml`, `/ir reload`: Q can buy the pistol with 3 iron
   ingots. Put the economy back afterwards.
6. **Wear and repair.** In `guns/pistol.yml` set `durability: 5`, `/ir reload`. A pistol Q had from before is unworn
   (it fires; it didn't wear out while the pistol didn't wear). Q holds a new pistol: no bar yet (the
   game shows none on an unworn item). Fire 5 shots: a durability bar appears and goes down each shot; after the fifth the action bar says it wore out.
   Right-click again: it clicks and fires nothing, no round is used. `/ir gun repair` (or the anvil button in the shop):
   5 coins taken (1 a point), the bar is gone again, the magazine is still what it was. Hit a mob with the hoe/shovel
   gun many times and mine a block with it: its bar never moves (the game doesn't wear guns). Put an iron ingot with
   the gun in an anvil: no result.
7. **Leaving a gun on its item.** Fire 2 shots with the worn pistol, wait a second, put it in a chest, take it out:
   the bar and the magazine still show the shots. Repair, switch slots, relog: still repaired.
8. **Placeholders.** With PlaceholderAPI: `/papi parse Q %ironroost_gun_name% %ironroost_gun_ammo_left%/%ironroost_gun_magazine%
   %ironroost_gun_ammo_available% %ironroost_gun_mode% %ironroost_gun_durability%`. Holding the rifle after some shots:
   the name, the rounds left (counting shots just fired), the rifle rounds Q carries, "automatic", and nothing for
   the durability (the rifle never wears out). Holding grenades: `gun_ammo_left` is the number in the stack. Holding no
   gun: all empty. `%ironroost_gun_reloading%` is true while reloading.
9. **Permissions.** `lp user Q permission set ironroost.gun.shop.rifle false`: the rifle disappears from Q's shop and
   Q can't buy it; the other guns stay. `ironroost.gun.shop false`: `/ir gun shop` says no permission.

## Not covered here

- The API events (`GunShootEvent`, `GunHitEvent`, `GunKillEvent`, `GunReloadEvent`) need another plugin listening to
  them; `ApiGunTest` checks them on the simulated server.
- Several servers sharing one economy (prices are paid on the server the player is on, as for drones).
