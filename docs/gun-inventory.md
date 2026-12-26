# WeaponMechanics inventory (gun merge, G00)

Every source file of WeaponMechanics 4.3.1 (`weaponmechanics-core`, commit `f9d2c42`, MIT) and what Ironroost 0.11.0
does with it. Phases follow the gun plan (G01 to G08, plus G04R for the resource pack). The WeaponMechanics and
MechanicsCore sources are read only; nothing is copied in as is.

- **Port**: the behaviour and maths move into `tw.sunlittown.ironroost.gun`, rewritten for Ironroost's own config,
  scheduler and test platform. The class's Javadoc names the WeaponMechanics class it comes from.
- **Rewrite**: the same job is done a different way (Paper API instead of NMS or packets, Ironroost's shared systems
  instead of WeaponMechanics' own).
- **Defer**: planned for G07, after the core weapons work on a real server. (G07 settled them all; the rows now show
  what was done.)
- **Skip**: not in 0.11.0 (plan sections 1.2 and 1.3).

Line counts are `wc -l` of each file, comments included.

## MechanicsCore (commit `efc4857`, MIT)

WeaponMechanics needs MechanicsCore as a separate plugin; 120 of its 189 files import it. `mechanicscore-core` is
189 files, 23,385 lines; every package is listed below (lines are `wc -l`, Java and Kotlin together). Its NMS
platform modules (`mechanicscore-platforms`, 6,503 lines) and hooks (`mechanicscore-hooks`) are skipped.

| MechanicsCore part | Files | Lines | Decision | Phase | Note |
|---|---:|---:|---|---|---|
| `compatibility/HitBox.java` | 1 | 482 | Port | G02, G05 | entity hit boxes with head, body and leg parts; used by WM's `HitHandler` (G02) and explosion exposure (G05) |
| `compatibility` (the rest: `CompatibilityAPI`, `ICompatibility`, `CompatibilitySetup`) | 3 | 183 | Skip | — | NMS bridge; Ironroost uses the Paper API only |
| `compatibility/entity` (fake entities) | 4 | 902 | Skip | — | bullets and grenades shown with Display entities or particles (R4) |
| `compatibility/block` (block crack packets) | 1 | 60 | Rewrite | G05 | block crack animation with Paper's `Player#sendBlockDamage` |
| `compatibility/nbt` | 3 | 560 | Skip | — | item data in PDC. **`StringPersistentType.java` is Apache-2.0 (Alexander Majka / JEFF Media GbR), not MIT: never copy from it** |
| `compatibility/vault`, `compatibility/worldguard` | 3 | 211 | Skip | — | Ironroost's `Cost`/`MoneyCost` and `ProtectionHooks` |
| `events`, `events/triggers` (`EntityEquipmentEvent`, `EquipListener`) | 3 | 410 | Rewrite | G01 | equip and unequip detection on Ironroost's own listener (write-back points, plan 6.5) |
| `utils/ray` (ray tracing) | 4 | 536 | Port | G02 | block and entity ray traces for hitscan and bullets |
| `utils` (Java and Kotlin helpers) | 28 | 5,825 | Port (a few) | G02, G05 | only the small helpers WM uses: `RandomUtil` (variance for recoil, spread, damage, explosions), parts of `NumberUtil`, `VectorUtil` (explosion rays); the rest (registries, tables, adventure, file and serializer helpers) skipped |
| `utils/shape` | 8 | 346 | Skip | — | not used by WM |
| `file`, `file/serializers`, `file/simple` (config framework) | 36 | 5,033 | Skip | — | Ironroost's `ConfigProblems` and config versions |
| `mechanics`, `mechanics/conditions`, `mechanics/defaultmechanics`, `mechanics/targeters` (the `Sound{...} @Target{}` syntax) | 50 | 3,983 | Skip | — | plain `sounds:` / `particles:` lists played with Ironroost's effects |
| `placeholder`, `commands`, `listeners` | 15 | 1,297 | Skip | — | Ironroost's own |
| `database`, `tick`, `emitter`, `transition`, `extensions` | 26 | 2,345 | Skip | — | Ironroost's storage and its one `GameClock` |
| plugin classes (`MechanicsCore`, `MechanicsCoreCommand`, `MechanicsLogger`, `MechanicsPlugin`) | 4 | 1,212 | Skip | — | Ironroost's own bootstrap and logger |

## WeaponMechanics files

| File | Lines | Decision | Phase | Note |
|---|---:|---|---|---|
| `WeaponMechanics.java` | 589 | Skip | — | plugin bootstrap; Ironroost has its own (`IronroostCore`) |
| `WeaponMechanicsAPI.java` | 522 | Rewrite | G06 | only the queries in plan 7.3 (`IronroostApi#gun`, `gunTypes()`) |
| `compatibility/IWeaponCompatibility.java` | 42 | Rewrite | G02, G04 | Paper API: `Player#setRotation(Angle, Angle)` (R1), `DamageSource` (R6) |
| `compatibility/WeaponCompatibilityAPI.java` | 23 | Rewrite | G02, G04 | Paper API: `Player#setRotation(Angle, Angle)` (R1), `DamageSource` (R6) |
| `events/EntityToggleInMidairEvent.java` | 47 | Port | G01 | movement state changes (jump, mid-air, swim, walk, stand) feed spread and circumstances; kept internal, not public events |
| `events/EntityToggleStandEvent.java` | 47 | Port | G01 | movement state changes (jump, mid-air, swim, walk, stand) feed spread and circumstances; kept internal, not public events |
| `events/EntityToggleSwimEvent.java` | 47 | Port | G01 | movement state changes (jump, mid-air, swim, walk, stand) feed spread and circumstances; kept internal, not public events |
| `events/EntityToggleWalkEvent.java` | 47 | Port | G01 | movement state changes (jump, mid-air, swim, walk, stand) feed spread and circumstances; kept internal, not public events |
| `events/PlayerJumpEvent.java` | 47 | Port | G01 | movement state changes (jump, mid-air, swim, walk, stand) feed spread and circumstances; kept internal, not public events |
| `lib/MythicMobsArmedCondition.java` | 54 | Skip | — | MythicMobs hooks are out of scope (plan 1.2) |
| `lib/MythicMobsLoader.java` | 38 | Skip | — | MythicMobs hooks are out of scope (plan 1.2) |
| `lib/MythicMobsReloadingCondition.java` | 21 | Skip | — | MythicMobs hooks are out of scope (plan 1.2) |
| `lib/MythicMobsWeaponDrop.java` | 47 | Skip | — | MythicMobs hooks are out of scope (plan 1.2) |
| `lib/MythicMobsWeaponShootSkill.java` | 90 | Skip | — | MythicMobs hooks are out of scope (plan 1.2) |
| `listeners/ExplosionInteractionListeners.java` | 35 | Port | G05 |  |
| `listeners/ResourcePackListener.java` | 119 | Rewrite | G04R | Ironroost builds and sends its own pack; never downloads WM's pack |
| `listeners/WeaponListeners.java` | 200 | Port | G01, G03 | equip, drop, death, quit hooks; write-back points (plan 6.5) |
| `listeners/trigger/TriggerEntityListeners.java` | 207 | Port | G01 | trigger detection on Ironroost's own listener |
| `listeners/trigger/TriggerPlayerListeners.java` | 424 | Port | G01 | trigger detection on Ironroost's own listener |
| `mechanics/DualWieldingCondition.java` | 44 | Rewrite | G01 | conditions become plain circumstance checks in `GunHolder` |
| `mechanics/HapticMechanic.java` | 59 | Skip | — | MechanicsCore mechanic syntax is not ported |
| `mechanics/InMidairCondition.java` | 44 | Rewrite | G01 | conditions become plain circumstance checks in `GunHolder` |
| `mechanics/ReloadingCondition.java` | 40 | Rewrite | G01 | conditions become plain circumstance checks in `GunHolder` |
| `mechanics/RightClickingCondition.java` | 44 | Rewrite | G01 | conditions become plain circumstance checks in `GunHolder` |
| `mechanics/ScopingCondition.java` | 40 | Rewrite | G01 | conditions become plain circumstance checks in `GunHolder` |
| `mechanics/StandingCondition.java` | 44 | Rewrite | G01 | conditions become plain circumstance checks in `GunHolder` |
| `mechanics/SwimmingCondition.java` | 44 | Rewrite | G01 | conditions become plain circumstance checks in `GunHolder` |
| `mechanics/WalkingCondition.java` | 44 | Rewrite | G01 | conditions become plain circumstance checks in `GunHolder` |
| `packetlisteners/OutAbilitiesListener.java` | 59 | Rewrite | G04 | only in the optional PacketEvents zoom hook (decision D3, v1.1) |
| `packetlisteners/OutEntityEffectListener.java` | 43 | Rewrite | G04 | optional PacketEvents hook: keep the scope's night vision on the client |
| `packetlisteners/OutRemoveEntityEffectListener.java` | 35 | Rewrite | G04 | optional PacketEvents hook |
| `packetlisteners/OutSetSlotBobFix.java` | 153 | Skip | — | replaced by in-memory magazines (plan 6.5) and `hand_animation_on_swap: false` in the pack (G04R) |
| `utils/CustomTag.java` | 190 | Rewrite | G01 | item tags become Ironroost PDC keys |
| `utils/MetadataKey.java` | 44 | Rewrite | G01 | item tags become Ironroost PDC keys |
| `weapon/HapticSerializer.java` | 119 | Skip | — |  |
| `weapon/HitHandler.java` | 230 | Port | G02 |  |
| `weapon/WeaponHandler.java` | 237 | Rewrite | G01 | becomes `GunService` |
| `weapon/WeaponSerializer.java` | 36 | Skip | — | WM config framework; Ironroost's own loader |
| `weapon/damage/AssistData.java` | 154 | Port | G02 |  |
| `weapon/damage/BlockDamageData.java` | 324 | Port | G05 | block damage off by default (D5) |
| `weapon/damage/DamageDropoff.java` | 78 | Port | G02 |  |
| `weapon/damage/DamageHandler.java` | 271 | Port | G02 |  |
| `weapon/damage/DamageModifier.java` | 450 | Port | G02 |  |
| `weapon/damage/DamagePoint.java` | 52 | Port | G02 |  |
| `weapon/damage/DamageUtil.java` | 439 | Port | G02 |  |
| `weapon/explode/AirStrike.java` | 239 | Rewrite | G07 | thrown marker whose explosion calls in waves of bombs (`AirstrikeEffects`, `GunExplosions`); bundled `airstrike` |
| `weapon/explode/BlockDamage.java` | 384 | Port | G05 |  |
| `weapon/explode/ClusterBomb.java` | 108 | Port | G07 | bomblets in `GunExplosions`; bundled `cluster-grenade` |
| `weapon/explode/Detonation.java` | 71 | Port | G05 |  |
| `weapon/explode/Explosion.java` | 489 | Port | G05 |  |
| `weapon/explode/ExplosionTrigger.java` | 18 | Port | G05 |  |
| `weapon/explode/Flashbang.java` | 107 | Rewrite | G07 | a blast with no damage that gives `explosion.effects` (`EffectSpec`) to whoever sees it, through the shared exposure maths; bundled `flashbang` |
| `weapon/explode/exposures/DefaultExposure.java` | 173 | Port | G05 |  |
| `weapon/explode/exposures/DistanceExposure.java` | 55 | Port | G05 |  |
| `weapon/explode/exposures/ExplosionExposure.java` | 119 | Port | G05 |  |
| `weapon/explode/exposures/ExplosionExposures.java` | 30 | Port | G05 |  |
| `weapon/explode/exposures/OptimizedExposure.java` | 164 | Port | G05 |  |
| `weapon/explode/exposures/VoidExposure.java` | 39 | Port | G05 |  |
| `weapon/explode/raytrace/Ray.java` | 253 | Port | G05 |  |
| `weapon/explode/raytrace/TraceCollision.java` | 51 | Port | G05 |  |
| `weapon/explode/raytrace/TraceResult.java` | 56 | Port | G05 |  |
| `weapon/explode/regeneration/BlockRegenSorter.java` | 22 | Port | G05 |  |
| `weapon/explode/regeneration/LayerDistanceSorter.java` | 38 | Port | G05 |  |
| `weapon/explode/regeneration/RegenerationData.java` | 58 | Port | G05 |  |
| `weapon/explode/shapes/CubeExplosion.java` | 193 | Port | G05 |  |
| `weapon/explode/shapes/DefaultExplosion.java` | 172 | Port | G05 |  |
| `weapon/explode/shapes/ExplosionShape.java` | 78 | Port | G05 |  |
| `weapon/explode/shapes/ExplosionShapes.java` | 29 | Port | G05 |  |
| `weapon/explode/shapes/ParabolaExplosion.java` | 192 | Port | G05 |  |
| `weapon/explode/shapes/SphereExplosion.java` | 124 | Port | G05 |  |
| `weapon/firearm/FirearmAction.java` | 115 | Port | G03 |  |
| `weapon/firearm/FirearmState.java` | 17 | Port | G03 |  |
| `weapon/firearm/FirearmType.java` | 43 | Port | G03 |  |
| `weapon/info/DualWield.java` | 98 | Rewrite | G07 | `DualWieldSpec`, `GunsCore` (G07b); `dual-wield: true` in the gun file, bundled `pistol` and `revolver` |
| `weapon/info/InfoHandler.java` | 347 | Port | G01 |  |
| `weapon/info/WeaponConverter.java` | 134 | Skip | — | turns plain items that look like a weapon (same type, name, lore, enchantments or model data) into that weapon |
| `weapon/info/WeaponInfoDisplay.java` | 353 | Port | G01 |  |
| `weapon/info/WeaponItemSerializer.java` | 96 | Port | G01 |  |
| `weapon/melee/MeleeHandler.java` | 211 | Rewrite | G07 | `MeleeSpec`, `GunFiring`; uses the shared damage and protection path; no bundled weapon uses it |
| `weapon/placeholders/PAmmoAvailable.java` | 33 | Rewrite | G06 | into `IronroostExpansion` |
| `weapon/placeholders/PAmmoLeft.java` | 29 | Rewrite | G06 | into `IronroostExpansion` |
| `weapon/placeholders/PAmmoType.java` | 34 | Rewrite | G06 | into `IronroostExpansion` |
| `weapon/placeholders/PDurability.java` | 36 | Rewrite | G06 | into `IronroostExpansion` |
| `weapon/placeholders/PFirearmState.java` | 41 | Rewrite | G06 | into `IronroostExpansion` |
| `weapon/placeholders/PMaxDurability.java` | 34 | Rewrite | G06 | into `IronroostExpansion` |
| `weapon/placeholders/PReload.java` | 35 | Rewrite | G06 | into `IronroostExpansion` |
| `weapon/placeholders/PSelectiveFireState.java` | 30 | Rewrite | G06 | into `IronroostExpansion` |
| `weapon/placeholders/PWeaponTitle.java` | 25 | Rewrite | G06 | into `IronroostExpansion` |
| `weapon/placeholders/PlaceholderValidator.java` | 40 | Rewrite | G06 | into `IronroostExpansion` |
| `weapon/placeholders/WeaponPlaceholderHandlers.java` | 28 | Rewrite | G06 | into `IronroostExpansion` |
| `weapon/projectile/AProjectile.java` | 533 | Port | G02 | bullet visuals use Display entities or particles instead of NMS fake entities |
| `weapon/projectile/FoliaProjectileSpawner.java` | 76 | Skip | — | Folia is out of scope |
| `weapon/projectile/HitBoxValidator.java` | 86 | Port | G02 | bullet visuals use Display entities or particles instead of NMS fake entities |
| `weapon/projectile/ProjectileScript.java` | 107 | Port | G02 | bullet visuals use Display entities or particles instead of NMS fake entities |
| `weapon/projectile/ProjectileScriptManager.java` | 24 | Port | G02 | bullet visuals use Display entities or particles instead of NMS fake entities |
| `weapon/projectile/ProjectileSpawner.java` | 73 | Port | G02 | bullet visuals use Display entities or particles instead of NMS fake entities |
| `weapon/projectile/RemoveOnBlockCollisionProjectile.java` | 45 | Port | G02 | bullet visuals use Display entities or particles instead of NMS fake entities |
| `weapon/projectile/SpigotProjectileSpawner.java` | 87 | Port | G02 | bullet visuals use Display entities or particles instead of NMS fake entities |
| `weapon/projectile/weaponprojectile/Bouncy.java` | 188 | Port | G05, G07 | thrown things bounce and roll (`Explosive`, G05); bullets glance off blocks (`ProjectileSpec`, G07) |
| `weapon/projectile/weaponprojectile/ListHolder.java` | 107 | Port | G02 | bullet visuals use Display entities or particles instead of NMS fake entities |
| `weapon/projectile/weaponprojectile/Projectile.java` | 182 | Port | G02 | bullet visuals use Display entities or particles instead of NMS fake entities |
| `weapon/projectile/weaponprojectile/ProjectileSettings.java` | 341 | Port | G02 | bullet visuals use Display entities or particles instead of NMS fake entities |
| `weapon/projectile/weaponprojectile/StickedData.java` | 61 | Rewrite | G07 | folded into `Explosive`'s stuck state |
| `weapon/projectile/weaponprojectile/Sticky.java` | 75 | Port | G07 | `ThrowSpec` sticky throws; no bundled weapon uses it |
| `weapon/projectile/weaponprojectile/Through.java` | 100 | Port | G07 | bullets go through creatures (`ProjectileSpec`); bundled `marksman-rifle` |
| `weapon/projectile/weaponprojectile/WeaponProjectile.java` | 527 | Port | G02 | bullet visuals use Display entities or particles instead of NMS fake entities |
| `weapon/reload/ChainTask.java` | 64 | Port | G03 |  |
| `weapon/reload/ReloadHandler.java` | 633 | Port | G03 |  |
| `weapon/reload/ammo/Ammo.java` | 137 | Port | G03 |  |
| `weapon/reload/ammo/AmmoConfig.java` | 168 | Port | G03 |  |
| `weapon/reload/ammo/AmmoConverter.java` | 43 | Skip | — |  |
| `weapon/reload/ammo/ExperienceAmmo.java` | 60 | Skip | — | not in 0.11.0: ammo is shop items or Vault money |
| `weapon/reload/ammo/IAmmoType.java` | 14 | Port | G03 |  |
| `weapon/reload/ammo/ItemAmmo.java` | 268 | Rewrite | G03 | uses Ironroost's `AmmoCatalog` |
| `weapon/reload/ammo/MoneyAmmo.java` | 68 | Rewrite | G03 | through Vault (`MoneyCost`) |
| `weapon/scope/ScopeHandler.java` | 376 | Rewrite | G04 | attribute zoom by default, PacketEvents zoom when present (D3, v1.1) |
| `weapon/shoot/AModifyWhen.java` | 94 | Port | G02 |  |
| `weapon/shoot/FullAutoTask.java` | 230 | Port | G02 |  |
| `weapon/shoot/NumberModifier.java` | 27 | Port | G02 |  |
| `weapon/shoot/SelectiveFireState.java` | 48 | Port | G02 |  |
| `weapon/shoot/ShootHandler.java` | 851 | Port | G02 |  |
| `weapon/shoot/ShootLocationChooser.java` | 186 | Port | G02 |  |
| `weapon/shoot/recoil/RecoilController.java` | 164 | Port | G04 | view turned with `ViewRotation` (G00 probe) |
| `weapon/shoot/recoil/RecoilProfile.java` | 137 | Port | G04 | view turned with `ViewRotation` (G00 probe) |
| `weapon/shoot/spread/ChangingSpread.java` | 135 | Port | G02 |  |
| `weapon/shoot/spread/ModifySpreadWhen.java` | 77 | Port | G02 |  |
| `weapon/shoot/spread/Point.java` | 31 | Skip | — | image spread patterns are not in 0.11.0 |
| `weapon/shoot/spread/Spread.java` | 139 | Port | G02 | random spread only; its image-pattern branch (`SpreadImage`, `Point`, `Sprite`) is not in 0.11.0 |
| `weapon/shoot/spread/SpreadImage.java` | 151 | Skip | — | image-based spread patterns are not in 0.11.0; the shotgun uses random spread |
| `weapon/shoot/spread/Sprite.java` | 44 | Skip | — | image spread patterns are not in 0.11.0 |
| `weapon/skin/BaseSkin.java` | 103 | Rewrite | G04R, G07 | model per gun in G04R; models per state (aiming, reloading, sprinting) in G07 |
| `weapon/skin/BaseSkinSelector.java` | 168 | Rewrite | G04R, G07 | model per gun in G04R; models per state (aiming, reloading, sprinting) in G07 |
| `weapon/skin/RelativeSkin.java` | 128 | Rewrite | G04R, G07 | model per gun in G04R; models per state (aiming, reloading, sprinting) in G07 |
| `weapon/skin/RelativeSkinSelector.java` | 188 | Rewrite | G04R, G07 | model per gun in G04R; models per state (aiming, reloading, sprinting) in G07 |
| `weapon/skin/Skin.java` | 28 | Rewrite | G04R, G07 | model per gun in G04R; models per state (aiming, reloading, sprinting) in G07 |
| `weapon/skin/SkinHandler.java` | 95 | Rewrite | G04R, G07 | model per gun in G04R; models per state (aiming, reloading, sprinting) in G07 |
| `weapon/skin/SkinSelector.java` | 148 | Rewrite | G04R, G07 | model per gun in G04R; models per state (aiming, reloading, sprinting) in G07 |
| `weapon/stats/PlayerStat.java` | 50 | Skip | — | stats database (plan 1.3, later) |
| `weapon/stats/StatsHandler.java` | 273 | Skip | — | stats database (plan 1.3, later) |
| `weapon/stats/WeaponStat.java` | 87 | Skip | — | stats database (plan 1.3, later) |
| `weapon/trigger/AmmoTypeSwitchTriggerListener.java` | 63 | Port | G01 |  |
| `weapon/trigger/Circumstance.java` | 129 | Port | G01 |  |
| `weapon/trigger/SelectiveFireTriggerListener.java` | 70 | Port | G01 |  |
| `weapon/trigger/Trigger.java` | 172 | Port | G01 |  |
| `weapon/trigger/TriggerListener.java` | 31 | Port | G01 |  |
| `weapon/trigger/TriggerType.java` | 44 | Port | G01 |  |
| `weapon/weaponevents/PrepareWeaponShootEvent.java` | 170 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/ProjectileEndEvent.java` | 32 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/ProjectileEvent.java` | 60 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/ProjectileExplodeEvent.java` | 134 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/ProjectileHitBlockEvent.java` | 84 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/ProjectileHitEntityEvent.java` | 99 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/ProjectilePreExplodeEvent.java` | 59 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponAssistEvent.java` | 55 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponDamageEntityEvent.java` | 397 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponEquipEvent.java` | 28 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponEvent.java` | 113 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponFirearmEvent.java` | 126 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponFullAutoEvent.java` | 93 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponGenerateEvent.java` | 49 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponHapticEvent.java` | 91 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponKillEntityEvent.java` | 67 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponMeleeHitEvent.java` | 82 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponMeleeMissEvent.java` | 75 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponPostShootEvent.java` | 40 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponPreReloadEvent.java` | 41 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponPreShootEvent.java` | 41 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponRecoilEvent.java` | 147 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponReloadCancelEvent.java` | 40 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponReloadCompleteEvent.java` | 27 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponReloadEvent.java` | 116 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponScopeEvent.java` | 165 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponSelectiveFireChangeEvent.java` | 61 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponShootEvent.java` | 41 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponSkinEvent.java` | 119 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `weapon/weaponevents/WeaponStopShootingEvent.java` | 31 | Rewrite | G06 | only GunShoot, GunHit, GunKill, GunReload events (plan 7.3) |
| `wrappers/EntityWrapper.java` | 282 | Rewrite | G01 | state folded into `GunHolder` |
| `wrappers/HandData.java` | 336 | Rewrite | G01 | state folded into `GunHolder` |
| `wrappers/MessageHelper.java` | 35 | Rewrite | G01 | Ironroost's lang files |
| `wrappers/MoveTask.java` | 211 | Rewrite | G01 | state folded into `GunHolder` |
| `wrappers/PlayerWrapper.java` | 168 | Rewrite | G01 | state folded into `GunHolder` |
| `wrappers/StatsData.java` | 302 | Skip | — |  |
| `wrappers/ZoomData.java` | 136 | Rewrite | G01 | state folded into `GunHolder` |
| `WeaponMechanicsCommand.kt` | 1483 | Skip | — | `/wm` command; replaced by `/ir gun` (G01) |
| `weapon/damage/ExplosionDamageSource.kt` | 24 | Rewrite | G02 | damage source types become a Paper `DamageSource` (R6) |
| `weapon/damage/MeleeDamageSource.kt` | 15 | Rewrite | G02 | damage source types become a Paper `DamageSource` (R6) |
| `weapon/damage/ProjectileDamageSource.kt` | 22 | Rewrite | G02 | damage source types become a Paper `DamageSource` (R6) |
| `weapon/damage/WeaponDamageSource.kt` | 56 | Rewrite | G02 | damage source types become a Paper `DamageSource` (R6) |
| `weapon/damage/WeaponDamageType.kt` | 10 | Rewrite | G02 | damage source types become a Paper `DamageSource` (R6) |

Totals: Port 13074 lines, Rewrite 8287 lines, Skip 3940 lines (all 25301 lines, 189 files). Nothing is deferred any more: G07 settled every file that G00 left for it.
