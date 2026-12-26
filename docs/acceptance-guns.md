# Ironroost 0.11 acceptance matrix (guns)

This is the guns' acceptance matrix (merge plan for the WeaponMechanics guns, section 10, cases V01 to V16). For each
case it lists the automated tests that cover it and what can only be seen on a real server. Unless a line says
otherwise, every test runs on the simulated server (`testkit/FakePlatform`, `testkit/FakeGunPort`) with a fixed clock
and fixed random numbers, in every `mvn -B clean verify`. Test classes are under `src/test/java/tw/sunlittown/ironroost/gun/`.

"Not verified" means no automated test can show it and nobody has tried it on a real server yet; the steps for trying
it are in [`real-server-test-g08.md`](real-server-test-g08.md). The 0.10.0 matrix (turrets and drones) is
[`acceptance-report.md`](acceptance-report.md).

## Test runs

| Run | Result |
| --- | --- |
| G08b: `mvn -B clean verify` (JDK 25, Paper API 26.4 built from Paper `b714792`) | exit 0, 1383 tests, 0 failures, 0 errors, 0 skipped |
| G08b review: the same | exit 0, 1385 tests, 0 failures, 0 errors, 0 skipped |

## Cases

| ID | Case | Covered by | Real server |
| --- | --- | --- | --- |
| V01 | The first playable scene (plan 1.1) on a clean Paper server, SQLite, no optional plugins | `FirstPlayableTest` step1 to step7 (`/ir gun give` for every bundled gun through the command; right click, held key, Q reloads, left click scopes, the sniper's steps; the aim climbs and comes back, spread follows sneaking, aiming and jumping; walls, distance and head shots; an empty magazine asks for a reload that needs `ammo.yml` rounds; the magazine after switching, rejoining and restarting; the shotgun's shell by shell loading stopped by a shot). Also `RecoilControllerTest`, `SpreadTest`, `ScopeTest`, `BallisticsTest`, `DamageTest`, `HitboxTest`, `ShootModeTest`, `ReloadTest`, `AmmoSharedCatalogTest` | How a held key and the recoil feel in a real client (step 1 of the real-server script). Magazines live on the item, so the database plays no part |
| V02 | WorldGuard area with PvP off: players spared, mobs hit, explosions spare players | `FirstPlayableTest.step8WithWorldGuardsNoPvpAreaPlayersAreSparedAndMobsAreNot`; `ProtectionGunTest.worldGuardsNoPvpAreaSparesPlayersOnly`, `aNoPvpAreaWhereTheShooterStandsCountsToo`, `aSparedPlayerStopsTheBulletAndWearsNothing`; `ThrowableTest.aRocketExplodesWhereItHitsAWallAndSparesPlayersWhereTheRulesSaySo` (a WorldGuard area); `ExplosionEventsTest.aPlayerTheProtectionRulesSpareNeverReachesTheEvent`; `SpecialWeaponsTest.aFlashbangSparesPlayersWherePlayersMayNotFight` | With the real WorldGuard plugin: not verified (the tests use the bridge's stand-in, the same one the 0.10.0 turret tests use) |
| V03 | Towny town with PvP off; members of one town don't hurt each other with friendly fire off | `ProtectionGunTest.townysPvpOffTownSparesPlayers`, `friendlyFireOffSparesTheShootersTownAndFriends`, `friendlyFireOffSparesTheShootersPetsAndTheirFriendsPets`; `GunDroneHitTest.aFriendsBulletsDontCountWithFriendlyFireOff` | With the real Towny plugin: not verified |
| V04 | One ammo item loaded into a machine gun drone and a rifle; each takes its own | `AmmoSharedCatalogTest.oneStackOfRoundsFeedsADroneAndAGunEachTakingItsOwn`; `AmmoUpgradeTest.aServerUpdatingFromOneZeroGetsTheGunAmmoKindsAndCanReload` | |
| V05 | Switching slots during a reload: the rounds not loaded stay with the player, the magazine is right | `ReloadTest.switchingSlotsStopsTheReloadAndTakesNothing`, `ammoTakenOutDuringTheReloadIsNotLoaded`; `DupeTest.startingAndStoppingAReloadOverAndOverTakesNothingAndGivesNothing`, `aShotgunStoppedOverAndOverOnlyKeepsTheShellsReallyLoaded`, `aGunDroppedDuringAReloadCarriesOnlyWhatFinishedLoading`; `ReloadInterruptTest.movingTheGunInTheInventoryDuringAReloadStopsItAndTakesNothing`. Rounds are taken only when a loading step finishes, so nothing has to be given back | |
| V06 | Leaving in the middle of firing and joining again: the magazine can only go down | `GunAcceptanceTest.v06LeavingInTheMiddleOfAutomaticFireAndComingBackNeverAddsRounds` (new); `TriggerTest.leavingAndDyingWriteTheMagazineBack`, `memoryThatTheItemOutlivedAddsNoRounds`, `roundsNotWrittenBecauseTheGunWasAwayAreKeptAsTheLowerCount`, `droppingOrDyingWithStaleMemoryWritesNoMoreRounds`; `WriteBackTest.randomPlayNeverCreatesRounds`; `ReloadInterruptTest.leavingDuringAReloadTakesNothingForTheUnfinishedStep` | |
| V07 | A gun copied in creative mode: each copy has its own magazine | `DupeTest.aCopiedGunHasItsOwnMagazineAndAReloadFillsOnlyOne`; `GunItemsTest.theCreativeCopyGetsANewIdAtOnce`, `aCopiedGunGetsItsOwnIdWhenTakenInHand`, `aGunInAnotherPlayersHandWithTheSameIdIsACopy`; `DualWieldTest.aCopyInTheOtherHandGetsANewId` | Middle-click copying in a real creative inventory (real-server step 2) |
| V08 | The gun shop with and without Vault | `GunShopTest` (money price with an economy, a money price refused and never free without one, item prices without Vault, mixed prices, a failed payment gives back the items, a player who can't pay gets nothing, the menus) | With a real economy plugin: not verified |
| V09 | `/ir reload` changes a gun's file: the old gun in hand follows the new values and still works | `GunAcceptanceTest.v09TheReloadCommandGivesAGunInHandTheNewValuesAndItKeepsWorking` (new, through the command); `GunTypeLoaderTest.aGunInHandFollowsTheNewFileAfterReload`, `aBrokenFileOnReloadKeepsTheGunsInUse`, `aGunFitsItsTypeAfterTheFileChanged`; `GunPriceUpdateTest.gunsMadeBeforeTheTypeWoreOutStartFullWhenItDoes` | |
| V10 | F switches the fire mode while holding a gun; with the gun put away F is the drone hotkey again | `KeyConflictTest.aGunThatUsesTheKeyHasIt`, `aGunThatDoesntUseTheKeyLeavesItToTheDrone`, `withoutAGunTheKeyIsTheDroneHotkeyAgain`; `ShootModeTest` | |
| V11 | 100 bullets in the air at once: the limit holds and TPS does not drop noticeably | `GunAcceptanceTest.v11TheProjectileLimitInConfigHoldsAndShotsThatCantFlyUseNothing` (new: `max-projectiles-in-air: 100`, 30 players firing slow bullets every tick); `BallisticsTest.atMostTheLimitFliesMoreWaitAndTheRestAreNotFired`, `theLimitInConfigIsUsed`; `ThrowableTest.theProjectileLimitHoldsAndUsesNothingUp`; `GunAcceptanceEdgeCasesTest.v11AThrownItemThatDoesntExplodeIsNotUsedUpWhenNoBulletCanFlyOrWait`; `SpecialWeaponsTest.bombletsTheProjectileLimitHasNoRoomForAreNeverThrown` | **TPS: not verified** (real-server step 3). Every bundled gun's bullets hit at once and don't count toward the limit; only slower bullets, the rocket launcher and the thrown weapons do |
| V12 | Several servers with HuskSync: the magazine stays after switching servers | `GunAcceptanceTest.v12TheMagazineIsWrittenBackBeforeASyncPluginSavesTheInventory` (new: the quit listener is at the earliest priority); `GunAcceptanceEdgeCasesTest.v12IronroostIsEnabledBeforeHuskSyncSoItsQuitListenerRunsFirst` (`loadbefore: [HuskSync]`: HuskSync's own quit listener is also at the earliest priority by default, and of two such listeners the plugin enabled first runs first); `TriggerTest.leavingAndDyingWriteTheMagazineBack`, `switchingSlotsWritesTheGunBefore`, `anInventoryClickWritesTheMagazinesFirst`; `DualWieldTest.leavingTheOffHandWritesItsRoundsBack` | **Not verified**: needs two servers with HuskSync (real-server step 4) |
| V13 | Resource pack: a player with it sees the models and hears the pack's sounds; one without it sees vanilla items and hears vanilla sounds; guns work the same | `PackStatusTest.eachPlayerHearsTheSoundsOfTheirOwnPackState`, `aGunShootsTheSameWithOrWithoutThePack`, `decliningTellsThePlayerOnceThatGunsLookPlain`, `noneDeliveryWithAssumeLoadedPlaysPackSoundsToEveryone`; `PackSoundsTest` (both sounds play by default with `delivery: none`, each bundled gun has its own vanilla item); `WeaponMatrixGunTest.everyWeaponLooksLikeADifferentVanillaItemWithoutThePack`; `pack/ItemDefinitionTest`; `ScopeAndPackEdgeCasesTest.theBundledPackIsAValid264PackWithEachGunsVanillaItemAsFallback` | What a real client shows and plays: real-server step 5 (earlier G04R and G07 scripts already ask for it) |
| V14 | The gun pack next to the server.properties pack; `/ir gun pack rebuild` sends the new pack to players who loaded it | `GunAcceptanceTest.v14TheRebuildCommandSendsTheNewPackNextToOtherPacksToThoseWhoHadIt`, `v14WithDeliveryNoneTheRebuildCommandOnlyRewritesTheZip` (new, through the command); `PackDeliveryTest.urlDeliverySendsTheOwnersAddressAfterTheDelay` (never replaces other packs), `rebuildingAfterAChangeSendsTheNewPackToThoseWhoHadIt`, `aReloadThatChangesThePackResendsItToo`, `noneDeliverySendsNothing`, `theStatusCommandShowsTheSha1TheWayAndEachPlayer`; `PackStatusTest.answersAboutOtherPacksAreIgnored`; `GunApiProbeTest.aPackCanBeSentNextToOtherPacksAndItsAnswerRead` | Two packs stacked in a real client: real-server step 6. On SunlitTown the players install the pack themselves (`delivery: none`), so there `rebuild` only writes a new zip |
| V15 | Aiming: without PacketEvents a slowing zoom; with it a zoom that doesn't slow; PacketEvents stopping midway falls back and no view stays zoomed | `ScopeTest.withPacketEventsScopesUseItAndNothingIsCapped`, `packetEventsGoingAwayEndsTheZoomAndFallsBackAndComingBackSwitchesAgain`, `thePacketEventsMethodFallsBackWithoutItAndTheWalkSpeedMethodCanBeChosen`; `ScopeAndPackEdgeCasesTest.packetEventsInItsDisableEventEndsTheZoomsAndIsNotPickedAgain`, `theBukkitPortDoesNotKeepPacketEventsWhileItIsLeaving`; `ZoomDriversTest`; `PacketEventsIsolationTest`. The tests see which method zooms (the fake port's calls); the PacketEvents method only sends the field-of-view packet and never touches the speed attribute or walk speed | With the real PacketEvents plugin: not verified (real-server step 7, and `real-server-test-g04.md`) |
| V16 | Switching backend servers behind Velocity doesn't download the pack again | `GunAcceptanceTest.v16TwoBackendServersOfferTheSamePackIdAndHash` (new: two plugin folders give the same pack id and SHA-1); `PackDeliveryTest.thePackIsBuiltInThePluginFolderOnStart` (a restart gives the same SHA-1); `pack/PackBuilderTest.theSameFilesGiveTheSameZipAndSha1` | **Not verified**: needs Velocity with two backends (real-server step 8). With `delivery: none` nothing is sent, so nothing can be downloaded twice |

## Defects found and fixed in G08b

- **V11: a shot with no room for its bullets used a round.** When as many slow bullets waited as were flying (twice the
  limit in all), a gun still took a round, wore and played its sound, and the bullet was thrown away. In the new
  test, 300 pulls took 300 rounds for 200 bullets. Now such a shot is refused before anything is used, as rockets and
  grenades already were (`GunFiring#fireShot`, `BulletFlights#hasRoom`).

## Defects found and fixed in the G08b review

- **V11: a thrown item that doesn't explode was used up with no room.** The G08b check left out guns with
  `shoot.consume-item: true`, but such an item without an explosion flies as a slow bullet too. With the bullets full,
  a throw took the item and the bullet was thrown away. No bundled weapon is like that (all bundled thrown ones
  explode); a server's own throwing item could be. Now refused before anything is used (`GunFiring#fireShot`).
- **V12: the magazine could reach HuskSync after the inventory was saved.** HuskSync's quit listener is at the earliest
  priority by default, like Ironroost's, so which ran first depended on the order the plugins were enabled. If HuskSync
  went first, it saved the item with the magazine from before the last shots, and the next server got more rounds.
  `plugin.yml` now has `loadbefore: [HuskSync]`.

## Known limits (not changed)

- Slow bullets and rockets or grenades are limited separately: slow bullets fly up to the limit by themselves, and a
  rocket or grenade is refused once bullets and explosives together reach it. With both in the air the total can go
  past the limit, up to twice it. Bullets that hit at once (those of every bundled gun) never count; of the bundled weapons only the rocket launcher
  and the thrown ones (grenades, flashbang, semtex, airstrike) fly.
