# The Energy Games (port of energy_games.sk)

The Culling Games with gem energy as the points. Kill for energy, spend Energy Bottles on Player Trackers and Rule Requests, and the last participant standing wins the Prismatic Edge. The module is `/eg` (alias `/energygames`) with admin permission `soulbound.eg.admin`. It's configured under `events.energy-games` in config.yml, with every key commented. The game is saved in `energy-games.yml`, and every request, decision, purchase and elimination is logged in `energy-games.log`.

**Defaults I chose** (you didn't answer questions 3–6, so these are my proposed defaults):
- The Heretic's Games and the Finale refuse to start while Energy Games runs, and the other way round. There's no Dragon Games check, because Dragon Games doesn't exist in the Java code.
- `no-gems` and `ban-gem` use the existing gem disable, so they cover standard gems only. Mythic powers are unaffected.
- Combat logging uses the combat rule's tag **and** the game's own 15-second "hit by a player" window. That way it still works with `rules.combat` off.
- Under double energy at max energy, each point that doesn't fit becomes an Energy Bottle.

**Where the code lives:** `dev.soulbound.EnergyGames`, `EnergyMath` and `EnergyCommand`, in the flat package like `HereticGames` and `GamesMath`. A `dev.soulbound.events` sub-package would have meant making dozens of package-private methods public.

## What it does

### Joining and one life
- **Starting:** `/eg start` makes every online player in survival or adventure a participant. It needs `min-players` (2).
  - Someone new to this game who joins while it runs becomes a participant too (`late-joiners`), as in the skript.
  - It refuses while the Heretic's Games or the Finale runs.
  - It refuses while a Prismatic Edge exists (in an online inventory, an ender chest, or on the ground), or if an earlier Energy Games already gave one out. `/eg start force` overrides. Offline inventories and chests can't be checked.
- **Teams:**
  - Participants go on the team `sg_eg_participant` (aqua name in tab, above their head, and as their glow colour). The eliminated go on `sg_eg_eliminated` (red).
  - Invisible teammates stay hidden from each other, and friendly fire is on.
  - A player marked by the Gold Gem keeps the mark's red. The Gold Gem now returns them to the Energy Games team when the mark ends.
  - Any team a player had before the game is restored at the end.
- **One life:**
  - Any death of a participant eliminates them, whatever the cause. Deaths inside a Pantheon event are the exception; they're the event's own.
  - The broadcast is "ᴀ ᴘʟᴀʏᴇʀ ʜᴀꜱ ʙᴇᴇɴ ᴇʟɪᴍɪɴᴀᴛᴇᴅ (N ʀᴇᴍᴀɪɴ)". The vanilla death message would name them, so it's hidden (`hide-death-messages`).
- **Combat log:** logging out while tagged eliminates you. A server stop never counts.
- **Separate worlds:** nothing passes between participants and the eliminated, in either direction:
  - melee, projectiles (arrows pass through), knockback and fishing rods;
  - splash and lingering potions, TNT, end crystals and fangs;
  - tamed animals (pets won't target the other side and can't hurt or be hurt by it);
  - fire and lava a player in the game placed. Fire spread and lava flow inherit the placer, remembered for 5 minutes;
  - every gem and mythic ability. Abilities simply skip the other side (the full list is under "Files changed").
- **Buffs don't cross either:** the trust list never counts someone from the other world.
- **Inside each group:** the eliminated fight each other normally, and so do participants.

### Energy Bottles and the Energy Merchant
- **`/eg trade`:** participants only, 30-second cooldown. A toolsmith villager, level 5, named "ᴇɴᴇʀɢʏ ᴍᴇʀᴄʜᴀɴᴛ" in gold, appears 1.2 blocks in front of you, gets the skript's nudge forward, and opens its trades.
- **The villager itself:**
  - It's invulnerable, silent, can't be pushed and has no AI.
  - Nobody else can open or touch it.
  - It's never saved to disk, so a crash can't leave it behind.
  - It disappears when you close the menu (bottles left in its slots come back), or after 60 s.
- **Trades:** Player Tracker for 3 bottles, Rule Request for 2, set in `costs`.
  - The payment is taken by hand from the two trade slots and then your inventory. Any Energy Bottle counts, old or new, because vanilla trading would reject older bottles without the item model.
  - Vanilla trading with it is cancelled.

### The Player Tracker
- **Right-click:** a menu of heads of the **other living participants online**. You're never in it, and neither are the eliminated. An invisible player shows as a faceless head with a scrambled name.
- **Picking someone:**
  - The compass points at them for 60 minutes (`tracker-minutes`), updated every 10 ticks, and gets a glint.
  - Your boss bar shows "ᴛʀᴀᴄᴋɪɴɢ <name> mm:ss".
  - The target's boss bar shows "ʏᴏᴜ ᴀʀᴇ ʙᴇɪɴɢ ᴛʀᴀᴄᴋᴇᴅ mm:ss", never who.
- **Time:** it counts only while both players are online, so a target who logs out pauses it.
- **Endings:**
  - When time runs out, the compass is used up.
  - When the target is eliminated, the tracker ends and the compass is used up. This was my choice; say if you'd rather it came back.
  - When the game ends, every tracker is removed.
- One tracker at a time per player.
- One task drives the whole game, so nothing runs per player.

### Rule Requests
- **Writing:** right-click the paper, then type the rule in chat (60 s; "cancel" gives up). The line never shows in public chat.
- **Submitting:** the paper is used up and the text is logged. Every online admin gets "Rule request #id from name: text" with three buttons:
  - **[APPROVE]**;
  - **[DENY]**: gives the paper back, now or on the player's next join;
  - **[AS PRESET]**: puts `/eg rule approve <id> ` in the chat box so a preset can be added.
- **Approved rules:** the title "ɴᴇᴡ ʀᴜʟᴇ" and the rule in chat, gold, for everyone. `/eg rules` lists every rule added this game, plus the presets running now.
- One request waiting per player.

### Preset rules (`/eg rule add <preset> [minutes]`, `/eg rule end <preset>`, or attached to an approval)
| Preset | Effect | Default |
|---|---|---|
| glowing | Every participant glows. It's a short, refreshed Glowing effect like the mythic glow: nobody's glow is ever turned off, so it just runs out, and mythic glow, Gold Gem marks and spectral arrows stay right. | 10 min |
| double-energy | A participant's kill gives twice `energy.kill-gain`. | 15 min |
| free-tracker | Trackers cost nothing. | 10 min |
| reveal-leader | The participant online with the most energy has their name (scrambled if invisible) and coordinates broadcast every 5 minutes. | 30 min |
| truce | No participant-vs-participant damage. | 5 min |
| no-gems | Participants' standard gem powers are off (the existing gem disable). | 5 min |
| ban-gem <gem> | That standard gem's powers are off for participants. | 15 min |
| bloodthirst | A participant's kill heals them to full. | 15 min |

- Each preset has its own boss bar while it runs.
- Starting one that's already running gives it the new duration.

### The winner
- **How the game ends:**
  - When one participant is left, they win automatically.
  - `/eg end`: the living participant with the most energy wins. Ties go to the most participant kills, then a coin flip. Energy is their standard gem's, wherever it sits; offline participants count with their last-known energy.
  - `/eg end none` ends the game with no winner.
- **The win:**
  - A gold-and-cyan burst.
  - Everyone gets the title "<name> ᴡɪɴꜱ ᴛʜᴇ ᴇɴᴇʀɢʏ ɢᴀᴍᴇꜱ", scrambled if the winner is invisible.
  - The winner gets the Prismatic Edge from `PrismaticEdge.createEdge()`. If they're offline, it waits for their next join.
- **Season points** through the Pantheon link, track `energy-games`: `points.win` (10) for the winner, and `points.per-kill` (1) per participant kill for everyone.
- **Afterwards:** team colours (both teams unregistered), trackers, Rule Requests, rule effects, boss bars and merchants all go. Game items from a game that's over are taken away when seen.
- **Kill points:** `isInSoulboundEvent` stays false, so Pantheon kill points count as normal. Set `kill-points: false` and it returns true for everyone in the game.

### Commands
`/eg trade | rules` (everyone) · `/eg start [force] | end [none] | status | rule add|end|approve|deny | give tracker|rule <player> | eliminate <player> | revive <player>` (admin). Tab completion hides the admin parts from players.

### Skript bugs fixed
- **One broadcast:** "begins!" and "has ended" were broadcast, and variables deleted, once per online player. Now each happens once.
- **No per-tick loops:** there are no `while` loops per player per tick, just one 10-tick task while a game runs and none otherwise.
- **No name parsing:** tracker targets are kept by UUID, not by names parsed from strings.
- **The merchant** no longer dies mid-trade (`kill last spawned entity` after 8 s). It also could kill the wrong entity, and the next restart could leave it behind.
- **Glowing** is no longer forced off for everyone at the end.
- **Double-Energy** only ever showed a timer. Now it actually doubles the energy.
- **The tracker:**
  - It could list yourself and eliminated players.
  - The action bar went to everyone once per player each tick.
  - "remove compass" took every compass you had.
- **The rule request paper** did nothing. It now runs the whole request flow.
- **The rule paper's name:** "ʀᴇǫᴜᴇsᴛ" used a plain "s"; it's now the small-caps "ꜱ" like everything else.

## Files changed

### Soulbound Gems
| File | Why |
|---|---|
| `EnergyGames.java` (new) | The module: state, joining and elimination, teams, the separate-worlds listeners, merchant, tracker, rule requests, presets, boss bars, winner, save/load, log. |
| `EnergyMath.java` (new) | The rules without a server, for the tests: groups, elimination, combat log, winner, tracker targets and time, energy gain, presets and timers, rule book. |
| `EnergyCommand.java` (new) | `/eg` and its tab completion. |
| `SoulboundGemsPlugin.java` | Creates, starts and shuts down the module. Adds `apart(a, b)` (the one check every ability uses) and `inCombat(p)`. `isInSoulboundEvent` is true for players in the game only when `kill-points: false`; its signature is unchanged for Pantheon. |
| `CombatRules.java` | `tagged(p)`, so the combat log can read the tag before `onQuit` clears it. |
| `GemListener.java` | **Trust and kills:** `isTrusted` is false across the two worlds (its signature is unchanged for Pantheon). Kill gain goes through double-energy; the message shows the real numbers, so with the defaults it's identical to before. **Gem disable:** `isGemDisabled` also covers no-gems and ban-gem, and the HUD shows their time. **Hit effects:** `onHit` (daggers, Phasing, Flamestrike, procs) ignores cancellation, so it now skips a blocked hit. **Targeting:** every ability target search skips the other world: Nullify, Fireball blast, Flame ring, Item Lock, look-targeted and nearest-player picks, Breezy Bash, Puff dash, Astral Void, heart lock, Circle of Life steal, the area hit, Siphon, Life's regen to nearby players, the proximity hint, and Unbounded. |
| `MythicListener.java` | Bloodsaws, the Heretic's touch hits, Bloodlinking and the spore bleed skip the other world. |
| `AuratusGem.java`, `RevenantMace.java` | `isEnemy` is false for the other world (all their area hits, pulls and finishers). The Auratus chains can't hook it. |
| `FluxPower.java` | Ground, the beam and Shocking Chance skip the other world. |
| `AstralSpectate.java` | Projection tags skip the other world. |
| `TemporalFlow.java`, `TemporalDomain.java` | Dilation doesn't slow the other world, and the Domain doesn't pull it in. |
| `RelayRift.java` | Nobody from the other world follows through a rift. |
| `RelayGem.java` | Its "same team means your side" check ignores the Energy Games teams, because every participant is on one and they fight. |
| `GoldGem.java` | Marks and Snap skip the other world. Adds `marked`, `returnTeamOf` and `returnTeam`, so a marked player goes back to the game's team. |
| `BountyHunt.java` | No hunt across the two worlds. |
| `PrismaticEdge.java` | Dismantle and Cleave skip the other world. A parry never triggers on a blocked hit. |
| `HereticGames.java`, `Finale.java` | Refuse to start while Energy Games runs. |
| `config.yml` | `events.energy-games` (all settings and every message) and `sounds.energy-games` (9 sounds, none shared with a gem or on the banned list). |
| `plugin.yml` | `/eg` (alias `energygames`) and `soulbound.eg.admin` (op). |
| `EnergyGamesTest.java` (new) | 23 tests (below). |
| `energy-games-plugin/` (deleted) | The standalone port from earlier, superseded by this module. |

### Pantheon 2.3.0
**No changes.** `awardEventPoints(UUID, track, points)` takes any track name (it cleans the name and keeps a separate tally per track), so `energy-games` works as is. `isInSoulboundEvent` and `listener().isTrusted` keep their signatures, so Pantheon's reflection still finds them.

## Build and tests
- **Soulbound Gems:** `mvn package` against paper-api 1.21.11-R0.1-SNAPSHOT: **371 tests, 0 failures.** That's the 348 from before plus 23 new.
- **Pantheon 2.3.0:** `mvn package` against paper-api 1.21.11: **25 tests, 0 failures** (unchanged source).

### Tested (unit tests, in the suite's existing style: pure logic plus checks on the source and config)
- **Elimination:**
  - every `DamageCause` eliminates a participant;
  - never someone already out, or a death in a Pantheon event;
  - the death handler filters on no cause;
  - the death message is hidden;
  - the broadcast never names anyone.
- **Combat log:** the truth table; it runs before CombatRules clears the tag; a server stop isn't one.
- **The two worlds:**
  - the truth table, both directions;
  - the listeners for melee and sourced damage, projectiles, rods, knockback, potions, clouds, pets, and placed fire and lava;
  - GemListener's and the Prismatic Edge's hit effects skip blocked hits;
  - a gem ability (the heart lock), an area ability (the Fireball blast), the Auratus, the Revenant, Gold marks, Snap, bounties and Unbounded;
  - a scan of **every** ability target search in GemListener, MythicListener, Auratus, Revenant, RelayRift, Prismatic Edge, Flux, TemporalDomain and TemporalFlow;
  - Relay's team check and invisible teammates.
- **Merchant costs:** the costs, free-tracker, bottles counted by kind, vanilla trading cancelled, the villager's settings, it leaves on close, and nobody else can use it.
- **Tracker:** targets (only other living participants online), the countdown and the pause, the three ways it ends, one task, faceless invisible heads, and the target never told who.
- **Rule requests:** approve, deny, decided once, a denied rule never added, the refund (now or on join), the paper used up, clickable for admins, the log, cleaning and "cancel".
- **Presets:**
  - every preset parses and has a duration;
  - expiry and restarting;
  - double-energy really doubles (and overflows into bottles);
  - glowing never turns anyone's glow off;
  - free-tracker, truce, no-gems, ban-gem and bloodthirst are wired in;
  - reveal-leader picks the leader;
  - each has a boss bar.
- **Winner:** last one standing; most energy; ties by kills; a true tie can go either way; the Edge made the normal way; points; the clean-up on end and on disable; one "begins"; the start refusals.
- **Restart resume:** every key saved is loaded back, and the task and teams come back on enable.

### Not tested (can't be done here)
- **Nothing ran on a real server.** Running one here means accepting Minecraft's EULA for you, so I didn't. Untested live behaviour includes:
  - that the events actually cancel what they should;
  - how the boss bars, titles, burst and villager look and behave;
  - the merchant's result-slot handling with real clicks;
  - chat capture;
  - tab and glow colours alongside a live Gold Gem mark;
  - an actual restart in the middle of a game.
- **Not every ability is covered.** Abilities that never fire a damage event and aren't on the list above could still reach across: anything added later, or something I missed. The scan test catches target searches, but not abilities that are handed a target some other way.
- **Some fire still gets through.** Fire from a block nobody in the game placed (natural lava, a pre-existing fire) hurts everyone as normal. Burn time already ticking when someone steps out of placed lava isn't traced back to whoever placed it.
- **The Pantheon link** wasn't exercised: no Pantheon plugin was running, so the points calls weren't seen landing.

## In-game test plan
1. `/eg start` with 3 players: all light blue. Die to a zombie: you're eliminated, red, with an anonymous broadcast.
2. As the eliminated player, hit a participant and use a gem ability on them: nothing happens. They can't hurt you either. Two eliminated players can fight.
3. `/bliss withdraw` 3 times, then `/eg trade`, buy a tracker and track someone. They see "being tracked" with a timer, not your name.
4. Buy a Rule Request and type a rule. Admins get APPROVE/DENY; approve it and everyone sees the new rule. Deny another and the paper comes back.
5. `/eg rule add double-energy 10`: a kill gives +2. `/eg rule add glowing 5`: everyone glows, and mythic glow is still right afterwards.
6. Kill until one participant is left: they win the Prismatic Edge automatically.
7. Restart mid-game: everything resumes. Also check `/eg status`, and that boss bars and tracker time carry on where they were.
