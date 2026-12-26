# Real-server test script: the guns' resource pack (G04R)

Everything added for the resource pack was tested on the simulated server only (`gun/pack/PackBuilderTest`,
`gun/pack/ItemDefinitionTest`, `gun/pack/AssetCreditsTest`, `gun/PackDeliveryTest`, `gun/PackStatusTest`,
`gun/SelfHostTest`). The models and textures have never been seen in a real game client. This script is what is worth
checking by hand on a **test** server. Each step says what to look for; record anything that looks wrong and what
happened (a screenshot helps for the model angles).

## Setup

- Paper 26.4.1, Java 25, the Ironroost 0.11 test jar in `plugins/`. Two accounts, P (operator) and Q.
- The shipped default is `guns.resource-pack.delivery: none` (Ironroost sends nothing and opens no port). For this
  test set `delivery: self-host` in `config.yml` and open TCP port 8163 on the host (or pick another with
  `self-host.port`). If players join through a proxy (Velocity) or a DDoS-protection address, set
  `self-host.public-address` to the address they can download from, for example `http://play.example.com:8163`.
  First check that a fresh install with the shipped `config.yml` serves nothing: nothing listens on 8163 and
  `/ir gun pack status` says "none".
- Optional for step 6: a server resource pack of your own in `server.properties` (`resource-pack=` and
  `resource-pack-sha1=`).

## Steps

1. **The pack is built.** After the start, `plugins/Ironroost/resourcepack/Ironroost-pack.zip` exists. Restart: the
   console shows the same SHA-1 in `/ir gun pack status`, and the zip's date doesn't change.
2. **Status.** P runs `/ir gun pack status`: file size, number of gun models, SHA-1, "self-host" and the port, and
   each online player with their state. Q (no permission) gets "no permission".
3. **Accepting.** Q joins: about a second later a download prompt with the text from the language file. Q accepts.
   `/ir gun pack status` shows Q as "loaded". Give Q each gun (`/ir gun give Q rifle`, `pistol`, `smg`, `shotgun`):
   - each gun shows its own model in the hotbar, in first person, in third person (F5) and dropped on the ground;
   - **write down which angles look wrong** (barrel pointing back, gun too big or too small, upside down in the
     inventory icon): the angles in the models' `display` section are guesses;
   - shooting, reloading and the empty click use the pack's sounds (each gun sounds a little different);
   - firing a full-auto rifle and switching hotbar slots: the hand does not bob up and down at each shot.
4. **Declining.** Q leaves, joins again and declines. Q gets one chat line saying guns look like plain items. Guns
   show as feathers; shots, reloads and zoom work the same; Q hears the vanilla sounds. Q is not kicked. P (who
   accepted) next to Q hears the pack sounds for Q's shots, and Q hears vanilla sounds for P's shots.
5. **Required.** Set `required: true`, `/ir reload`, Q joins and declines: the client disconnects Q (that's the
   client's doing). Set it back to `false`.
6. **Two packs.** With your own `server.properties` pack: Q joins and gets both prompts (or both packs at once). Both
   load: your pack's changes and the gun models are both visible. If your pack also changes the feather, one of them
   wins: note which, and try `model-mode: item-model` (guns then show the missing-model cube to players without the
   pack).
7. **Rebuild.** Put a different 16x16 PNG at
   `plugins/Ironroost/resourcepack/overrides/assets/ironroost/textures/item/gun/rifle.png` and run
   `/ir gun pack rebuild`: it says the pack was rebuilt and sent to the players who had it; their rifle changes
   without rejoining. Running it again says nothing changed.
8. **URL.** Upload the zip somewhere players can download it directly, set `delivery: url` and `url:`, `/ir reload`.
   Q rejoins and loads it. Change an override and rebuild **without** uploading again: Q's load fails, and
   `/ir gun pack status` suggests checking the SHA-1. Upload again and rejoin: it loads.
9. **None.** `delivery: none`: nothing is sent. Merge the zip's files into your own server pack, set
   `assume-loaded: true`, `/ir reload`: everyone hears the pack sounds.
10. **Port taken.** Start something else on port 8163 (or set the port to one in use) and restart: the console warns
    that it could not listen, `/ir gun pack status` says it isn't serving, guns still work as plain items.
11. **Security.** From a browser, `http://<server>:8163/Ironroost-pack.zip` downloads the zip; any other path
    (`/`, `/config.yml`) answers 404.
12. **Velocity (if you run several servers).** Move Q between two servers that both run Ironroost with the same pack:
    Q should not download it again (same id and SHA-1). Unverified (plan R12).

## Known unknowns

- The resource pack format number (`pack-format: 104`) was checked against the version data of 26.4 and 26.4.1 (both
  104.0). If the client still marks the pack as "made for an older/newer version", note it.
- Whether the server's Java has the `jdk.httpserver` module (plan R11). Without it, the console says so at start and
  `self-host` is off; use `url` or `none`.
- Whether the address a player joined with is passed on behind a proxy (empty `public-address`). Even when it is,
  that host name usually points at the proxy, not this server, so behind Velocity set `public-address`.
- The web server hands each download to one of two threads. A client that connects and sends its request very slowly
  can hold one for a while; it only delays other pack downloads, never the game.
