# Donut Dopamine  (Fabric, Minecraft 26.2)

Client-side screen effects for DonutSMP. Every time you get paid, get a teleport request,
get an order delivery, or hit an alert, your screen goes off.

| Trigger | What happens |
|---|---|
| **Paid** | Gold glow, confetti cannons from both corners, coin rain, sparks, shockwave rings, light rays, a rainbow count-up "+$25M" banner, tier label (NICE → LEGENDARY), combo counter, jingle. $100M+ adds fireworks. Screen shake + flash on big ones. |
| **TP request** | Purple/cyan portal vortex, spinning dashed rings, glitch slices, "TELEPORT REQUEST - Steve wants to teleport to you - /tpaccept to accept" |
| **Order delivery** | Emerald glow, Minecraft-style blocks rain down and bounce, "ORDER DELIVERED +64 Diamond Blocks from Steve" |
| **Order complete** | Fireworks, cannons, rays, "ORDER COMPLETE!" |
| **Alert** | Red siren: hazard tape across the top/bottom, rising embers, shake, bell jingle, "!! ALERT !!" |

Also: a top-left **session earnings** counter that counts up as you get paid.
"Paid" covers `/pay`, auction-house sales, auction earnings, kill rewards and `/sell`
(each can be switched off in the config).

Effects draw over the HUD **and over any open menu** (so you still see them inside `/orders`).
It only reads chat your client already receives. It never sends anything to the server,
never touches packets, and uses no mixins.

## Build (needs JDK 25)

```
./gradlew build          (Windows: gradlew.bat build)
```
The jar appears in `build/libs/` - use `donut-dopamine-1.0.0.jar` (not the `-sources` one).
Put it in `.minecraft/mods/` with **Fabric Loader 0.20.1+** and **Fabric API 0.161.2+26.2**.
Open the folder in IntelliJ IDEA (with a JDK 25) to edit it.

## First launch: test it, then calibrate it

In game run `/dopamine` for the list. The useful ones:

* `/dopamine test pay 25m`   - fire a payment effect (try `5k`, `500k`, `5m`, `50m`, `500m`, `5b` to see every tier)
* `/dopamine test tpa`, `test order`, `test complete`, `test alert`
* `/dopamine sim Steve paid you $ 25M`  - run any line through the parser and see if it matches
* `/dopamine recent`  - shows the last chat lines the mod saw

**Important - the TPA and alert wording.** The money / order patterns come from real DonutSMP chat lines
other players have logged. I could not find DonutSMP's exact *incoming teleport request* line, so the TP
patterns are educated guesses. Have a friend `/tpa` you once, run `/dopamine recent`, and if it did not fire,
copy the real line into `tpaPatterns` in `config/donut-dopamine.json` (group 1 = the player's name), then
`/dopamine reload`. Use `/dopamine sim <line>` to check. The same goes for `alertPatterns`.
If DonutSMP shows TP requests only as a GUI popup with no chat text, there is nothing to detect.

## Config  (`.minecraft/config/donut-dopamine.json`)

`intensity` (0.1-3), per-trigger on/off, per-money-source on/off, `minSellPayout`, `tierThresholds`
(the 6 $ amounts where a payment moves up a tier), `comboWindowSeconds`, `sounds`, `screenShake`,
`flashes`, `showSessionTicker`, `mentionAlert` (alert when someone says your name), and the regex lists.
`/dopamine reload` re-reads it without restarting.

**Photosensitivity:** set `flashes` and `screenShake` to false (or `/dopamine toggle flash`).
Full-screen flashes are already capped at about 3 per second.

## Notes

* Anti-spoof: all money / order patterns must match from the **start** of the line, so someone typing
  "Steve paid you $1B" in public chat (which starts with their rank/name) cannot trigger anything.
  Signed player chat can only ever trigger the generic alert.
* Visual-only, client-side HUD overlay. As with any mod, check the DonutSMP rules if you are unsure.
* Built for 26.2 specifically (`GuiGraphicsExtractor`, `HudElementRegistry`, `ClientCommands`,
  Loom `net.fabricmc.fabric-loom`, no mappings). Minecraft 26.3+ changed more rendering internals, so
  it would need re-checking there.

## No Java? Let GitHub build the jar

1. Make a free GitHub repo and upload everything in this folder (including the hidden `.github` folder).
2. Open the repo's **Actions** tab. The "Build mod jar" run starts by itself (or click **Run workflow**).
3. When it turns green, open the run and download the **donut-dopamine-jar** artifact at the bottom.
   Unzip it - the `.jar` inside is your mod.
