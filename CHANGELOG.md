# Changelog
## 0.1.0
- First version. Per-player Arcana / Ad Astra destination, server-side, saved with the player.
- HUD (destination, flight method, entry altitude, altitude), movable and toggleable in config.
- Arcana's automatic transition skipped for Ad Astra mode players and anyone in an Ad Astra rocket (optional mixin).
- Ad Astra planet menu opened at the configured altitude (default Y 5000) for Ad Astra mode players.

## 0.1.1
- HUD: jetpack/exosuit names, display-only protection line.

## 0.1.2
- Protection line now reads Create: Lanterns ring life support and Ad Astra suit oxygen state (display only).

## 0.1.3
- Protection computed on the server and synced to the HUD; detects Giselle Addon oxygen proof.

## 0.1.4
- Viltrumite oxygen reserve, vacuum and cold resistance; sealed Marvel suit air; Arcana and Ad Astra hooks; HUD oxygen/energy/sources.

## 0.1.5
- Viltrumite Core native menu follows mode; Lanterns menu de-duplication; Exosuit Life-Support Module (Curios); optional superhero power list; persistence safeguards; /usn commands.

## 0.1.6
- Diagnostics for Arcana's space sky (client only, off by default): `/usnsky nodepth` draws the Earth and Moon surfaces without the depth test; `/usnsky dump` logs GL state and depth values around the planet draws. Config: client `[diagnostics] disableSurfaceDepthTest`.

## 0.1.7
- `/usnsky dump` now also reports, per Earth/Moon/atmosphere layer, how many fragments were drawn and how many screen pixels changed, plus the planet texture's size and average colour.

## 0.1.8
- Sky dump also logs the GPU state at each draw inside an Arcana sky layer (vertex counts, scissor, colour mask, program link status, GL errors).

## 0.1.9
- Iris compatibility fix for Arcana's space sky (Earth/Moon invisible with Iris installed): Iris's fully buffered draw queue ignores endBatch(), so Arcana's planets were never drawn at the right time. With Iris present, the sky layers now use their own immediate buffer. Config: client [compat] arcanaSkyOwnBuffer (default true).

## 0.1.10
- Create: Lanterns ring life support and vacuum protection in Arcana's space (it only worked in Ad Astra space before). Costs the ring's own energy, no extra cost. Config: protection.lanternRing.enabled (default true). Not applied in Ad Astra space, so nothing is doubled.

## 0.1.11
- Fix: Arcana Earth/Moon vanishing when a shader pack (e.g. Complementary Reimagined) is on. Iris masks colour/depth writes for shaders it does not know; USN now lets Arcana's planet shader through, only while a planet layer is drawing (config compat.arcanaSkyAllowUnknownShader).
- /usnsky dump now also logs the active shader, Iris pipeline and Iris skip decision per draw.

## 0.1.12
- Diagnostic only, nothing is cleared: LeakWatch watches the previous world/player with weak references and logs which known fields in Arcana, Create: Lanterns and Neural Exosuit still hold them (config diagnostics.leakWatch, default on).
- /usnleak check, /usnleak status, /usnleak gc confirm (opt-in garbage collection).

## 0.1.13
- Diagnostics only: /usnsky skip <0-4|off> leaves one Arcana sky layer out, /usnsky allow <on|off> toggles the Iris override, /usnsky dump now also logs per-layer GL state before/after and the screen area each layer changed.

## 0.1.14
- With a shader pack active, Arcana's atmosphere layer is not drawn (it showed as a cyan wash with stripes over all of Earth). Config compat.arcanaSkyHideAtmosphereWithShaders.

## 0.1.15
- Diagnostic only: /usnleak find searches memory (read-only, background) for what keeps old worlds and players alive and logs the reference path.

## 0.1.16
- Memory leak workaround (config leakFix, default on): releases stale Celestisynth player entries and Arcana MobCasterClient's old world. Only stale entries are touched.

## 0.1.17
- Diagnostic only (no behaviour change): lag watch. Logs "[USN lag]" lines only when something is slow: server ticks over 150 ms, client game-thread stalls over 250 ms, GC time during them, and movement keys held without the player moving (says whether input, a freeze, or the server was the cause). `/usnlag status|reset`. Config: lagWatch.

## 0.1.18
- Diagnostic only: movement lag lines now also record velocity, collision, speed, effects, vehicle, blocks under the player and equipped items. Join-time gaps (no player yet) are no longer reported as freezes.

## 0.1.19
- Diagnostic only: `/usnleak find` no longer follows weak references or weak-map keys (they do not keep objects alive), so it only reports real holders.

## 0.1.20
- Diagnostic only: movement lag lines are now labelled WALKING / SWIMMING / FLYING / AIRBORNE and only measure HORIZONTAL movement (vertical flight speed no longer counts as "moved" or "not moved"). `/usnlag status` shows slow vs. normal starts per state.

## 0.1.21
- Join-time fix: while JEI Stuff scans villager trades at world join, map trades (Wan Ancient Beasts, Alex's Caves, Arcana) no longer run a slow structure search per test. Only active when JEI Stuff is on the call stack; real trades are untouched. Works on a dedicated server too. Config: compat.jeiStuffSkipMapSearch (common config, default on).

## 0.1.22
- Log-flood fix: GeckoLib's "Unable to find animation" error (Creeper Overhaul dripstone creeper, Ars Elemental flashjack) no longer prints a stack trace on every frame. First message is kept, repeats are shown at most once a minute with a count. Config: compat.quietGeckolibMissingAnimation (client, default on). Does not change how mobs look.

## 0.1.23
- Leak fix: Celestisynth has two more player lists (otherAnimationData, mirroredAnimationData) that kept old worlds alive; stale entries are now released too.
- /usnleak find no longer reports weak maps wrapped by synchronizedMap (Fauna Engine false alarm).

## 0.1.24
- /usnleak find searches deeper (3.5 million objects) so it can trace the last old worlds. Diagnostic only.

## 0.1.25
- /usnleak find: runs a full memory cleanup first (so objects that were just not collected yet are not reported), then searches much deeper and also through threads, thread-local data, lambdas and network tasks. Stops early if memory gets low. Diagnostic only.

## 0.1.26
- Leak fix: the Morph mod kept the previous (old) player and world alive in its hand renderer; that stale reference is now released.

## 0.1.27
- Crash fix: Iron's Lib player statues no longer crash the game when GeckoLib rejected their pose animation file at startup; the statue is drawn in its default pose and one warning is logged.

## 0.1.28
- Server-join crash fix: joining a dedicated server disconnected with "Network Protocol Error" because Pastel asked Apothic Enchanting for an enchantment level before enchantments had loaded while the creative tabs were being built. That one early question now answers 0 and the login finishes.

## 0.1.29
- Server fix: Iron Jetpacks' creative tab and JEI list missed every jetpack on a dedicated server because the server's jetpack list arrived after the game built the tabs. The creative tabs are now rebuilt once when the list arrives.

## 0.1.30
- Creative tabs: the 0.1.29 rebuild was skipped by the game/ModernFix cache ("nothing changed"). Now forces a real rebuild (twice with different permission flags), refreshes the creative search box, and repeats once ~5 s after joining any world so late server data (Iron Jetpacks, Gateways to Eternity, ...) shows up.

## 0.1.31
- Crash fix: Marvel Legacy drew your bracelet Curios slot in first person by casting it to its own type, so wearing another mod's bracelet (Reliquified Artifacts' Onion Ring) crashed the game (ClassCastException in PlayerRenderer). It now sees an empty slot for bracelets that are not its own. Config: compat.marvelLegacyBraceletFix.

## 0.1.32
- Client fix: when the server sends one hidden mob value of the wrong type for its slot ("Invalid entity data item type for field 15"), skip that value and log it instead of disconnecting. Config: compat.entityDataMismatchFix. Client only.

## 0.1.33
- New space menu (key J, rebindable): a starfield screen with three destination cards. Click one to travel there; the cards slide left and that destination's details appear on the right (entry altitude, your altitude, flight method, protection, oxygen and suit energy).
- Neural Exosuit card shown as "coming soon" until its space is supported.
- The on-screen readout is now one short line (destination and altitude), plus the oxygen reserve while it is being used. Full details are in the menu.
- The old quick-cycle key is gone. Everyone's J key now opens the menu.
- The server checks and rate-limits menu choices, and always sends the real mode back, so the screen cannot show a destination the server did not accept.

## 0.1.34
- New Iron Man scanner HUD, shown only while wearing a Marvel Iron Man, Iron Patriot or War Machine helmet: a tilted radar disc with sweep and height stalks (red = hostile, green = other life, gold = players), a threat list with names, distance and health, a 3D terrain scan that turns with you and marks nearby creatures, a compass strip, and altitude / speed / integrity readouts. Client only; reads nothing from the Marvel mod.
- The scanner HUD also shows suit energy % (Marvel suits), altitude, speed, integrity, XYZ coordinates and dimension. It switches by itself between COMBAT mode (red: threat list plus a Target Lock panel with the nearest enemy's health, armor, damage, distance, height and threat level) and EXPLORATION mode (cyan: biome, time, weather and nearby life). Combat starts when a hostile is within 24 blocks or you are hurt, and ends 6 seconds later. Optional key "Scanner HUD mode" (unbound by default) cycles auto / combat / exploration.
- Scanner HUD, more systems: eight modes that switch by themselves (Exploration cyan, Combat red-orange, Flight blue, Space purple, Mining amber, Stealth green, Emergency flashing red, Underwater teal; the optional key cycles auto and each mode). Per-piece armor integrity bars and the suit name (MARK XLII etc.), missing-armor warning, flashing warnings (incoming projectile with time to impact, lava/fire nearby, terrain ahead, ground impact, critical damage, low power, low oxygen), flight instruments (artificial horizon, vertical speed, Mach, heading, distance to ground, time to impact), space readout (oxygen reserve, protection, nav choice), underwater depth and air, mining ore count, last death location, friend/neutral/foe colours, boss priority for Target Lock, a helmet start-up sequence and an on-screen assistant that announces events (name and form of address configurable). If the HUD ever throws an error it switches itself off for the session instead of crashing the game.
- Config (client): ironhud.enabled, range, terrain, scale, color, assistantMessages, assistantName, assistantCallsYou.

## 0.1.35
- Scanner HUD: targeting brackets drawn over creatures in the world (up to 10: hostile, players, nearby neutral), with distance and names; the Target Lock creature gets a double pulsing frame, a health bar and a line showing where it is heading in one second.
- Scanner HUD: damage direction arc around the crosshair showing where a hit came from (with the attacker's name and distance), fading after about 3 seconds.
- Waypoints: /usnwp add [name], home, track <name>, untrack, remove <name>, list, clear; optional key "Add waypoint here". Saved in config/universalspacenav-waypoints.txt (per dimension). Shown as diamonds in the world, as markers on the compass, and as HOME / tracked rows with distance, direction and arrival time on the left panel.
- Scanner HUD settings: opacity, an on/off switch for every module (ironhud.modules.*) and pixel offsets for the radar, left panel, right panel and terrain scan (ironhud.positions.*).

## 0.1.36
- Scanner HUD restyle: helmet visor frame with glowing slits, edge darkening and scanlines, smoked-glass panels, amber headers, softer ice-white default colour.
- Terrain scan rebuilt as a real 3D view (height grid drawn with a ray caster): hills hide what is behind them, height colours, range marks, contact pillars, scan sweep.
- Free 360 degree flight for the Marvel Iron Man suits (config `flight360`, `flightSpeed`, `flightLean`): W flies where you look, S backs up, A/D strafe, release to hover; body leans into flight with thruster particles.

## 0.1.37
- Scanner HUD rebuilt to the Stark Industries visor layout: J.A.R.V.I.S. panel with arc reactor icon and live log, compass with mode pill, world info (dimension, time, weather, coordinates), suit diagnostics with real armor durability, circular radar with legend, terrain scan strip, environmental readout, big pulsing arc reactor with segmented energy bars and ALT/SPD/INTEGRITY/FLIGHT TIME, target lock, weapon systems (Marvel weapons and the Arsenal addon when installed), scanner counts.
- Everything is drawn per panel, scales with the window and GUI scale, keeps the middle of the view and the vanilla hotbar/health/hunger clear.
- Config: per-panel x/y/scale/alpha, module toggles, helmet border on/off + colour, colours for combat, space and underwater.
- Smooth bars, mode colour/label transitions, panels slide in during the helmet start-up, animated warnings.

## 0.1.38
- Hides the Marvel mod's own helmet HUD while the Stark visor HUD is on (config hideMarvelHud).
- Visor border no longer draws over the hotbar, health, hunger and XP bar.
- Flight lean now recognises Marvel's own flying flag so the tilt actually shows; softer lean.
- 3D terrain scan no longer goes blank when flying high.

## 0.1.39
- Marvel repulsor blasts get a visible glowing core and trail (the model is tiny and not drawn near you).

## 0.1.40
- Hides Marvel Legacy's power/key list while the Stark HUD is on.

## 0.1.41
- Flight lean now hooks the player renderer's body rotation (like Create Lanterns) instead of a render event.
- HUD errors are shown on screen and the HUD keeps trying, instead of switching itself off silently.

## 0.1.42
- FIXED: the Stark HUD crashed every frame (typing-effect text index went negative), so it never showed. Clamped.
- Each HUD panel is now isolated: one failing panel no longer removes the rest, and the error is shown in red.
- Fixed a crash in the HUD's error cleanup.

## 0.1.43
- HUD restyle: see-through holographic panels, lighter helmet border, suit energy + small arc reactor moved into diagnostics, slim telemetry strip, new pitch ladder + roll arc, rotating lock ring.
- Collision warning: blocks you are about to hit are outlined (cyan, amber, red) with a COLLISION warning.
- Flight: banking roll into turns, arms/legs/head streamlined while leaning.

## 0.1.44
- Flight: Marvel's own body tilt is cancelled while ours is active (fixes the body pointing down when climbing); jump/sneak climb and dive at full flight speed with smoother acceleration.
- Suit abilities wheel (hold Z) replaces Marvel Legacy's per-ability keys while an Iron Man helmet is worn (config suitKeysToWheel).

## 0.1.45
- The suit abilities wheel (Z) only opens when Advanced Arsenal is not installed; with it, those abilities are on the Arsenal weapon wheel.

## 0.1.46
- Flight now uses an aircraft-style model like Create Lanterns' ring: W is throttle with momentum, heading turns towards your view, diving builds speed, S brakes, release W to hover; jump/sneak are vertical thrusters.

## 0.1.47
- Flight rebuilt as its own subsystem that reproduces the Create: Lanterns flight model: thrust that fades toward the gear's speed limit (sprint boosts), coasting, S to brake, hold S to halt to a hover, A/D strafe slowly and steer at cruising speed, velocity bends toward your view at a limited rate, jump/sneak climb gently.
- Speed gears: double tap W to shift up, tap S to shift down (config flightGears, in blocks per second). Also configurable: flightAcceleration, flightBraking, flightTurnRate, flightBank, flightLeanSmoothing.
- Body pose follows real velocity: climbing leans you head-up, diving head-down; banking follows turn rate. Marvel's own flight movement (jump/sneak thrust) and body tilt are neutralised while this is active.

## 0.1.48
- Flight: body is no longer culled at high thruster gears.

## 0.1.49
- HUD: smooth Rajdhani typeface instead of the pixel font, glowing cut-corner vector panels, thin visor rim instead of the blocky helmet bars, and the terrain scan is now a glowing 3D wireframe mesh.

## 0.1.50
- Suit diagnostics: the stick figure is replaced by a plated Iron Man silhouette, each part glowing in its own integrity colour.

## 0.1.51
- HUD rebuilt on the Stark HUD texture pack: helmet corner frames, 9-slice panels, animated arc reactor, segmented energy bars, suit silhouette with per-part tint, radar base/sweep/blips, flight roll ring, horizon and pitch ticks, compass ticks and marker, lock-on ring, target brackets, waypoint markers, warning stripes and icons. Mode tints follow the pack manifest; textures are filtered linearly. All readings stay live text.

## 0.1.52
- Texture pack V6 replaces the previous art (same filenames and sizes, nothing duplicated).
- Suit diagnostics: silhouette enlarged to 96x144 with five tinted regions; panel redesigned around it. Radar moved to the right column.
- Every weapon/ability/suit power maps to its own icon (arc cannon, volley, plasma, shockwave, shield, overdrive, dash, hover, repulsor, unibeam, photon, free hand...).
- Text: HUD fonts now fall back to the vanilla font for glyphs Rajdhani lacks (fixes empty squares).
- Performance: compass ticks, energy segments and radar blips are drawn in one batch per texture instead of one draw call each; HUD text components are cached.
- First-person thruster flame particles no longer spawn (they filled the view); still shown in third person.
- Panels: thinner frame (12 unit corners), lighter backing and less glow.

## 0.1.53
- First person: Marvel's blocky orange suit flame particles within 6 blocks are dropped (that was the flame in front of the view).
- Flight gauges: pitch ticks only at +/-20 and +/-30, reticle fainter, so the middle stays clear.

## 0.1.54
- Flight body lean now measures velocity against the way the body faces, so moving backwards or sideways-back leans head-first the way you travel instead of lying face-down facing the wrong way.

## 0.1.55
- New config flightVerticalSpeed (default 3.0): faster climbing and descending with Space/Shift, also stronger climb while moving.

## 0.1.56
- Join protection (server side, config joinProtection / joinProtectionSeconds): a player who joins, respawns or changes dimension cannot be hurt until they first move sideways, turn the camera or attack (or after 90 s). Void and /kill still work.

## 0.1.57
- Lag protection (config lagProtection): after a server tick over 0.5 s everyone is safe from damage for 5 seconds; a player with ping over 1.5 s is safe while it lasts.

## 0.1.58
- Lag protection lasts 15 s after a stall over 5 s (5 s after a stall over 0.5 s).

## 0.1.59
- Join protection now ignores up to 2 blocks of movement and camera turns (login input); attacking still ends it, and the 90 s limit still applies.

## 0.1.60
- Lag protection also covers sustained low server speed: if the server averages worse than 10 ticks per second over about 2 s, everyone stays safe from damage until it recovers (plus 1 s).

## 0.1.61
- Each player's own client now reports its frame rate when it stays under 15 fps for 2 s (at most once a second). The server holds off damage for that player for 2 s after each report, capped at 30 reports a minute.
- New network message: ClientLagPayload (client to server). Clients without this version send nothing and get no protection from it.

## 0.1.62
- Stellar Gauntlet compatibility: logs every change to the world's stone "found" record with the cause, what the stone loot filter receives and returns, and where dropped stones go (lines start with "[USN StoneWatch]").
- If another mod removes the Cosmic Herald's stone from its drops after the stone was already counted, the stone is dropped anyway (unless a nearby player already has it). Never creates a duplicate.

## 0.1.63
- Fix: Just Enough Stuff rolls every loot table when a player joins (for its JEI loot pages). Those preview rolls went through Stellar Gauntlet's stone filter and marked all six stones found before anyone played, so no stone could ever drop. Preview rolls no longer mark stones; real finds are unchanged.
- New operator command /usnstones status (shows which stones are marked found) and /usnstones reset (clears the record, e.g. on a server already affected).

## 0.1.64
- Fix: using Stellar Gauntlet's Spiritual Passage (Spectral effect) kicked the player with "Internal server error". Stellar Gauntlet stores the effect with its own holder type, which cannot be saved; Relics saves effects on every change. USN now saves such effects through the registry's own entry. Also fixes the same failure when a player with the effect is saved.
