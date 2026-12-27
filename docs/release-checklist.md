# Release checklist

What to check by hand before a final version. The steps of a release are in [CONTRIBUTING.md](../CONTRIBUTING.md#releases);
the automated tests cover the rest. Tick it off in a copy; this file stays as it is.

## The files

- The plugin, the companion mod and the resource packs have the same version and come from the same tag.
- The jar has one `plugin.yml` and only `tw/sunlittown/**` classes, `LICENSE`, `NOTICE` and the two files in `licenses/`.
- Both READMEs and both guides say the same and describe this version; the screenshots are up to date.
- The release notes are written out, English on top and Traditional Chinese below.

## In the game, with two players

One player has the mod and the resource pack, the other has neither and declines the pack. Swap roles for each step.

- Fire every gun near and far: sounds, muzzle flash, reload, scope and the held poses. No sound twice, none missing.
- Place, upgrade, damage, repair and remove a turret of every type.
- Bring out every drone, send it away, fly it by hand and let it be shot down.
- Open every menu in both languages, buy something, and use `/ars status` as an administrator.
- Join while the server is loading, leave while firing, and join again.

## With other plugins and servers

The tests use stand-ins for these, so try the real ones when something near them changed:

- WorldGuard, Towny, Lands and GriefPrevention: no turret, drone or gun hurts a player or breaks a block where it mustn't.
- Vault with an economy plugin, PlaceholderAPI and PacketEvents.
- Two servers behind Velocity with one MySQL or MariaDB database, and HuskSync: drones, ammo and magazines stay right when
  a player changes servers.
- Server TPS with many bullets in the air and many turrets firing.
