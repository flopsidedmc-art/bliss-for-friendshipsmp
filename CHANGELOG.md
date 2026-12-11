# Blur capped at 6, spam clicks fixed, fireballs respect keep-out areas

## What changed

### 1. Blur: at most 6 replicas a hit
- `speed.blur.max-replicas` now defaults to **6**, so hits bring 1, 2, 3, 4, 5, 6 replicas, then 6 a hit from then on.
- **Migration 32:** a config still on the old `max-replicas: 0` (no cap) becomes 6. Any other value is left alone.
- **No pile-up:** with `replica-gap-ticks: 2`, six replicas strike from +1 to +11 ticks after your hit. A full-charge sword swing comes at about 12.5 ticks, and even the earliest swing that counts (90% charge) comes at about 11, so a hit's replicas are done before your next counted hit. Tested.
- `replica-damage` stays at 0.5.

### 2. Blur: the spam-click exploit is closed
- **The problem:** replicas strike every 2 ticks, so the last hit on the target was nearly always a replica's. Any swing, even a half-charged spam click, had the replica's immunity frames cleared, so it always landed and counted as a combo hit. Spam-clicking pushed the replica count up far faster than full swings could.
- **The fix:**
  - Right before each attack (Paper's `PrePlayerAttackEntityEvent`), the plugin reads the swing's charge (`getAttackCooldown()`) before the attack resets it. A swing at **0.9 or more** is a full-charge swing, and the plugin remembers it for that tick.
  - **Only a full-charge swing has a replica's frames cleared.** A weaker swing lands or not as vanilla decides.
  - **Only a full-charge hit counts:** it adds a hit and brings replicas. Its sweep counts as that same swing, and each swing counts once.
  - A weaker hit that lands still does its own damage and keeps the combo alive (it resets the 3 s pause timer), but adds no hit and no replicas.
  - **Starting Blur also needs a full-charge hit.** A weak hit while armed doesn't start it, and you stay armed.

### 3. Fireballs no longer break or burn keep-out areas
- **The problem:** the Fireball's explosion (`FirePower.onImpact`, `createExplosion(..., set-fire, break-blocks, owner)`) had no protection check.
- **The fix:** while a Fireball's blast is resolving (`blast != null`):
  - `EntityExplodeEvent` (owner online) and `BlockExplodeEvent` (no owner) remove from the block list every block that `EdgeBreak.cut` refuses (`NEVER`):
    - keep-out areas (`land.protected`, spawn, arenas, capture points, the Rift, the finale);
    - land a gem changed for a while;
    - the repair Pedestal and Halo reliquaries;
    - unbreakable blocks.
  - `BlockIgniteEvent` is cancelled when the fire spot, or the block under it, is off limits. No fire is set in a keep-out area.
- **Shared rule:** `EdgeBreak.offLimits(plugin, block)` is now the one rule for both the Edge's slash and drill and the Fireball.
- **Meteors** (`break-blocks false`) are unchanged.

### Packaging
- `built-plugin/soulbound-gems-1.3.0-temporal.jar` was the Nov 19 build (no `SpeedPower`, no Blur config). It's now replaced by the jar built from this source. The old one is gone, since it's the same file name.

### Simulator
The simulator (https://claude.ai/artifact/RaH1n9UbEQxpdRwgPWVfaV) is updated:
- `max-replicas` defaults to 6;
- only full-charge swings count or clear frames;
- there's a new "Spam click" auto-swing mode.

## Files
- `SpeedPower.java`:
  - `onBlurSwing` records full-charge swings and clears a replica's frames only for them.
  - `onBlurHit` counts only full-charge hits, once per swing, and uses the cap default of 6.
  - New `fullSwing` map, cleared on quit; `Chain` has a `countedTick`.
- `SpeedMath.java`: new `FULL_CHARGE`, `fullCharge`, `clearReplicaFrames`, `countedSwing`, `streamEnd`.
- `FirePower.java`: new `onFireballBlocks`, `onFireballBlocksNoOwner` and `onFireballFire`.
- `EdgeBreak.java`: new `offLimits()`, which `cut()` now uses.
- `SoulboundGemsPlugin.java`: migration 32.
- `config.yml`: `max-replicas: 6`, and the Blur comment notes that only full-charge hits count.
- `built-plugin/soulbound-gems-1.3.0-temporal.jar`: the new build.
- Tests:
  - `SpeedTest`: new `sixReplicasEndBeforeYourNextFullSwing` and `spamClicksDuringAStreamAddNothing`, both run tick by tick against vanilla's frame rules through `SpeedMath`. The strings in the earlier Blur tests are updated.
  - `FireballKeepOutTest` (new).
  - `DamageParityTest`: version 32.

## Tested
- `mvn -B -o clean package`: **461 tests, 0 failures.**
- The tick-by-tick tests check that:
  - 10 full-charge sword hits bring 1+2+3+4+5+6×5 replicas, every hit lands its full 7, and no replicas are still waiting at any swing;
  - 5 spam clicks during a stream add no hits and no replicas;
  - the next full-charge swing still lands in full.
- The keep-out test checks that a 7×7 blast next to a protected box breaks nothing inside it, that unbreakable blocks stay, and that fire spots inside it are off limits.

## Not tested
- Nothing in game.
- That `getAttackCooldown()` in `PrePlayerAttackEntityEvent` reads the charge before the attack resets it. That's where Paper fires the event, but I haven't seen it in game.
- That explosion fire goes through `BlockIgniteEvent`. The block-list filter already stops fire where blocks aren't broken; the ignite check is a second guard.

## In-game test plan
1. **Cap:** arm Blur and land 8 full-charge sword hits. You see 1, 2, 3, 4, 5, 6, 6, 6 replicas, and the stream ends before each of your swings.
2. **Spam:** arm Blur, land one full hit, then spam-click. No extra replicas, and the hit count doesn't climb. Wait for full charge and swing: it lands in full and brings the next batch.
3. **Weak start:** arm Blur and hit at low charge. Blur doesn't start and you stay armed.
4. **Fireball in a keep-out area:** `/bliss landprotect` an area, then fire a full Fireball into it. No blocks broken and no fire inside, and the blast still breaks blocks outside the edge.
5. **Old config:** on a server with `max-replicas: 0`, after a restart it reads 6.

# Blur: replicas go one after another

## What changed
- **Sequential replicas.** Each hit's replicas strike one after another, starting the tick after your hit, 2 ticks (0.1 s) apart. Hit 3's replicas strike at +1, +3 and +5 ticks.
  - Setting: `speed.blur.replica-gap-ticks` (2).
  - Each replica appears and strikes in the same tick, with its own yellow bolt to you.
  - Each does half your hit's damage with knockback, and always lands, because it clears the frames of the hit before it.
- **Your hits always land in full:**
  - A replica leaves its own immunity frames on the target.
  - Right before your swing at your Blur target lands, frames left by a replica are cleared (Paper's `PrePlayerAttackEntityEvent`).
  - Only a replica's frames are cleared. Frames from your own previous hit work as normal, so spam-clicking gains nothing.
- **Long combos:** from about hit 7 on, a hit's replicas take longer than one sword swing, so the next hit's replicas line up behind them and the stream keeps going.
  - Hit back: Blur ends and the replicas still to come are dropped.
  - The 3 s pause only starts counting once none are left to come.
- **Thunder:** `victim` gives one bolt on the target with each hit's first replica; `replicas` gives one on every replica.
- **The simulator is updated to match** (https://claude.ai/artifact/RaH1n9UbEQxpdRwgPWVfaV), with a `replica-gap-ticks` slider. With 5 diamond-sword hits at full charge you deal 35 and the 15 replicas deal 52.5, before armour, and none of your hits is cut.

## Files
- `SpeedPower.java`:
  - `Chain` has a line of replicas waiting to strike, a tick counter, and a flag for whether the last hit on the target was a replica's.
  - `onBlurHit` puts each hit's replicas in that line.
  - `blurTick` runs every tick and sends the next replica when its turn comes.
  - New `replica()` (one replica) and `onBlurSwing` (clears a replica's frames before your own attack); `thunder()` takes one replica.
- `config.yml`: new `speed.blur.replica-gap-ticks`, and the Blur comment rewritten.
- `SpeedTest.java`: the Blur sequence and thunder tests rewritten for this.

## Tested
- `mvn -B -o clean package`: 457 tests, 0 failures.

## Not tested
- Nothing in game.
- `PrePlayerAttackEntityEvent` fires before Paper's frame check. That's how Paper runs an attack, but I haven't seen it in game.

## In-game test plan
1. **In turn:** arm Blur and hit 3 times with a sword. On the third hit, three replicas strike one after another, quickly (0.1 s apart).
2. **Your hits:** at full charge, every one of your hits does its full damage.
3. **Spacing:** set `replica-gap-ticks: 5` and restart. The replicas are clearly one at a time.
4. **Hit back mid-stream:** "Blur was broken by …", and no more replicas come.

# Blur: replicas strike together with your swing

## What changed
- **Back to option 1:** the waiting-their-turn queue from the last build is removed.
- **How a hit plays out now:**
  - Each hit (sweeps count) brings its replicas, 1, then 2, then 3 and so on, on the very next tick (1/20 s). By then your hit has landed.
  - The replicas all appear and strike the moment they're there.
  - Each hit for half the damage of your hit, with knockback.
  - Each replica clears the immunity frames left by the hit before it, so every one of them lands.
  - The last one's frames stay on the target. Those frames block hits for 10 ticks, and a full-charge sword swing comes 12.5 ticks after your last one, so **your next hit always lands in full**. You and the replicas never eat into each other's damage.
- **Thunder:** one bolt per hit, on the target (`thunder: victim`), or one on every replica (`thunder: replicas`).
- **Still the same:**
  - Being hit back ends Blur at once.
  - A 3 s pause without hitting ends it.
  - The cooldown starts when Blur ends.
- **Removed:** `speed.blur.idle-ticks`.
- **The simulator is updated to match** (https://claude.ai/artifact/RaH1n9UbEQxpdRwgPWVfaV). With a diamond sword at full charge, 5 hits deal 35 from you and 52.5 from 15 replicas, before armour.

## Config migration (balance version 31)
`speed.blur.idle-ticks` is removed from existing configs on the next start.

## Files
- `SpeedPower.java`:
  - `Chain` no longer has a queue.
  - `onBlurHit` calls `strike()`, which strikes all of that hit's replicas on the next tick.
  - `blurTick` is back to the end checks only, every 5 ticks.
  - `thunder()` is back to once per hit.
- `SpeedMath.java`: `framesOver`, `chargeTicksLeft` and `replicaTurn` removed.
- `SoulboundGemsPlugin.java`: migration 31.
- `config.yml`: Blur comment, and `idle-ticks` removed.
- Tests: `SpeedTest` (the Blur sequence and thunder tests rewritten for this; the turn test removed) and `DamageParityTest` (version 31).

## Tested
- `mvn -B -o clean package`: 457 tests, 0 failures.

## Not tested
- Nothing in game.
- Several replicas' knockback in one tick: vanilla halves the target's speed before each push, so 3 or more replicas push about twice as far as one hit. I haven't seen whether that pushes the target out of reach in a real fight.

## In-game test plan
1. **With your swing:** arm Blur and hit with a sword at full charge. The replicas appear and hit about at the same moment as your hit: 1, then 2, then 3.
2. **Your hits stay full:** at full charge, every one of your hits deals its full damage.
3. **Hit back:** "Blur was broken by …", and the cooldown starts.

# Blur: replicas wait their turn between your swings

## What changed
- **Replicas never cut into your own hits now.** A queued replica only goes when both of these are true:
  1. the target's immunity frames are over;
  2. the frames this replica leaves (10 ticks) will be over before your swing is fully charged again.
- **If you've stopped swinging,** sitting at full charge for `idle-ticks` (4 ticks, 0.2 s), you're not about to hit, so replicas go one after another, about every half second.
- **What that means by weapon:**
  - **Sword (0.625 s swing):** a replica's 10 ticks of frames never fit between your full-charge swings. So while you keep swinging, replicas hold back and pile up in the queue. They come out as soon as you pause.
  - **Axe (1 s swing):** about one replica fits between each pair of swings.
  - **Swinging early** (before full charge) doesn't hold the replicas back any longer. They go by the charge timer.
- **Still the same:** sweeps count, replicas appear and strike in the same tick, half damage, knockback, frames, thunder, ending when you're hit back (the queue is dropped), and the pause timer only starting once the queue is empty.
- **The catch:** if a replica goes during your pause and you start swinging again straight away, that first swing can still land inside the replica's frames. The plugin can't know you're about to swing after you've stopped.
- **New setting:** `speed.blur.idle-ticks` (4).
- **The simulator is updated to match** (https://claude.ai/artifact/RaH1n9UbEQxpdRwgPWVfaV). Its auto-swing now has modes: 3 hits then a pause, every full charge, once a second, or off.

## Files
- `SpeedPower.java`: `blurTick` reads your swing charge (`getAttackCooldown`, `getCooldownPeriod`) and tracks how long you've sat at full charge. `Chain` gets an `idle` counter.
- `SpeedMath.java`: new `chargeTicksLeft` and `replicaTurn`.
- `config.yml`: new `speed.blur.idle-ticks`, and the Blur comment rewritten.
- `SpeedTest.java`: new `replicasWaitTheirTurnBetweenYourSwings` test, and the tick test updated.

## Tested
- `mvn -B -o clean package`: 458 tests, 0 failures.
- In the simulator's default run, 3 sword hits queue 6 replicas and none land while you swing. 4 come out in the 2.5 s pause, one every half second.

## Not tested
- Nothing in game.
- `getCooldownPeriod` comes from your held item's attack speed, so a weapon switch mid-combo changes the timing. I haven't checked how that feels.

## In-game test plan
1. **Sword spam:** arm Blur and keep swinging at full charge. No replicas appear while you swing, and every hit does full damage. Stop: replicas start appearing about every half second.
2. **Axe:** swing at full charge. About one replica lands between each pair of swings, and your axe hits do full damage.
3. **Hit back while replicas are queued:** "Blur was broken by …", and no more replicas come.

# Blur: sweeps count; replicas come one at a time as the frames end

## What changed
- **Sweep hits count.** A sweep from your sword that catches the Blur target counts as a hit on it: it adds that hit's replicas, half of the sweep's damage each. A sweep can also be the hit that starts Blur.
- **Replicas come one at a time:**
  - A hit no longer brings its replicas all at once 2 ticks later. It adds them to a queue.
  - Every tick, once the target's invulnerability frames are over, the next replica appears and **strikes in the same tick it appears**. Its own frames then hold off the next replica.
  - With the usual frames, that is one replica about every half second (10 ticks).
  - Each replica:
    - stands at its place in the ring for the hit that brought it (2 blocks out, your side kept clear, the ring worked out where the target is at that moment);
    - gets its own yellow bolt to you;
    - does half the damage of the hit that brought it, with that hit's knockback and frames;
    - brings its own thunderbolt (on the target with `thunder: victim`, on the replica with `thunder: replicas`).
- **Your hits and the replicas share the target's frames,** as two players hitting one target would. A replica goes as soon as the frames end, so a hit from you that lands just after it only deals what it does above the replica's damage.
- **The queue and what ends Blur:**
  - **Hit back:** Blur ends at once and any replicas still in the queue are dropped.
  - **The 3 s pause:** only counts once the queue is empty, so replicas you've earned keep coming even after you stop hitting.
  - **A death, logout or world change:** ends it and drops the queue.
- **The swing animation:** the damage lands the tick the replica appears. Its swing animation plays one tick later, because the client has to see the entity before it can show it swing.
- **Removed:** `speed.blur.strike-delay-ticks`.

## Config migration (balance version 30)
`speed.blur.strike-delay-ticks` is removed from existing configs on the next start.

## Files
- `SpeedPower.java`:
  - `Chain` gets a queue of replicas waiting to strike.
  - `onBlurHit` takes sweeps and queues the hit's replicas.
  - `blurTick` now runs every tick: it sends the next replica once the frames end and doesn't time out while replicas are queued.
  - New `replica()` (one replica, striking as it appears) replaces `strike()`.
  - `thunder()` now handles one replica's strike.
- `SpeedMath.java`: new `blurHit` (melee or sweep) and `framesOver`.
- `SoulboundGemsPlugin.java`: migration 30.
- `config.yml`: Blur comment updated, `strike-delay-ticks` removed.
- Tests: `SpeedTest` (new `sweepsCountAndReplicasWaitForTheFrames`; the Blur sequence and thunder tests rewritten) and `DamageParityTest` (version 30).

## Tested
- `mvn -B -o clean package`: 457 tests, 0 failures.

## Not tested
- Nothing in game. I haven't seen how the replica queue feels against your own swing timing.

## In-game test plan
1. **One at a time:** arm Blur and hit a mob. About half a second later one replica appears and hits at once, with a bolt and thunder. Hit again: two more come, one about every half second.
2. **The queue outlives the pause:** hit 3 times quickly, then stop. All 6 replicas still come one after another, then "Blur ended (3 hits)".
3. **Hit back:** let the mob hit you while replicas are queued. "Blur was broken by …", and no more replicas come.
4. **Sweep:** with a sword, hit a mob standing next to the Blur target so the sweep catches the target. Replicas are queued for that sweep.

# Blur: replicas hit for half, with knockback and invulnerability frames

## What changed
- **Half damage:** each replica now hits for **half your hit's raw damage**. Sharpness and crits are included in that, and armour then reduces it the same way it reduced your hit.
  - Setting: `speed.blur.replica-damage` (0.5). Set it to 1.0 to get the full copy back.
- **Knockback:** each replica's hit now knocks the target back like a hit from you. Before, the plugin cancelled this.
  - Several replicas land in the same tick. Vanilla knockback halves the current speed before adding its push, so 3 replicas push about twice as far as one hit, not 3 times.
- **Invulnerability frames:**
  - Each replica's hit still clears the frames left by the hit before it, otherwise only the first replica would land.
  - After the last replica, the target keeps its normal frames.
  - So a hit from you in the next half second only deals what it does above the replica's damage. A fully charged sword hit lands after the frames are over.
- A server with an older config gets 0.5 without any change to its config, since that is the default.

## Files
- `SpeedPower.java`:
  - `onBlurHit` passes half the damage.
  - `strike()` no longer restores the target's speed or clears the frames after the last replica.
- `SpeedMath.java`: new `replicaDamage()`.
- `config.yml`: new `speed.blur.replica-damage`, and the Blur comment updated.
- `SpeedTest.java`: new `eachReplicaHitsForHalf` test; the strike test now checks that the knockback and the last replica's frames are left alone.

## Tested
- `mvn -B -o clean package`: 456 tests, 0 failures.

## Not tested
- Nothing in game. I haven't seen how far a big stack of replicas knocks the target, or whether that makes the combo hard to keep going.

## In-game test plan
1. **Half damage:** arm Blur and hit a target with no armour for a known amount. The replica's hit takes off half of that.
2. **Knockback:** the target is pushed away from you with each replica hit. With 3 or more replicas, it goes about twice as far as from one hit.
3. **Frames:** right after the replicas strike, spam-click the target. The hits do little until the frames wear off. A full-charge sword hit lands normally.
4. **The full copy back:** set `speed.blur.replica-damage: 1.0`, restart, and the replicas hit as hard as you.

# Blur: thunder with each hit

## What changed
- **Every Blur hit brings a lightning bolt down on the target**, with the thunderclap.
  - It strikes when the replicas strike, so on hit 1, hit 2, hit 3 and so on.
  - It is for show only: it does no damage, lights no fire and sets nobody alight. The replicas' hits are still the only damage.
- **Setting:** `speed.blur.thunder`.
  - `victim` (the default): one bolt on the target each hit.
  - `replicas`: one bolt on every replica. This gets loud on a long combo.
  - `off`: no thunder. `false` also counts as off.
- A server with an older config gets `victim` without any change to its config, since that is the default.

## Files
- `SpeedPower.java`: new `thunder()`, called from `strike()` with the replicas' hits.
- `SpeedMath.java`: new `thunderMode()`, which reads the setting and falls back to `victim` for anything it doesn't know.
- `config.yml`: new `speed.blur.thunder`.
- `SpeedTest.java`: new `blurThunder` test.

## Tested
- `mvn -B -o clean package`: 455 tests, 0 failures.
- The new test checks the setting's values, and that the bolt is the show-only kind (`strikeLightningEffect`, never `strikeLightning`).

## Not tested
- Nothing in game.
- Vanilla thunder can be heard far away (it is a weather sound), so everyone nearby hears each Blur hit. Players can lower the Weather volume, or the server can use `replicas` or `off`.

## In-game test plan
1. **One bolt per hit:** arm Blur and hit a player. A lightning bolt strikes them with a thunderclap, they take no lightning damage, and nothing catches fire. On each later hit, another bolt comes with the replicas.
2. **Replicas mode:** set `speed.blur.thunder: replicas` and restart the server. Each replica gets its own bolt.
3. **Off:** set `off`. No bolts.

# Blur becomes a replica combo; webs are traps again

## What changed

### 1. Blur: one more replica every uninterrupted hit
- **Arming is the same:** left-click with the Tier 2 Speed gem in your main hand (not at a mob or player). You then have 5 s to land the first hit, with your sword or anything else.
- **Hit 1:** one replica of you appears round the target and strikes it. A crackling yellow electric bolt joins you to it.
- **Hit 2, 3, 4…:** each uninterrupted hit on the same target brings one more replica: two, then three, and so on. Every replica strikes for **exactly the damage your hit just did**. Your hit's raw damage is copied, including Sharpness and crits, and armour counts for the replica the same way it counted for you.
- **Where they stand:** spread evenly round the target, 2 blocks out, facing it, with your own side left clear.
- **The bolt:** a yellow dust line from your chest to each replica, a spark at every kink. It is redrawn with a fresh zigzag every tick for 4 ticks.
- **What ends it:**
  - the target hits you back, with a hit, an arrow or a power (not Thorns);
  - 3 s pass without you hitting it;
  - either of you dies, leaves, or changes world.
- **The cooldown (1:30) starts only when it ends,** at the energy you armed it at. You're told how far it got: "Blur was broken by X (5 hits)" or "Blur ended (5 hits)".
- **So the combo keeps going:** the replicas' hits add no extra knockback and leave no invulnerability frames, so your next hit lands in full. Hitting someone else doesn't count and doesn't break the combo.
- **Unchanged:** the death message ("couldn't keep up with"), the strike sound, the HUD (Blur shows as active while armed or running), the Citizens clones with the armour-stand fallback, and no Blur on trusted players.
- **Settings, under `speed.blur`:**
  - `armed-seconds` (5);
  - `combo-gap-seconds` (3);
  - `max-replicas` (0, meaning no cap);
  - `replica-distance` (2);
  - `strike-delay-ticks` (2);
  - `clone-ticks` (8);
  - `bolt-ticks` (4);
  - `bolt-jag` (0.35).
- **New messages:** `speed.messages.blur-interrupted` and `blur-ended`.
- **Removed:** the Chapter 3 four-strike pattern and its `damage` and `strike-gap-ticks` settings.

### 2. Cobwebs are a trap again
- No power breaks webs any more. Dash, Double Jump, Thunder Step and the other launches are held by a web, as in vanilla.
- **Kept:** clicks still reach a mob or player behind the web (`abilities.through-webs`), so hit powers and right-click powers still fire from inside one.
- `abilities.cut-webs` and `abilities.web-blocks` are gone.

### Config migration (balance version 29)
On the next start, a server's existing config is updated once:
- `speed.blur.damage`, `speed.blur.strike-gap-ticks`, `abilities.cut-webs` and `abilities.web-blocks` are removed;
- `speed.blur.clone-ticks` goes from 5 to 8, unless someone changed it.

## Files
- `SpeedPower.java`: Blur rewritten.
  - Changed: arming (now remembers your energy) and `onBlurHit` (starts or grows the combo).
  - New: `onBlurHitBack` (hit back ends it), `endBlur` (cooldown plus message), `blurTick` (pauses and deaths, every 5 ticks), `strike` (the replicas and their hits) and `bolt` (the jagged yellow line).
  - The quit handler ends a running Blur.
- `SpeedMath.java`: `replicas`, `replicaSpots` and `jagged` are new. The old `BLUR_SPOTS`, `blurDamage` and `around` are removed.
- `GemListener.java`: `throughWebs` removed.
- `PuffPower`, `SpeedPower`, `AstraPower`, `FluxPower`, `MythicListener`, `AuratusGem`, `GoldGem`, `EdgeMoves`, `RevenantMace`: the web-breaking call after each launch removed.
- `SoulboundGemsPlugin.java`: balance migration 29.
- `config.yml`: the `speed.blur` section, two messages, and the web settings removed.
- Tests: `SpeedTest` (Blur tests rewritten), `WebTest` (webs stay), `DamageParityTest`, `BalanceConfigTest`.

## Tested
- `mvn -B -o clean package`: 454 tests, 0 failures.
- New tests cover the replica count, the ring (distance, facing, your side clear), the bolt (exact ends, kinks within `bolt-jag`), the end conditions, the cooldown starting at the end, and that no power calls the web breaker.

## Not tested
- Nothing in game.
  - I haven't seen the bolt, the replicas' positions or how many Citizens NPCs a long combo spawns.
  - I haven't checked the replicas' damage against a real hit.

## In-game test plan
1. **The first hit:** with a Tier 2 Speed gem, left-click the air ("Your next hit will inflict Blur!"). Switch to a sword and hit a player: one replica appears across from you, a yellow bolt joins you to it, and it hits for the same damage as your hit.
2. **Scaling:** keep hitting without being hit. The second hit brings 2 replicas, the third 3. Each one does your hit's damage, and the target isn't flung away.
3. **Hit back:** let the target hit you. You get "Blur was broken by … (N hits)", the cooldown starts (the HUD shows it), and the next hit brings no replica.
4. **A pause:** stop hitting for 3 s: "Blur ended (N hits)", and the cooldown starts.
5. **Cobwebs:** Dash, Double Jump or Thunder Step inside a web: the web stays and holds you. Left-clicking a mob through the web still hits it.
6. **Migration:** on an existing server's config, check that `abilities.cut-webs` is gone after the restart.

# Powers work from inside a cobweb

## What changed
Inside a cobweb two vanilla things stopped powers. Neither was a check in the plugin.

### 1. Clicks reach whoever is behind the web
- **The problem:** when your head is in a web, the client's crosshair stops at the web itself (it also stops at grass or a flower in front of you). So you couldn't hit or right-click the player next to you. Every hit power (Blur, Frailer, Meteor Shower, Unfortunate, Heart Lock, Unbounded, Ground, Breezy Bash's hit) and every "right-click an entity" power (Amplification, group Chad Strength, group Speedy Storm, Kinetic Overdrive, Privilege Precinct, Astral Void) never got its click.
- **The fix:** a gem click (standard or mythic) on a block you can walk through, with a mob or player in your reach behind it, is now the click it was meant to be:
  - **Left-click:** your real melee hit (`Player#attack`), so the hit powers land, with the normal attack cooldown, crits and armour.
  - **Right-click:** the entity click, through the same code as clicking them directly.
- **The web isn't mined** by that click; the event is cancelled, so the Relay and Auratus handlers skip it too.
- **Solid blocks still stop it:** the server's ray passes through webs and plants only.
- **Setting:** `abilities.through-webs` (true).

### 2. Launches tear through the web
- **The problem:** a web wipes your speed every tick, so a power that throws you went nowhere.
- **The fix:** right after the launch, the webs your body is in are torn down (crack particles and a sound). On the next tick the launch is given again, since that's the first tick the client moves without the web.
- **Powers covered:**
  - Dash and Double Jump;
  - Thunder Step's push;
  - Dimensional Drift's jump;
  - the full Energy Beam's kick;
  - Bloodlinking's launch and dive;
  - Auratus' slam dive and the Revenant's plunge (every tick of the dive);
  - the Gold Gem's drill and the Prismatic Edge's air dash.
- **Never cut:** on protected land (`/bliss landprotect`) or in an event (Pantheon events, the Heretic's Games, the Finale, the Revenant fight).
- **Settings:** `abilities.cut-webs` (true); `abilities.web-blocks` (`[COBWEB]`, add `SWEET_BERRY_BUSH` and so on if you like).

### Not changed
- **Powers that need no target** (Nullify, Fireball, Rich Rush, Speedy Storm, Astral Projection and so on) were already working inside a web: a click on the web is still a click.
- **A plain sword (not a gem) in a web:** still can't hit through it, as in vanilla.

## Files
- `GemListener.java`: `throughPassable` (a web click becomes the hit or the entity click) and `throughWebs` (tear down the webs, launch again next tick).
- `ClickMath.java`: `seeThrough` (passable, not air).
- `PuffPower`, `SpeedPower`, `AstraPower`, `FluxPower`, `MythicListener`, `AuratusGem`, `GoldGem`, `EdgeMoves`, `RevenantMace`: `throughWebs` after each launch.
- `config.yml`: `abilities.through-webs`, `cut-webs`, `web-blocks`.
- `WebTest.java` (new).

## Tested
- `mvn -B -o clean package`: 453 tests, 0 failures.

## Not tested
- Nothing in game. The relaunch timing (one tick after the web goes) follows how the client handles webs, but I haven't seen it.

## In-game test plan
1. **A hit through the web:**
   - Stand in a cobweb with a Tier 2 Speed gem, next to a mob.
   - Left-click the air to arm Blur, then left-click the mob through the web: the four strikes land, and the web isn't broken.
2. **A right-click through the web:** with a Tier 2 Flux gem in a web, right-click a mob: Kinetic Overdrive fires once.
3. **A launch out of the web:**
   - With Puff, Dash or Double Jump inside a web: the web breaks and you fly the full distance.
   - Inside a `/bliss landprotect` area the web stays.
4. **Solid blocks:** with a block (not a web) between you and the mob, nothing changes.

# Blur and Kinetic Overdrive fixed, the pack's art in chat, and your supply drop

## What changed

### Blur works again
- **The bug:** a left-click with a gem goes through a filter that lists the gems with a left-click power. When Blur became a left-click power (left-click to arm it, then hit), Speed was never added to that list. So every Speed left-click stopped there and Blur never armed.
- **The fix:** the list is now one function (`ClickMath.leftClickPower`) and Speed is on it. Blur arms on a left-click that isn't on a mob or player in reach; the hit that follows is the Blur.
- **Why the tests missed it:** they checked the arming line, not that a left-click could reach it. Both are checked now.

### Kinetic Overdrive: a second way in
- **What I found:** reading the code, the entity right-click routing looks right, and I couldn't find a definite cause.
- **What I changed:** a right-click with the Tier 2 Flux gem while a mob or player is under your crosshair (within reach) now also fires Overdrive. Before, only the entity-click event could, so if that event never arrives Overdrive still fires. When both arrive for one click, the second is dropped (`ClickMath.sameClick`, one tick), so it never fires twice or shows "on cooldown" straight after.
- **If it still doesn't work, please tell me:**
  - whether you get the "You have activated Kinetic Overdrive!" line at all;
  - the gem's tier and energy;
  - whether you were right-clicking a player or a mob.

### Chat emoji use the pack's own art
- **The crystal is the gem:** 🔮 is now the pack's Tier 2 crystal (`gems/icons/tier2.png`) and 🔺 the Tier 1 crystal (`tier1.png`). Both are grey, so the gem colour before them tints them: a red crystal for Strength, cyan for Flux and so on.
- **It follows your tier:** a line about your own power shows your gem's tier. With a Tier 1 Speed gem, Thunder Step's line shows 🔺. A line about someone else's power ("affected by Blur") keeps the Tier 2 crystal.
- **Each power's icon is the action bar's icon:**

  | Emoji | Power | Pack art |
  |---|---|---|
  | ⏫ | Dash | `puff_arrow.png` (there is no `dash.png`; this is the action bar's Dash icon) |
  | ☁ | Breezy Bash | `puff_fist.png` |
  | 🎯 | Blur | `speed_injection.png` |
  | 🌩 | Speedy Storm | `speed_bolt.png` |
  | 🤺 | Frailer, Nullify | `strength_muscle.png` |
  | 👊 | Chad Strength | `strength_giga.png` |
  | 🧨 | Fireball, Meteor Shower | `fire_fireball.png` |
  | 🥾 | Cozy Campfire, Crisp | `firecampfire.png` |
  | 🍀 | Unfortunate, Item Lock | `wealth_clover.png` |
  | 💸 | Rich Rush, Amplification | `wealth_money.png` |
  | 🔪 | Phantom Daggers, Unbounded | `astradagger.png` |
  | 👻 | Astral Projection, Astral Void | `astraprojection.png` |
  | 💘 | Heart Drainer, Heart Lock | `life_heart.png` |
  | 💖 | Life Circle, Privilege Precinct, Vitality Vortex | `life_rose.png` |
  | ☄ | Energy Beam, Ground | `flux_beam.png` |
  | 🌀 | Kinetic Overdrive | `flux_domain.png` |
  | 🔒 | the crate's lock | `minecraft:font/lock.png` |

- **Lines that gained an icon:** Blur (used, affected, cooldown, unreadied), Energy Beam and Ground, Kinetic Overdrive, Fireball, Meteor Shower, Amplification, Phantom Daggers, Unbounded, Astral Projection and Astral Void.
- **Abilities keep just the crystal:** the crystal is the ability's own icon on the action bar.
- **Colour fixes:** Minecraft tints a glyph by its text colour, so the full-colour icons are written after `&f`:
  - Heart Drainer's dark `&8💘` and `&0💘` are now `&f💘`;
  - the lore's coloured 💘 💖 ☄ 🌀 moved their colour to after the icon;
  - the crate's `&c🔒` is now `&f🔒`.
- **Chad Strength:** its ⚔ is now 👊 (the giga fist), so ⚔ elsewhere (other plugins, chat) doesn't turn into a fist.
- **Mythic lore:** Bloodsaws and Bloodlinking show the pack's own icons.
- **Still drawn:** only ☠ ⛓ ⚡ ⚔ ❌ ⭐ 🌟 📦, which have no pack art. My other drawings are gone.
- **Your config:** a message still on its old default is updated once (balance migration 28, 21 lines). A message you edited is left alone.

### Supply drops: your art, one crate
- **The pack is yours:** it's built from the pack you uploaded, so your `supply_drop` crate, `supply_drop_parachute`, the Prismatic Edge model and `pack.mcmeta` are all as you made them. My tiered crates and parachute are gone, and so is `tools/pack/supply_drop_assets.py`.
- **The parachute sits on the crate:** your parachute's cords start at the crate's corners. It now spawns on the crate's own spot at scale 1, not 3× size and 2.4 blocks up. It sways a little less (0.06 rad) so the cords stay on the corners.
- **No tiers:** one crate, one loot pool, one name and colour.
  - `supply-drops.tiers` is replaced by `name`, `colour`, `fullbright`, `items-min` (4), `items-max` (7), `model` (`supply_drop`) and `parachute-model` (`supply_drop_parachute`).
  - `{tier}` in the messages is now `{name}`.
  - The crate keeps its model when opened (there's no open model).
  - A small light rises from the lamp on the lid.
- **Commands:** `/bliss supplydrop call [here]`, `/bliss supplydrop edit` (no tier), `list`, `clear`, `next`.
- **Your saved gear:** a `supplydrops.yml` from the tiered version puts every tier's items into the one pool. If you never edited them, that's all three starter sets mixed; edit the pool to trim it.
- **New starter pool** (only when there's no `supplydrops.yml` loot yet): enchanted diamond armour and tools, a netherite "Airdrop Cleaver", a totem, golden apples, pearls, XP, a Bottle of Energy and a Repair Kit.

## Files
- `ClickMath.java`: `leftClickPower` (the gems with a left-click power, Speed included) and `sameClick` (one right-click, two events).
- `GemListener.java`: the left-click filter uses `leftClickPower`; Blur arms only off-target; Kinetic Overdrive also fires from a right-click with an entity under the crosshair.
- `FluxPower.java`: Overdrive drops the second event of one click; the watts, Kinetic Burst and cooldown lines pick the tier crystal; the beam, Ground and Overdrive lines have their icons.
- `GemChat.java`: `forTier`, `crystalTier` and `crystal`, so every gem line shows the reader's tier crystal.
- `SpeedPower.java`, `FirePower.java`, `WealthPower.java`, `AstraPower.java`, `LifePower.java`, `StrengthPower.java`: the power icons in the default lines, `&f💘`, and 👊 for Chad Strength.
- `GemManager.java`: lore icons written after `§f`; the pack's Bloodsaws and Bloodlinking icons.
- `SoulboundGemsPlugin.java`: balance migration 28 (`ICON_MESSAGES_28`).
- `SupplyDrops.java`: one crate (no tiers), your models, the parachute on the crate's spot, the merged pool from a tiered save, the new starter pool.
- `SupplyMath.java`: `pickTier` removed.
- `BlissCommand.java`: `supplydrop call [here]` and `edit` without a tier.
- `config.yml`: the message icons; `supply-drops` without tiers.
- `tools/pack/chat_emoji.py`: maps the emoji to the pack's art; draws only what has no art. `tools/pack/supply_drop_assets.py`: deleted.
- `resource-pack/Solstice-SMP-Pack.zip`: your upload plus the new font providers and the eight drawn glyphs. SHA-1 `dae8da529e294cf4d7d124c136fbb87506aca8a1`.
- `resource-pack/README.md`: the new SHA-1 and the emoji table.
- Tests:
  - `ChatIconTest.java` (new);
  - `ClickTest.java`: Blur's filter, Overdrive's single fire;
  - `SupplyDropTest.java`: one crate, your models, the pack's emoji;
  - `SpeedTest.java`, `FluxTest.java` and `DamageParityTest.java`: updated for the new wording and migration 28.

## Tested
- `mvn -B -o clean package`: 450 tests, 0 failures.
- The pack: every font provider points at a file that exists in the zip, and 🔮 comes before unifont.

## Not tested
- Nothing in game or in a Minecraft client.
- **Kinetic Overdrive:** I didn't find a definite cause, so this is a second way in, not a proven fix.
- The look of your parachute on the crate while falling, and the glyphs at chat size.

## In-game test plan
1. **Blur:**
   - With a Tier 2 Speed gem in the main hand, left-click the air: "Your next hit will inflict Blur!".
   - Hit a mob within 5 s: four clone strikes.
2. **Kinetic Overdrive:**
   - With a Tier 2 Flux gem in the main hand, right-click a mob: "🌀 You have activated Kinetic Overdrive!" once (not followed by "on cooldown"), and the rings.
   - Try a player too.
3. **The crystals:**
   - Use Thunder Step with a Tier 1 Speed gem: the line starts with a yellow Tier 1 crystal.
   - With Tier 2: a yellow Tier 2 crystal.
   - Each gem's crystal should be in its own colour.
4. **The icons:** Dash shows the arrow, Blur the injection, Overdrive the blue domain, and Heart Drainer a pink heart (not black).
5. **Supply drop:**
   - Run `/bliss supplydrop call here`. The parachute's cords should meet the crate's corners while it falls.
   - It lands, counts down, and opens on a right-click.
   - Run `/bliss supplydrop edit`, change the items, close, and call another.

# Chat emoji textures, and supply drops

## What changed

### Chat emoji have textures
Every emoji in the chat lines and lore is now drawn as 16×16 pixel art. It matches the pack's gem icons: bold, outlined and lit from the top left. Before, they were the font's plain shapes.

**28 glyphs, all in the pack:**
- 🔮 🔺 🤺 ☁ 🍀 💘 💖 🌩 🧨 ⚔ 💸 🔪 👻 ☄ 🥾 ⏫ 🌀 🎯 ⚡ ☠ ⛓ 🔒 ❌ ⭐ 🌟 📦
- 🧑 and 🤼 reuse the pack's existing solo and group icons.

**Two kinds:**
- **Tinted by the text colour:** 🔮 🔺 💘 ☠ ⛓ ☄ 🌀 ⚡ are drawn in greys, so the colour before them shows through:
  - every gem's 🔮 comes out in that gem's colour (a red orb for Strength, cyan for Flux and so on);
  - Heart Drainer's `&8💘` is a dark heart, as in Chapter 3.
- **Full colour:** the rest come after `&f`, so they keep their own colours, for example the green clover and the red rapier.

**What needed changing:** no message text changed; it's all in the resource pack.

### Supply drops
**What happens:**
1. **It falls:** a crate parachutes down somewhere 150–1000 blocks from spawn. It leaves a trail of smoke and coloured flare as it drops 80 blocks in about 13 s.
2. **It's announced:** everyone sees "📦 Legendary Supply Drop is falling near 450, -1225!". The coordinates are rounded to the nearest 25 blocks.
3. **It lands:** a thud and a dust burst.
4. **It's visible:** a beam of its tier's colour rises 40 blocks, and the crate glows.
5. **It unlocks:** a label above it counts down "🔒 Unlocks in 0:20", then says "📦 Right-click to open".
6. **The first person opens it:**
   - everyone within 150 blocks sees "📦 Steve cracked open the Legendary Supply Drop!";
   - the lid pops up, the open-crate model.
7. **The chest is shared:** you can only take from it. Shift-clicking, placing and swapping items in are all blocked.
8. **It goes:**
   - emptied: it breaks apart 3 s later;
   - untouched: it's gone after 15 minutes, loot and all.

**Tiers:**

| Tier | Chance | Items | Look |
|---|---|---|---|
| Supply Drop | 60% | 4–7 | wooden crate, iron corners, red cross |
| Rare Supply Drop | 30% | 4–7 | steel crate, glowing cyan seams, a diamond emblem |
| Legendary Supply Drop | 10% | 5–8 | netherite and gold, a pulsing rune, lit at night |

**Editing the gear:**
- Run `/bliss supplydrop edit <tier>` to open that tier's pool in a double chest.
- Put in exactly what it can drop: enchanted, renamed, any amount. Then close it to save.
- Each item is one entry. Put one in twice and it comes up twice as often.
- A crate takes that many different entries from the pool and scatters them across its chest.

**Starter pools, until you edit them:**
- **Common:** iron gear, a bow, food, pearls, XP.
- **Rare:** Protection II diamond, a Sharpness III sword, a Bottle of Energy.
- **Legendary:**
  - Protection IV netherite;
  - an "Airdrop Cleaver" (Sharpness V netherite sword);
  - a totem and an enchanted golden apple;
  - 2 Bottles of Energy and a Repair Kit.

**Admin (`bliss.admin`):**
- `/bliss supplydrop call [tier|random] [here]`: a random spot, or above you.
- `/bliss supplydrop edit <tier>`
- `/bliss supplydrop list`
- `/bliss supplydrop clear`
- `/bliss supplydrop next`

**Automatic drops:**
- one every 45 min, give or take 10;
- only with 2 or more players online;
- never more than 2 out at once;
- turn them off with `supply-drops.auto.enabled: false`.

**Where they never land:**
- water or lava;
- outside the world border;
- protected land: your `/bliss landprotect` boxes, round spawn, the pedestal and the Gold ritual site, Pantheon arenas.

**Restarts:** the gear pools and any crates out right now are saved to `supplydrops.yml`, loot included, and come back after a restart. A crate that was still falling lands straight away.

**Settings:** everything is under `supply-drops:` in config.yml:
- tiers: name, colour, weight, item counts, model, fullbright;
- distances, fall height and speed, the unlock time, the despawn time, the beam;
- the messages;
- the sounds, under `sounds.supply`.

## Files
- **New:**
  - `SupplyDrops.java`: the drops, falling, landing, the chest, the editor, saving.
  - `SupplyMath.java`: tier choice, item rolls, spots, the countdown, kept apart so it can be tested.
- **Changed:**
  - `SoulboundGemsPlugin.java`: starts and stops supply drops.
  - `BlissCommand.java`: `/bliss supplydrop`, its tab completion and help.
  - `config.yml`: the `supply-drops:` section and `sounds.supply`.
- **Resource pack:** `resource-pack/Solstice-SMP-Pack.zip`
  - the 28 emoji glyphs;
  - 3 crates, each with an open version;
  - the parachute.
  - Nothing else in the pack changed. The new SHA-1 is `a55f49d6b86114177f973860d840ae437175ec0d`.
- `resource-pack/README.md`: the new assets and the new SHA-1.
- `tools/pack/chat_emoji.py`, `tools/pack/supply_drop_assets.py` (new): draw the glyphs, crates and parachute, and rebuild those parts of the pack.
- Tests:
  - `SupplyDropTest` (new): weights, rolls, spots, countdown, config, and the pack has the crates and emoji, with the emoji ahead of unifont;
  - `GemSoundsTest`: supply-drop sounds count as an event's, not a gem's.

## Tested
- `mvn -B -o clean package`: 444 tests, 0 failures.
- **Pack zip:**
  - every original file is still in it, byte for byte;
  - the only changed file is `font/default.json`;
  - the new files are the 53 listed above.

## Not tested
- **Nothing was tested in game or in a Minecraft client.**
- The glyphs, crates and parachute are only checked as flat previews and isometric renders.
- The parachute cords' 45° lean and the open lid's tilt direction are worked out on paper, not seen.

## In-game test plan
1. **The pack:** load the new pack. Send yourself a gem power's chat line.
   - The 🔮 should be a little orb in the gem's colour.
   - Frailer's 🤺 should be a red rapier, Unfortunate's 🍀 a green clover.
2. **A random drop:** `/bliss supplydrop call legendary`.
   - Everyone sees the announcement.
   - Go there and watch it fall: the striped parachute sways, with a trail.
3. **Landing:** a thud, a gold beam, a glowing crate, and the "Unlocks in" countdown. Right-click it early: "It unlocks in …".
4. **Opening:**
   - after 20 s, right-click it: the chest opens and nearby players are told who opened it;
   - the lid pops up on the model.
5. **Nothing goes in:** try to put an item in by clicking, shift-clicking, dragging or a hotbar key. All refused. Taking works.
6. **Emptying:** take everything and close it. It breaks apart 3 s later.
7. **Editing:**
   - `/bliss supplydrop edit rare`, put in a few items, and close it: "Saved N items".
   - `/bliss supplydrop call rare here`: it drops on you with only those items.
8. **A restart with a crate out:** it's still there with its loot. `/bliss supplydrop list` shows it.
9. **Automatic drops:** set `auto.every-minutes: 1` and `min-players: 1`. A drop comes about a minute later.

# Strength no longer tracks whoever is nearby

## What changed
- **The bug:** holding Strength found the nearest player within 50 blocks on every HUD tick.
  - You saw "You feel your victim nearby... (Xm)".
  - They saw "Someone is watching you…".
  - Both of your gem action bars were hidden for 3 s each time.
- **Where it came from:** leftover code from before Strength matched Chapter 3. Chapter 3 has nothing like it.
- **The fix:** it's removed.
- **Bounty Hunter is unchanged.** It is now the only thing that tracks anyone. It needs:
  - the gem in your off hand and a right-click;
  - picking a player on the board;
  - offering items stolen from or given by them.

## Files
- `GemListener.java`: removed `proximityHint`, the `trackAlertUntil` map, the action-bar hiding it caused and its quit cleanup.
- `DamageParityTest.java`: a check that it stays gone.

## Tested
- `mvn -B -o clean package`: 438 tests, 0 failures.

## Not tested
- Nothing was tested in game.

## In-game test plan
1. **Strength alone:** hold Strength near another player. There should be no "victim nearby" message on your screen, no "Someone is watching you" on theirs, and both gem action bars should stay up.
2. **Bounty Hunter:**
   - Gem in your off hand, then right-click.
   - Pick them, offer an item they gave you, and close the menu.
   - You should see the thread to them and the hunt timer.

# Chapter 3's damage numbers, and the Heretic's Spore on a double-fire

## What changed

### Damage (Chapter 3 counted hearts; these are HP, ×2)
I checked every gem's damage against Chapter 3. Most already matched from the parity batches. Three were still my guesses:

| What | Was | Now | Chapter 3 |
|---|---|---|---|
| **Puff Dash, players** | 2 HP | **4 HP** true | `remove 2 from health` (2 hearts) |
| **Puff Dash, mobs** | 2.5 HP | **5 HP** true | 2.5 hearts |
| **Astra Phantom Daggers** | 2.5 HP | **5 HP** true, each | `daggerDMG(2.5, ...)` (2.5 hearts) |
| **Broken (a gem at 0)** | ×2 on gem abilities only, up to 40 HP | **×1.5 on every hit**, no ceiling | `add damage / 2 to damage` on any damage |

Already Chapter 3's, so unchanged:
- **Fire:**
  - the fireball's true damage is 1.5–5.5 hearts, so 3–11 HP;
  - Meteor force is 1.85;
  - Crisp does 3 HP to mobs.
- **Flux:**
  - Flow hit bonus is 1.6–3.0 HP;
  - Shocking Chance does 1 HP;
  - Overcharge does 2 HP a step and 10 HP at the jump;
  - Conduction banks ÷3;
  - the beam and Ground deal % of health.
- **Speed:**
  - Blur deals 2, 2, 3 and 2 HP;
  - Speedy Storm is real lightning.
- **Strength:** Chad doubles the hit after 3 crits (8 in the group version).
- **Life:** Radiant does ×2 or ×1.5 to the undead.
- **Breezy Bash:** the fall does the damage.
- **Wealth:** deals no damage.

Not touched:
- The mythics (Heretic, Auratus, Relay, Revenant) and the Gold Gem are not in Chapter 3.
- The old ×3 ability multiplier now only feeds the Gold Gem's drill. No standard gem uses it any more.

**Broken details:**
- **Who counts:** you're Broken when every standard gem you carry is at 0. That is your D11 rule, kept. Chapter 3 checks for any gem at 0.
- **New settings:**
  - `energy.broken.damage-multiplier: 1.5`;
  - `energy.broken.all-damage: true`; false goes back to abilities only.
- **Old setting:** `ability-damage-multiplier` is gone.

**Existing servers (balance 27):**
- Dash, the daggers and Broken move to the new numbers once, if they were still on the old defaults.
- A Broken multiplier you had changed is kept, and stays on abilities only.

### Heretic: the Spore is a double-fire
- **A Bloodsaw click:** it takes a charge, and the saw flies **3 ticks (0.15 s) later**.
- **A second click in that window, with the other charge ready:**
  - both charges are spent;
  - **no saw flies**;
  - the Spore's blood fountain rises **at your feet**.
- **Saw hits no longer make the Spore.** The old "two hits within 650 ms" combo is gone.
- **Settings:**
  - the setting is now `mythics.heretic.bloodsaws.double-fire-ticks: 3`, which replaces `spore-window-ms`;
  - in the menu it is "Spore Double-Fire Window".
- **Costs:** a single throw now leaves 0.15 s later than before. That wait is what lets the second click catch it.

## Files
- `MythicListener.java`:
  - the double-fire in `useBloodsaws`;
  - the throw is split out into `throwBloodsaw`;
  - the hit combo (`registerBloodsawHit`) is removed;
  - a quit cancels a waiting saw;
  - the menu setting is updated.
- `HereticSaws.java` (new): the double-fire rule, kept apart so it can be tested.
- `GemType.java`: the Heretic, Puff and Astra descriptions now give the new behaviour and numbers.
- `PuffPower.java`: the Dash defaults are 4 and 5.
- `AstraPower.java`: the dagger default is 5.
- `GemListener.java`: Broken is ×1.5 on every hit, controlled by `all-damage`.
- `BrokenMath.java`: a comment.
- `SoulboundGemsPlugin.java`: the balance-27 migration.
- `config.yml`: the Dash, dagger and Broken numbers, and `double-fire-ticks`.
- `GEM-PARITY.md`: the KEEP-damage rule is marked as lifted.
- Tests:
  - new: `HereticSawTest`, `DamageParityTest`;
  - updated: `PuffTest`, `AstraTest`, `BalanceConfigTest`, `AuditDecisionsTest`, `LifeTest`.

## Tested
- `mvn -B -o clean package`: 437 tests, 0 failures.
- **Double-fire rule:** a fountain only when a saw is waiting and the other charge is ready.
- **Wiring:** the saw combo is gone, and a waiting saw is cancelled on a fountain or a quit.
- **Config values:** every Chapter 3 damage number checked above is in the config.
- **Broken maths:** ×1.5, with no ceiling.
- **Migration:** it changes only old defaults.

## Not tested
- **Nothing was tested in game.**
- The 0.15 s window as it feels to play.
- Whether ×1.5 on every hit (fall, fire, mobs too) feels right for Broken players.
- Totems against the 4 HP Dash and the 5 HP daggers.

## In-game test plan
1. **Heretic, one click:** one saw flies, slightly later than before. Recharge: one charge.
2. **Heretic, two quick clicks:** no saw. The blood fountain appears at your feet, and both charges are on recharge.
3. **Heretic, two slow clicks (more than 0.15 s apart):** two saws, no fountain.
4. **Heretic, saw hits:** hit someone twice with saws. No Spore.
5. **Dash:**
   - through a player at full health: they lose 2 hearts;
   - through a zombie: it loses 2.5 hearts;
   - each target is hit once.
6. **Daggers:** a dagger hit takes 2.5 hearts, through any armour.
7. **Broken:**
   - set your only gem to 0 and take a punch, a fall and an arrow; each does 1.5× what it would otherwise;
   - set it back to 1: normal damage.
8. **An existing server's `config.yml`:** after the first boot, the console logs "Balance update: Dash 2 -> 4 HP ..., Broken: x2 on abilities -> x1.5 on every hit".

# Every click input checked, and every particle as Chapter 3 draws it

## What changed

### Inputs
I went through every way a gem is used: main-hand left and right click, hits, right-clicking an entity, the off-hand hold, Q and F. Three real problems turned up.

- **Left-click with a mob or player 3 to 4.5 blocks away did nothing.**
  - Paper fires no left-click when your swing passes within block reach (4.5) of an entity, even one past hit reach (3). So that swing neither hit nor used a power.
  - This affected Nullify, Fireball, Item Lock, Blur, Breezy Bash, Phantom Daggers, Heart Drainer and the Energy Beam.
  - Fix: a new listener gives that swing its left-click. It only does so when the first thing on your crosshair is an entity out of reach, and nothing else (a click, a hit, an entity click) happened that tick or the one before.
- **"Aiming at someone" used a fixed 4 blocks.**
  - The check that stops a hit also firing a click power (B16) treated anyone within 4 blocks as a hit. That's further than you can actually hit.
  - So Wealth's Rich Rush never fired with someone 3 to 4 blocks in front of you.
  - Fix: the check now uses your real reach (the entity interaction range attribute, normally 3). Astra's and Life's right-click target uses the same reach.
- **Vanilla could eat a mythic gem.**
  - The mythics are made of magenta dye (Heretic, Relay) and gold ingot (Auratus).
  - Right-clicking a sheep, a pet's collar or a sign dyed it and used up the dye. Right-clicking a piglin gave it the gold.
  - Those clicks are now cancelled while a gem is in the hand used. This always applies, whatever `protection.prevent-chest-store` says.
- **Checked and fine:**
  - The normal gems are amethyst or prismarine shards, which do nothing on right-click (the allay was already blocked).
  - Double events from right-clicking an entity are already de-duplicated in each power.
  - The off-hand hold was fixed last round.

### Particles: compared line by line with Chapter 3
I re-read every particle line in Chapter 3:
- `Gems/*.sk`;
- `main/bliss.sk`;
- `imp/functions.sk`;
- `imp/revival.sk`;
- `more/line_particles.sk` and `more/domeparticles.sk` (I had missed these two before).

Rings now use Chapter 3's exact formula: floor(2πr ÷ spacing) points, with the paired particle on **every** point. Before, rings were capped at 40 to 80 points with smoke or sparkles on every 2nd or 3rd. `particles.budget` below 1 still thins them.

| Gem | What now matches Chapter 3 |
|---|---|
| **Astra** | Soul capture: 180 dust (was 60). Astral Void's dome: Chapter 3's seven rings. **Removed** a white and purple Phasing ring I had added (Chapter 3 draws nothing; you just vanish). |
| **Fire** | Crisp ring: dust and flame on every point, 0.5 apart (was capped at 40, flame on every other). Campfire ring: size 1.3, 0.3 apart, redrawn every 0.25 s (was size 1, once a second). Charging puff: every 2 ticks while charging (was once a second). **Removed** an autosmelt flame Chapter 3 doesn't have. |
| **Life** | Heart Drainer and Life Circle rings: 0.1 apart, smoke on every point, Chapter 3's radii (the last ring is 0.5 past the reach). Privilege Precinct: Chapter 3's 360-point rings, the growing ones all in one tick. **LifeLine** on Heart Lock, exactly. Vitality Vortex: Chapter 3's VortexCircle (radius 5, pink dust and green sparkles, every 2 ticks for 12 s) replaces a heart burst. |
| **Puff** | puffLine: exact (0.1 spacing, 1.2 dust). Rings: smoke on every point; the last ring is 0.5 wider, as Chapter 3. **Removed** a dash trail Chapter 3 doesn't draw. |
| **Speed** | Speedy Storm rings: sparkle on every point. Storm clouds: 10 clusters of 20 single puffs (was 6). Thunder Step: 360 clouds flying outwards (was 72 still ones). Spark lines: exactly 0.2 apart; Thunder Step's only on a swap; Blur's at Chapter 3's height. **Removed** a spark burst when a Blur clone vanishes. |
| **Strength** | Nullify and Chad rings: smoke or sparkle on every point. strengthline: exact. **Removed** a burst on Chad's fourth hit. |
| **Wealth** | Item Lock and Amplification rings: 1, then 1.5, then 2 seven times, as Chapter 3 (whatever the reach). WealthLine: exact. **Removed** a gold burst on Amplification targets. |
| **Flux** | Kinetic Burst: 9 growing rings, then 5.5 seven times (was 8). Overload rings follow you, as Chapter 3. Overdrive: 360-point rings. Ground's line: 3 dust and a smoke every 0.1, 0.8 up (was every 0.5). Overcharge past 115%: the smaller 0.8 puff. **Removed** a spark on stuns. |
| **Pedestal** | Rar's repair rings already matched. Added Chapter 3's revival.sk ambience, which rar doesn't have: every 5 s while a ritual has deposits in, 3 lightning flashes 7 to 15 blocks out with campfire smoke over the heart, then 25 ticks of smoke. |

**Kept as they were** (no Chapter 3 or rar version, or you chose them):
- the Pedestal's open and close wave and idle glow;
- Crisp's land effects;
- the Bounty Hunter trail;
- the Flux beams (already ported);
- the mythics.

**One deliberate difference:** Chapter 3's campfire ring sits 0.1 inside the ground block, where it would render dark. Mine stays at the same spacing, size and timing, but just above the ground.

## Files
- `SwingClick.java` (new): the swallowed left-click.
- `ClickMath.java` (new): the click rules (the swing, reach, items vanilla would take).
- `C3Fx.java` (new): Chapter 3's ring, 360-point ring, dome ring and line, shared by every gem.
- `GemListener.java`:
  - reach-based `aimingAtEntity` / `entityInReach`;
  - the sheep, piglin and sign protection;
  - the Vortex ring.
- `SoulboundGemsPlugin.java`: registers SwingClick.
- `WealthPower.java`: the reach check, rings and line.
- `AstraPower.java`, `FirePower.java`, `LifePower.java`, `PuffPower.java`, `SpeedPower.java`, `StrengthPower.java`, `FluxPower.java`: particles as above.
- `BlurClones.java`, `Amplification.java`: the invented bursts removed.
- `PedestalRitual.java`: the revival.sk ambience.
- `ClickTest.java`, `ParticleParityTest.java` (new): tests.

## Tested
- `mvn -B -o clean package`: 432 tests, 0 failures.

## Not tested
- Nothing was run in game.
- The swallowed left-click relies on Paper's swing event and ray. Its timing (a click or hit within 1 tick counts as the same swing) needs a real client to confirm.

## In-game test plan
1. **The dead zone:** stand 3.5 blocks from a cow and left-click it with Tier 2 Life. Heart Drainer fires. Step to 2 blocks and hit it: that's Heart Lock, not Heart Drainer.
2. **No double fire:** mine a block, place a block, and hit a mob from 2 blocks with each gem. Nothing extra fires.
3. **Rich Rush:** with a player 3.5 blocks in front, right-click with Wealth. Rich Rush fires.
4. **Mythic dye:** right-click a sheep, your dog and a sign with the Heretic gem. None of them is dyed, and the gem stays.
5. **Particles:** use each gem's powers and compare with Chapter 3. Rings should look solid, with smoke or sparkles all the way round.
6. **Pedestal:** with a ritual at 1/5 or more, watch for flashes and smoke every 5 s.
7. **Performance:** if particles feel heavy with many players, lower `particles.budget` (0.5 halves them).

# Fix: off-hand abilities could stop firing for good

## What changed
- **The bug:**
  - The off-hand hold kept its own tick counter, which only ran while someone was holding.
  - Right-clicking any entity (a mob, a villager, a horse, an armour stand) recorded "an entity click, just now" against that counter.
  - With nobody holding, the counter never moved on. So that click stayed "just now" for ever, and every hold that player tried afterwards was ignored as part of the entity click.
  - Every off-hand ability was affected: Crisp, Thunder Step, Pockets, Vitality Vortex, Dimensional Drift, Bounty Hunter, Kinetic Burst and Double Jump's hold. It lasted until the player relogged or someone else started a hold.
- **The fix:** the hold now reads the server's own tick, and old entity clicks are forgotten before each new hold is judged.
- **Feedback:** an off-hand ability that's refused because the gem is disabled, Broken or Shattered now plays the "not ready" sound instead of doing nothing silently.

## Files
- `AbilityHold.java`: the server tick, and entity clicks cleared on each click.
- `GemListener.java`: the not-ready sound on refusal.
- `HoldTest.java`: a regression test.

## Tested
- `mvn -B -o clean package`: all tests pass, 0 failures.

## Not tested
- Nothing was run in game.

## In-game test plan
1. **The bug:** right-click a cow, then hold right-click with Life in the off hand (not sneaking). The Vortex fires after about 0.75 s.
2. **The sound:** at energy 2 (Shattered), the same hold plays the not-ready sound.

# The Pedestal's rituals, as rar's Bliss script had them

Chapter 3 has no pedestal, so this follows rar's script ("Bliss Script Base.sk"). Your decisions:
- **Build:** your 11 x 11 open/closed build stays exactly as it was.
- **Repair:** rar's ritual.
- **Restoration:** rar's ritual, but you keep your own gem.
- **Defence:** rar's durability.

## What changed
**Repair ritual** (replaces the instant +1 from a right-clicked Repair Kit):
1. Drop a **Repair Kit** within 5 blocks of the open Pedestal. A second later it's taken and the ritual starts: "X has started a repair ritual!" to everyone.
2. Drop **5 Bottles of Energy** by the heart (within about 2 blocks).
   - **The 3 s wait:** after each deposit the Pedestal waits 3 s ("N/5 energy deposited!", "Please wait for pedestal cooldown..."). A bottle dropped during the wait counts when it ends.
   - **Lightning:** each deposit strikes 3 bolts 7 to 15 blocks around it.
   - **Thunderstorm:** the first deposit starts one.
3. The fifth deposit fulfils it. Then **5 pulses, 10 s apart.** Each one rings green sparkles out from the heart and gives **+1 energy** to everyone standing within 4 blocks whose gem is between Ruined and Scratched. Broken gems need the restoration, and nothing goes past Pristine.
- With no Pedestal on the server, a right-clicked Repair Kit still gives +1 as before. With one, it tells you to drop it there.

**Restoration ritual** (new: a Broken gem had no way back):
1. With your gem **Broken**, drop a **Revive Item** within 5 blocks of the open Pedestal. If your gem isn't Broken, it says so and nothing starts.
2. Deposit 5 Bottles of Energy as above. The fifth: a longer storm, more lightning, and "Please stand on the pedestal center!"
3. **Stand on the heart.** You're held in place, glowing, and float up 4 blocks over 10 s with lightning around you.
4. **The eight gems** rise out of the ground 6 blocks around you and circle you for 19 s. Your own gem's energy climbs one step at a time, Broken to Pristine.
5. **The finish:**
   - a burst in your gem's colour;
   - everything nearby is thrown back;
   - rar's sounds (sonic boom, dragon growl, bell, beacon, explosion, wither);
   - for everyone: "X has successfully completed their Restoration ritual!" and "X has made the advancement [Reawakening]".
- **You keep your gem** (your choice). Rar's script swapped it for a random one.
- **Safe landing:** you get 5 s of Slow Falling at the end. Rar's script just dropped you.
- **Where to get it:** `/bliss giveitem <player> revive` gives the Revive Item.

**Durability** (replaces "5 breaks of the beacon end a rite"):
- **The numbers:** 5 when the Pedestal opens, 3 once a ritual starts (rar's numbers).
- **Breaking the beacon heart** takes 1 and starts a 10 s wait. Attempts meanwhile only say "Pedestal break cooldown!". Everyone within 8 blocks sees "Pedestal break attempt, durability is N".
- **At 1,** the next attempt ends the ritual ("Pedestal broken, repair process terminated.") and closes the Pedestal. `/bliss pedestal activate` opens it again with 5.
- The beacon still never drops or disappears. Creative players aren't counted (as in rar).

**Also:**
- Opening and closing say rar's "The Pedestal Is Now Open" and "The Pedestal Has Closed".
- The Repair Kit, Revive Item and Bottle of Energy lore now says how to use them at the Pedestal.

**Where it differs from rar on purpose:**
- **Lightning:** it's for show by default, with no fire or damage near the Pedestal. `pedestal.ritual.real-lightning: true` makes it real.
- **Weather:** the thunderstorm can be turned off with `pedestal.ritual.weather: false`.
- **No beacon to place:** your build's heart is already a beacon when open, so rar's "place a beacon" step isn't needed.
- **Rar's separate break bans** (pistons, TNT and rails within 10 blocks) aren't added. Your build's own blocks already can't be moved, blown up or burned.
- **Nothing is saved mid-ritual.** A restart, the Pedestal closing, or the restoring player leaving ends it cleanly: the gem displays are removed, gravity and flight come back, and you fall softly.

## Files
- `PedestalRitual.java` (new):
  - both rituals, the deposits and their cooldown;
  - the pulses, the ascension and the circling gems;
  - durability.
- `RitualMath.java` (new): the deposit rules, who a pulse lifts, durability hits, the restoration's timeline.
- `Pedestal.java`: hands the heart's breaks to the ritual; opens, closes and stops it; rar's open/close lines. The instant repair and the 5-break counter are removed.
- `PedestalLayout.java`: the old 5-break counter removed.
- `GemListener.java`: a right-clicked Repair Kit points to the ritual while a Pedestal stands.
- `GemManager.java`: item lore. `BlissCommand.java`: `giveitem ... revive`.
- `config.yml`: `pedestal.ritual.weather` and `real-lightning`, and the explanation.
- Tests:
  - `PedestalTest`: the counter test replaced with 5 ritual tests;
  - `FixesRoundOneTest`: the give list.

## Tested
- `mvn -B -o clean package`: 423 tests, 0 failures.
- The new tests check:
  - the deposit rules: the 3 s cooldown, the fifth fulfils it, never a sixth;
  - who a pulse lifts: never Broken, never past Pristine;
  - the durability steps: the 10 s wait, and the break at 1 that ignores it;
  - the restoration timeline: the 4 lightning strikes, the 5 energy steps, the gems 45 degrees apart;
  - the wiring: unsaved displays, gravity back and Slow Falling, Broken only, your own gem.

## Not tested
- Nothing was run in game. No Paper server was started.
- **Not checked in game:**
  - **The float:** that a player floating with gravity off isn't pulled back by the server. I turn their flight on for the float to avoid the anti-fly kick, and give it back after.
  - **The gems:** how the eight circling gems look.
  - **Pickup:** whether a Bottle of Energy can be picked up again in the second before the Pedestal takes it. It's only taken if it's still lying there.
  - **Weather:** the thunderstorm's length.

## In-game test plan
1. `/bliss pedestal activate`. It opens with "The Pedestal Is Now Open".
2. **Repair:**
   - Take a Scratched gem and give yourself a Repair Kit and 5 Bottles of Energy (`/bliss giveitem <you> repairkit`, `... energybottle`).
   - Drop the kit next to the Pedestal. The broadcast appears.
   - Drop a bottle on the heart: "1/5", lightning, a storm. Drop another straight away: it waits 3 s, then counts.
   - After the fifth, stand on the build: 5 green pulses 10 s apart, and your gem goes up 1 each pulse (until Pristine). A friend with a Broken gem gets nothing.
3. **Restoration:**
   - With a Broken gem, drop a Revive Item (`/bliss giveitem <you> revive`) by it, then 5 bottles.
   - Stand on the beacon. You're held, glow and float up. The 8 gems rise and circle you, and your gem climbs to Pristine.
   - The finish: the burst, the knock-back, the sounds and the chat lines. You float down softly. It's the same gem type.
   - Try it with a non-Broken gem: "Only a Broken gem can be restored."
4. **Durability:**
   - Start a ritual, then break the beacon: "durability is 2".
   - Break again at once: "break cooldown!". After 10 s: "durability is 1". Once more: the ritual ends and the Pedestal closes.
5. **Interruptions:** log out mid-restoration, or `/bliss pedestal deactivate`. The gems vanish, and nobody is left floating.

# Gem parity, Phase 2: Life as in Chapter 3

## What changed
Life now plays as Chapter 3's `life.sk`, following your decisions L1 to L4 and S1 to S5. It lives in its own class, `LifePower`. Chapter 3 counted hearts; every amount here is doubled to HP (S4).

**How max health changes now** (S4, B21):
- Every Life effect is its own keyed modifier on top of the player's max as it is now. It is never saved.
- Taking it off gives back exactly the max they had, whatever it was (a 40 HP player stays a 40 HP player). Chapter 3 reset everyone to 10 hearts.
- The same effect again refreshes the timer; it never stacks with itself.
- No Life power takes anyone below 1 heart (`life.min-max-health`).
- Everything comes off on death, logout, rejoin and plugin stop.
- The old code set the player's own max health and restored it later. That is gone, along with the blessing class (`LifeBlessing`).

**Heart Drainer** (Tier 2, left-click, not on anyone, B16):
- Everyone not on your side within the radius loses **2 hearts (4 HP) of max health for 60 s**, **all at once** (B6). Chapter 3 handled one target a minute.
- Mobs count too, as in Chapter 3. Your own side is skipped.
- Radius by energy: **3** at 5+, **2.5** at 4 and 3, **1.5** below.
- Deep-pink rings with smoke grow out to the radius, then the last ring pulses 7 times.
- Cooldown **2:00**, shared with Heart Lock (was 10 blocks, 4 hearts, 20 s, players only).

**Heart Lock** (Tier 2, a hit, shared cooldown):
- The victim's max health is held at the health they have when hit, for **20 s**.
- Only victims whose max is above 3 hearts (6 HP), as in Chapter 3. Mobs count too.
- Your own side: "You cannot cast negative skills on allies!".
- A pink line runs from you to them for a few seconds.
- Was: every hit, players only, 15 s, no cooldown.

**Life Circle** (Tier 2, right-click anywhere but an entity):
- For **30 s**, a ring follows you.
  - Trusted players inside get **+4 hearts (8 HP)** of max health.
  - Anyone else inside gets **−4 hearts**.
  - Leaving the ring takes it off at once.
- Held steadily while they stay inside (B20). Chapter 3 reset everyone every 5 ticks, so hearts flickered.
- Heart-locked players, drained players and players in someone else's circle are left alone, as in Chapter 3.
- Your armour gets +1 durability per piece every 2.5 s (12 times).
- Radius by energy: **3.5** at 4+, **2.5** at 3 and 2, **1.5** at 1.
- Cooldown **3:00** (was 2:00).

**Privilege Precinct** (Tier 2, right-click an entity, new):
- You get **+5 hearts (10 HP)** of max health for **90 s**.
- Every trusted player within the radius of the entity gets **+4 hearts (8 HP)**, unless another Life power already has them.
- Radius **4** at energy 3+, **2** below.
- Pink rings with green sparkles round the entity.
- Shares Life Circle's 3:00 cooldown.
- This and Life Circle replace the old Circle of Life (the steal and the blessing).

**Passives** (S2: Chapter 3's energy for each one):
- **Bonus Saturation** (off hand, energy 3+): any food but golden apples gives half as much saturation again (Tier 1) or double (Tier 2), up to 20. Was +4 for any food, either hand.
- **Bonus Absorption** (off hand, energy 3+, L3): a golden apple gives **Absorption II** for 1 min, an enchanted one **Absorption V** for 1 min, plus full saturation. Was "one level higher" on any absorption, plus the golden carrot bonus; both are gone.
- **Green Thumb** (off hand, energy 2+, new): sneak + right-click a block to bonemeal it. Grass, sand, gravel and moss are skipped, as in Chapter 3.
- **Radiant Fist** (off hand, energy 5+, new): ×2 damage to the undead at Tier 2, ×1.5 at Tier 1, melee or arrows, with a pink puff.
- **Wither Immune** (either hand, energy 4+): wither damage is cancelled. Was any energy, by removing the effect.
- **Armour Unbreaking** (either hand, energy 3+, new): Tier 2 raises every armour piece you carry to Unbreaking III, Tier 1 to Unbreaking I.
- **Regeneration is gone** (L1).

**Vitality Vortex** (ability, off hand): unchanged.
- Sneak + right-click is now Green Thumb, so the Vortex doesn't fire while you're sneaking.
- On cooldown it now says so in chat, as Chapter 3 did.

**Also:**
- The chat lines are Chapter 3's (S5), with "recieved" fixed.
  - Every line can be changed under `life.messages`.
  - Heart Drainer's line says "2 hearts". Chapter 3's "15%" was wrong.
- Lore, gem text and the default ability names are Chapter 3's: Heart Lock, Life Circle, Privilege Precinct.
- The dead Siphon and Tier-2 Life code is removed, with its sound.

## Files
- `LifePower.java` (new):
  - the max-health modifiers and their timers;
  - Heart Drainer, Heart Lock, Life Circle, Privilege Precinct;
  - the passives (Bonus Saturation, Bonus Absorption, Green Thumb, Radiant Fist, Wither Immune, Armour Unbreaking);
  - the rings and the line.
- `LifeMath.java`: rewritten. The routing, the radii by energy, the max-health maths, who a circle takes, the effect timers and the passives' rules.
- `LifeBlessing.java`: deleted (Privilege Precinct and Life Circle replace the blessing).
- `GemListener.java`:
  - Life routing (Tier 2 message, B16, Privilege Precinct on entities);
  - the cooldown lengths;
  - the Vortex's sneak skip and cooldown message;
  - removed: the old Heart Drainer, Heartlock, Circle of Life, heart locks, food and absorption handlers, the Regeneration passive, and the dead Siphon and Tier-2 code.
- `SoulboundGemsPlugin.java`: registers LifePower in place of LifeBlessing; migration 26 (new Life settings, your Vortex settings kept, the circle cooldown 120 → 180, the Siphon sound removed).
- `GemManager.java` (lore, version 23), `GemType.java`, `GemNames.java`, `ConfigGUI.java`, `config.yml`: text, names, settings, cooldowns, sounds.
- Tests:
  - `LifeTest` rewritten (12 tests);
  - `LifeFoodTest` removed (its checks are in LifeTest);
  - `FixesRoundTwoTest`, `AstraTest` and `AuditDecisionsTest` updated.

## Tested
- `mvn -B -o clean package`: 419 tests, 0 failures.
- LifeTest checks:
  - the routing (B16);
  - every radius by energy;
  - the max-health maths: on top of the current max, the 1-heart floor, the lock amount, and the 3-heart rule;
  - who a Life Circle takes;
  - that the timers refresh rather than stack;
  - that every effect is a keyed, unsaved modifier taken off on death, respawn, quit, join and stop;
  - that Heart Drainer hits everyone at once and Heart Lock shares its cooldown;
  - every passive's energy and numbers;
  - the Vortex's drain;
  - config, migration and lore.

## Not tested
- Nothing was run in game. No Paper server was started.
- **Not checked in game:**
  - how the hearts bar looks as the modifiers come and go;
  - Life Circle following you, and the hearts holding steadily at its edge;
  - Green Thumb on every kind of plant;
  - the order of the golden apple's own absorption and the new one (the new one is added a tick later, so it should win);
  - the rings' and the line's look.

## In-game test plan
1. **Heart Drainer:** stand by an untrusted friend and a zombie. Left-click the air with a Tier 2 Life gem at energy 5.
   - Both lose 2 hearts for 60 s. Your friend gets the chat line.
   - A trusted friend next to them keeps theirs.
   - When the time's up, their max is back to what it was.
2. **Heart Lock:** at 2:00 on, wait out the cooldown. Hit the untrusted friend when they're at 7 hearts.
   - Their max stays at 7 hearts for 20 s, then comes back.
   - Heart Drainer is now on the same cooldown.
3. **Life Circle:** right-click the air with a trusted and an untrusted friend nearby.
   - Walk up to each of them. The trusted one gains 4 hearts and the other loses 4, steadily, while inside the ring.
   - Each gets them back the moment they step out.
   - Damaged armour you wear mends slowly. After 30 s it all ends.
   - Cooldown 3:00.
4. **Privilege Precinct:** next cooldown, right-click a cow with your trusted friend beside it.
   - You get 5 more hearts and they get 4, for 90 s.
   - Life Circle shows the same cooldown.
5. **Death and logout:** have someone lose hearts to Heart Drainer, then die or log out. They come back with their normal max.
6. **Off-hand passives:** put Life in your off hand at energy 5.
   - **Bonus Absorption:** eat a golden apple. You get Absorption II for 1 min and full saturation.
   - **Green Thumb:** sneak + right-click a sapling. It is bonemealed. A grass block is not.
   - **Radiant Fist:** hit a zombie. It takes double damage, with a pink puff.
7. **Either hand:** carry iron armour in your inventory. It gets Unbreaking III at Tier 2. A wither skeleton's wither doesn't hurt you at energy 4+.
8. **Vortex:** hold right-click with Life in the off hand (not sneaking). The Vortex fires as before.

# Gem parity, Phase 2: Astra as in Chapter 3

## What changed
Astra now plays as Chapter 3's `astra.sk`, following your decisions A1 to A5 and S1 to S5. It lives in its own class, `AstraPower`; the spectator powers stay in `AstralSpectate`.

**Phasing** (passive): your Astra gem can be anywhere in your inventory.
- **5% of hits at Tier 1, 10% at Tier 2** are cancelled (was 10% / 15%, held gem first).
- You're hidden from everyone for half a second (10 ticks), and nothing can hurt you meanwhile.
- Tier 1 also turns you invisible.
- The purple ring stays.

**Soul Healing and Soul Capture** (A1, new): Astra in your off hand at energy 3+.
- A kill leaves a purple soul for 30 s.
- **Soul Healing:** walk into your own kill's soul.
  - A mob's soul heals 4 HP and 4 saturation.
  - A player's soul heals 8 HP and 10 saturation.
  - It was a flat 4 HP on any kill.
- **Soul Capture:** anyone with Astra in the off hand who walks into a mob's soul takes it in (4 HP, 3 saturation).
  - The last 2 are kept, saved on you.
  - **Sneak + right-click a block within 5** (energy 2+) lets the newest out as a **plain vanilla mob**.
  - Refused inside Pantheon events (the `astral` group); the soul stays stored.

**Dimensional Drift** (ability, off hand, both tiers):
- Chapter 3's invisible, invincible ghost horse (speed 0.243, jump 1.2) for 5 s.
- Each horse jump throws you off, up 1.5 and forward 2.5. You get a new horse when you land.
- You're invisible during the ride. Purple dust trails you.
- No fall damage for 11 s.
- **Sneak ends it early** (cooldown 35 s).
- Cooldown **40 s** (was 45; a Speed IV / Jump IV horse for 7 s).
- Sneak + right-click is now Soul Capture's release, so Drift doesn't fire while you're sneaking.

**Phantom Daggers** (Tier 2, left-click, A2):
- The first click summons **five daggers in a fan in front of you** (Chapter 3's spots), with a "Daggers" boss bar.
- Each click after throws the next, in the order far right, near right, middle, near left, far left, 7 ticks apart.
- A hit:
  - **2.5 HP true damage** (armour ignored) and a small knockback;
  - **+10 s on their gem's disable, stacking**;
  - "X was pierced by Y" if it kills.
- **Your own side is never hit.**
- After the fifth: **1:30**.
- Not all thrown within **50 s**: they go and the cooldown is **4:35**.
- Was: five behind you, 2.5 × 3 through armour, an 8 s disable that didn't stack, Glowing, 8 s linger.

**Unbounded** (Tier 2, A3) is now a **hit on a player** (was a right-click), on the **daggers' cooldown**, and not while the daggers are out.
- The hit is cancelled. You ride inside them (spectator) for **up to 15 s** (was 4 s).
- The ride ends when you sneak, when they get hurt, or when the time runs out. You come out **on them**.
- When you come out, **everyone not on your side within 1 block has their gem disabled 25 s**. You get "You haunted and disabled X's GEM for 25s" for each.
  - Before: your own gem was disabled.
- Cooldown **4:30** from when you come out.
- Hitting a mob shows "You can only unbound on players".
- Never into a player who's in a Pantheon event.

**Astral Projection** (Tier 2, **right-click**, A4; was sneak + right-click):
- **No time limit** by default. The new setting `astra.projection.max-seconds` caps it; 0 is the default, meaning no limit.
- Your body stays where you stood, with a **world border of your own, 100 wide**, round it.
- Blindness when your head is inside stone, grass, dirt or cobblestone.
- A purple puff shows where you are every 2 s.
- **Right-click an entity:** "Tagged X", and it glows for 20 s.
- **Spectate a player = Spook:**
  - Darkness 10 s and the warden's "closer" sound for them;
  - their gem is disabled 10 s;
  - you're back in your body (2:30).
  - Your own side can't be spooked.
- **Left-click** (or sneak) takes you back (2:00).
- **A hit on your body pulls you back** (2:30). It no longer passes the damage to you.
- 3:45 cooldown while you're out.
- Was: 10 s, 48 blocks, tags of up to 3 players (6 s lock), 60 s.

**Astral Void** (Tier 2, **right-click an entity**, A5; was right-click anywhere):
- Shares Projection's cooldown, **2:30**.
- It leaves a **zone of 7 at that spot for 2 minutes**: every player not on your side inside it keeps their gem disabled, refreshed every 2 s.
- A purple dome marks the zone.
- Was: a 20 s disable once, radius 10 round you, 120 s.

**Other changes:**
- **Chat:** Chapter 3's lines in `astra.messages`, its "ockSpooked" typo fixed. Also the Tier 2 line on a Tier 1 click.
- **HUD:** daggers / Unbounded, Drift, Projection / Void, each with its own shared timer.
- **Config:**
  - the `astra:` section is rebuilt;
  - new cooldowns: `daggers-unused` 275, `unbounded` 270, `projection-return` 120, `projection-spook` 150, `projection-hit` 150, `drift-early` 35;
  - changed cooldowns: `projection` 60 → 225, `void` 120 → 150, `drift` 45 → 40;
  - new sounds: tag, soul-capture, soul-release, haunt;
  - balance migration 25.
- **Lore:** Chapter 3's power lines with their triggers (lore version 22).

## Files
- `AstraPower.java` (new): Phasing, the souls, Drift, Daggers, Unbounded's hit and haunting, Projection's and Void's cooldowns, the Void zone.
- `AstraMath.java`: rewritten. Chapter 3's routing, phasing chance, front fan and throw order, the daggers' bar, the stacking disable, the projection cooldown by how it ended, the haunting rule, the soul store.
- `AstralSpectate.java`:
  - no time limit (optional cap), the personal border, Blindness, the purple puff;
  - tagging, Spook, the return on a left-click (or sneak);
  - the body hit pulls you back;
  - Unbounded 15 s, ends when its host is hurt, comes out on them;
  - hands the cooldowns to AstraPower.
- `SpectatorSessions.java`: the RETURN, SPOOK and HOST_HIT ways out; Unbounded comes out on the target.
- `GemListener.java`:
  - Astra routing;
  - the cooldown lengths;
  - a flat cooldown helper and the stacking gem disable;
  - the HUD;
  - removed: the old daggers, Drift, Unbounded, Void and Phasing code, and the old Soul Healing.
- `EventBlock.java`: `soul-release` joins the `astral` group.
- `SoulboundGemsPlugin.java`: registers AstraPower (the daggers' own task moved into it); migration 25.
- `GemManager.java`, `GemType.java`, `config.yml`: lore, text, settings, messages, sounds.
- Tests:
  - `AstraTest` rewritten (13 tests);
  - `AstraDaggerTest`, `FixesRoundOneTest`, `FixesRoundTwoTest`, `AuditDecisionsTest`, `AuditFixesTest` and `BalanceConfigTest` updated.

## Tested
- `mvn -B -o clean package`: 421 tests, 0 failures.
- AstraTest checks:
  - the routing and the phasing chances;
  - the front fan and its throw order;
  - the daggers' 50 s bar and the stacking disable;
  - each way out of Projection and the cooldown it leaves;
  - which ways out of Unbounded haunt;
  - the 2-soul store, newest first;
  - the border leash;
  - every way out of spectator restoring the game mode once;
  - the wiring (refusals before cooldowns, shared cooldowns, trust, B16);
  - config, cooldowns, migration and lore.

## Not tested
- Nothing was run in game. No Paper server was started.
- **May not work, needs a check in game:**
  - **Right-click on an entity while projected (the tag):** I couldn't confirm that Paper passes a spectator's entity right-click to plugins.
  - **The left-click return:** a spectator may not send left-clicks at all. Sneaking also brings you back, as a fallback.
- **Not checked in game:**
  - **Phasing:** the hide and show of a phasing player, including the tab list blinking.
  - **Drift:** the ghost horse's re-mount and jump.
  - **Daggers:** the front fan's look and the throws.
  - **Unbounded:** ending when its host is hurt.
  - **Projection:** the personal border.
  - **Astral Void:** the dome.
  - **Souls:** pick-up at 1 block.
  - **Haunting:** the 1-block radius.

## In-game test plan
1. **Phasing:** carry a Tier 2 Astra gem anywhere and take about 30 hits. Around 3 should be dodged; you vanish for half a second each time.
2. **Souls:** put Astra in your off hand at energy 3+ and kill a zombie.
   - A purple soul stays for 30 s. Walk into it: you heal, and the zombie is stored.
   - Kill two cows and walk into both. Sneak + right-click a block: a cow comes out, then the other, then nothing.
3. **Drift:** hold right-click with Astra in the off hand.
   - You ride an invisible horse for 5 s. Jump: you fly up and forward, and a new horse comes when you land.
   - Sneak to stop. The cooldown is 35 s; if you let it run out, 40 s.
4. **Daggers:**
   - **Summon:** left-click the air. Five daggers appear in front of you with a boss bar.
   - **Throw:** click five more times at a friend not on your side. Each hit takes 2.5 HP through armour, and their disable grows by 10 s each time. Cooldown 1:30.
   - **Unused:** summon again and wait 50 s. They go; cooldown 4:35.
5. **Unbounded:** hit an untrusted friend with the gem.
   - **Ride:** you're inside them. Have someone hit them: you pop out on them, and their gem is disabled 25 s.
   - **Cooldown:** 4:30. Hitting a mob says "You can only unbound on players".
6. **Projection:** right-click the air.
   - **Border:** your body stays and a border appears 50 blocks out.
   - **Tag:** right-click a mob; it glows.
   - **Spook:** left-click-spectate a friend. They get Darkness and a disabled gem; you're back with 2:30.
   - **Return:** project again and left-click (or sneak) to return: 2:00.
   - **Body hit:** project again and have someone hit your body: you're pulled back, unhurt.
7. **Void:** right-click a mob.
   - **Zone:** a purple dome stays there 2 minutes. Friends not on your side who walk in have their gems disabled while inside.
   - **Shared cooldown:** Projection now shows Void's 2:30.

# Gem parity, Phase 2: Puff as in Chapter 3

## What changed
Puff now plays as Chapter 3's `puff.sk` and `bliss.sk`, following your decisions P1 to P3 and S1 to S5. It lives in its own class, `PuffPower`.

**Passives:**
- Fall-damage immunity, Sculk Silence and Crop Tramp-Less are unchanged.
- **Power and Punch on every bow in your inventory** (was: the bow in your hand only):
  - Tier 2: Power V at energy 5+, IV at energy 4; Punch II at energy 4+, I at energy 3;
  - Tier 1: Power III / II at energy 5+ / 4; Punch I from energy 3.
- **The combo float is removed** (P3).

**Double Jump** (the ability; a double-tap of jump in the air, or your off-hand hold):
- You go where you look with an upward 1.8 (Chapter 3), a cloud trail behind you.
- The 5 s cooldown **starts when you land**.
- Chat: "You have used Double Jump! Now on cooldown for 5 seconds".

**Breezy Bash, the hit** (Tier 2, a melee hit with the gem in your main hand):
- One tick later they're thrown up hard (6), and 0.95 s later slammed down (9). The fall does the damage.
- A white and smoke line from you to them; both of you get Chapter 3's lines (its "Breazy" typo fixed).
- Cooldown 1:15, **shared with the group version** (S3). Was: its own 8 s, and a gentler 1.8 up / 2.5 down.
- Trusted players: the ally line, no cooldown.

**Breezy Bash, the group version** (Tier 2, left-click, not on anyone, so a hit is the other one: B16):
- Everyone not trusted within 4 blocks (3.5 / 2.5 / 2.5 / 1.5 at lower energy) is thrown up 1 and away from you at 3. **No damage** (P2).
- White and smoke rings grow out from you. The shared 1:15 cooldown (was 60 s, radius 6, 2 × 3 HP).

**Dash** (Tier 2, right-click, P1):
- Chapter 3's velocity: where you look × 3.5; looking up, a rise of 2.85; on the ground, a low skim (0.35).
- For 2 s after, everyone not trusted within 2.5 blocks is hit **once** (B5): players take 2 HP true damage, mobs 2.5. A totem pops; the kill is yours.
- Cooldown 45 s (was 40). Was: a fixed 16-block dash with 3.7 × 3 armour-piercing contact damage.

**Chat:** Chapter 3's lines in `puff.messages`; the Tier 2 line on a Tier 1 click.

**Config:**
- New `puff:` keys (double-jump, breezy-bash, dash, messages). `abilities.dash`, `abilities.breezy-bash` and `puff.combo` are removed.
- `cooldowns.bash` 60 → 75, `cooldowns.dash` 40 → 45.
- Balance migration 24.

**Lore:** Chapter 3's power lines with their triggers; the combo line is gone (lore version 21).

## Files
- `PuffPower.java` (new): bow enchants, Double Jump, both Breezy Bashes, Dash, line and rings.
- `PuffMath.java`: now Chapter 3's Power and Punch levels, the group radius and the dash velocity; the old dash, wind-blast and combo maths removed (the Double Jump flight checks are kept).
- `GemListener.java`: Puff routing (B16 for the group bash), Double Jump hands off to PuffPower, a helper for a cooldown's seconds; the old passive, combo, Breezy Bash, wind blast and dash code removed.
- `SoulboundGemsPlugin.java`: registers PuffPower; migration 24.
- `GemManager.java`, `GemType.java`, `config.yml`: lore, text, settings, messages.
- Tests: `PuffTest` rewritten; `FixesRoundOneTest`, `RoundThreeTest` (the old hit-cooldown and dash-damage tests removed) and `AuditDecisionsTest` updated.

## Tested
- `mvn -B -o clean package`: 416 tests, 0 failures (the old dash, wind-blast and combo tests were replaced by the new PuffTest).
- PuffTest checks:
  - Power and Punch by tier and energy;
  - the group radius by energy;
  - the dash velocity (ground skim, looking up, in the air);
  - one hit per target, the damage, the shared cooldown, the ally rule, no group damage, Double Jump's landing cooldown;
  - routing, config, messages, lore and migration.

## Not tested
- Nothing was run in game. No Paper server was started.
- Not checked in game:
  - how high the hit's throw goes (6 up is more than the client accepts in one go, so players may be capped lower than mobs);
  - the dash's feel at × 3.5, and its contact hits;
  - the group bash's push;
  - the landing check for Double Jump's cooldown;
  - the bow enchants across the inventory.

## In-game test plan
1. Hold a Tier 2 Puff gem at energy 5 with two bows in your inventory: both get Power V and Punch II.
2. Double Jump: jump, then press jump again in the air. You fly forward and up with a cloud trail. You can't jump again until 5 s after you land.
3. Breezy Bash (hit): hit an untrusted friend. They shoot up, then slam down and take fall damage. Both of you see the chat lines; a white line joins you.
4. Group Breezy Bash: after 1:15, left-click the air near two friends, one trusted. The untrusted one is thrown up and away, unhurt; the trusted one stays.
5. Dash: right-click looking ahead. You burst forward low; an untrusted friend you pass loses 2 HP once. Look up and dash: you rise. Cooldown 45 s.

# Gem parity, Phase 2: Wealth as in Chapter 3

## What changed
Wealth now plays as Chapter 3's `wealth.sk` and `bliss.sk`, following your decisions W1 to W3 and S1 to S5. It lives in its own class, `WealthPower`.

**Passives** (gem in either hand):
- Luck I, and Hero of the Village I (Tier 1) or II (Tier 2). Luck no longer goes to II at Tier 2.
- From energy 3, on your **whole inventory** (W1):
  - Mending on tools, swords and armour (with a Tier 1 gem in your main hand, shields and elytra too, as in Chapter 3);
  - Looting III on swords;
  - Fortune III on pickaxes and axes (not on Silk Touch ones).
- The old "main-hand tool only, gem in the off hand" enchanting is gone.

**Off-hand passives** (the gem in your off hand):
- **Bonus Ores:** any ore (not ancient debris) has a 25% chance to drop a second set. Was: every 3rd ore doubled. Silk Touch never doubles (B9).
- **Extra EXP:** all the XP you get is doubled. Was: a 15% chance of a few bonus orbs from ores.
- **Durability Chip:** a critical or sprinting hit takes 2 durability from each of their armour pieces. Never your trusted players. The old "repair your own armour on hit" is gone.
- **Double Debris** (Tier 2): breaking ancient debris drops 2 netherite scrap. The old furnace version and Chapter 3's furnace duplication (B8) are not used.

**Pockets** (off hand, held right-click, kept as your hold):
- Now a 3×3 dropper window, as in Chapter 3, still saved.
- **No cooldown** (was 10 s), as in Chapter 3.

**Unfortune** (Tier 2, a melee hit with the gem in your main hand):
- For 40 s, each of their melee hits, clicks and bow shots has a 33% chance to fail, with an anvil clunk only they hear. An unlucky mob misses too.
- They get a draining green "Unfortunate" boss bar; a green and smoke line runs from you to them for 3 s.
- Cooldown 1:10, shared with Item Lock (S3).
- Trusted players are spared and you get the ally line (W3).
- Was: every hit, no cooldown, 15 s, 50%.

**Item Lock** (Tier 2, left-click, not on anyone, so a hit is Unfortune: B16):
- Everyone within 2 blocks who isn't trusted (W3) has their **held item** locked for 30 s (W2): with it in hand they can't click, eat, break blocks or attack. The item shows the vanilla cooldown sweep.
- Gems are never locked. A green "Item Lock" boss bar; green and happy-villager rings.
- The shared 1:10 cooldown. Everyone is handled at once (B6).
- Was: radius 10, consumables only, 10 s, 2:00.

**Rich Rush** (Tier 2, right-click, not at an entity):
- 5 minutes: ores drop a second set (Silk Touch: no, B9) and mobs you kill drop their loot twice (not players, mules, donkeys, llamas or foxes). Haste II for 150 s.
- Cooldown 10:00 (was 5:00). Was: 8 minutes, Haste I, ores only.

**Amplification** (Tier 2, **right-click a player or mob**; was sneak + right-click):
- You and your trusted players within 2.5 blocks of what you clicked get +1 to their top enchant levels for 50 s (Chapter 3's list: e.g. Sharpness 3–5, Protection 3–4, Efficiency 5, Fortune 3, Power 4–5, Mending; anything lower or not listed is left alone). It still always comes back off (B7).
- It shares Rich Rush's cooldown and sets it to 3:00 (was its own 4:00).

**B16 for every left-click power so far:** a left-click aimed at a living thing within 4 blocks is a hit, so it no longer also fires Nullify (Strength), Item Lock (Wealth) or a new Fireball charge (Fire). Right-clicking at an entity no longer also fires Rich Rush.

**Fire lore fix:** the Fire commit bumped the lore version but left the old power lines. Fire's lore now shows Chapter 3's lines with their triggers, and Fireshot at both tiers.

**Chat:** Chapter 3's lines in `wealth.messages`; the Tier 2 line on a Tier 1 click.

**Config:**
- The `wealth:` section is rebuilt with Chapter 3's keys.
- `cooldowns.itemlock` 120 → 70, new `cooldowns.unfortunate: 70`, `cooldowns.richrush` 300 → 600, `cooldowns.amp` 240 → 180, `cooldowns.pockets` 10 → 0.
- New sound `wealth.unfortunate`.
- Balance migration 23. The `/config` Wealth page gains the Unfortune cooldown.

**Lore:** Chapter 3's power lines with their triggers (lore version 20).

## Files
- `WealthPower.java` (new): passives, Bonus Ores, Extra EXP, Durability Chip, Double Debris, Unfortune, Item Lock, Rich Rush, Amplification's trigger, boss bars, line and rings.
- `WealthMath.java` (new): Amplification's table, ores, double-loot mobs, which items get which enchant.
- `Amplification.java`: cast round the clicked entity with Chapter 3's radius and time; only the listed levels go up.
- `GemListener.java`:
  - Wealth routing; `aimingAtEntity` (B16) for Strength, Fire and Wealth;
  - cooldown fallbacks; the HUD; Pockets as a dropper;
  - the old Wealth code removed (passive enchants, Unfortunate, Item Lock, Rich Rush, ores, debris smelting, the consumable lock).
- `SoulboundGemsPlugin.java`: registers WealthPower; migration 23.
- `GemManager.java`: Fire and Wealth lore, version 20.
- `GemType.java`, `ConfigGUI.java`, `config.yml`: text, settings, messages, sound.
- Tests: `WealthTest` extended for Chapter 3; `FireTest`, `StrengthTest`, `SpeedTest` updated.

## Tested
- `mvn -B -o clean package`: 431 tests, 0 failures.
- WealthTest checks:
  - Amplification's table (which levels rise, which don't) and the revert;
  - ores, double-loot mobs, mendable and Fortune items;
  - the routing, both shared cooldowns, the trust rules, Silk Touch, the energy threshold, Extra EXP and the Durability Chip condition;
  - the config, messages, lore and migration.

## Not tested
- Nothing was run in game. No Paper server was started.
- Not checked in game:
  - the 33% failures and the anvil sound;
  - the item lock (clicks, eating, breaking, attacking) and its cooldown sweep;
  - double ore and mob drops; Extra EXP; Durability Chip on crits and sprint hits;
  - Amplification's levels and their revert after 50 s;
  - `getTargetEntity(4)` as the B16 test for a hit;
  - the boss bars, the line and the rings; the dropper Pockets window.

## In-game test plan
1. Hold a Tier 2 Wealth gem at energy 5 with an iron sword and a diamond pickaxe in your inventory. Both gain Mending; the sword Looting III, the pickaxe Fortune III. You have Luck and Hero of the Village II.
2. Gem in your off hand: mine iron ore about 20 times. About a quarter drop twice. Kill a zombie: twice the XP. Break ancient debris: 2 scrap.
3. Sprint-hit a friend in iron armour: each piece loses 2 durability.
4. Unfortune: hit an untrusted friend with the gem in your main hand. Both get the chat lines; they get the "Unfortunate" bar. For 40 s about a third of their hits and clicks fail with an anvil clunk.
5. Item Lock: after the cooldown, stand within 2 blocks of the friend holding a sword and left-click the air. Their sword can't attack or be used for 30 s; switching to another item works.
6. Rich Rush: right-click the air. Haste II. Mine coal: it drops twice. Kill a cow: double loot. Cooldown 10:00.
7. Amplification (separate cooldown test: use it before Rich Rush): right-click a trusted friend with Sharpness V. Their sword shows Sharpness VI for 50 s, then V again.
8. Pockets: gem in your off hand, hold right-click: a 3×3 window. Put items in, close, reopen: they're still there. No cooldown.

# Gem parity, Phase 2: Fire as in Chapter 3

## What changed
Fire now plays as Chapter 3's `fire.sk` and `bliss.sk`, following your decisions F1 to F6 and S1 to S5. It lives in its own class, `FirePower`.

**Passives:**
- Fire Resistance from energy 2 (gem in either hand).
- **No more auto Flame or Fire Aspect** on your weapons (F6).
- **Autosmelt** (F2): every 15 s, with the gem in either hand at energy 5, your **inventory's** raw iron, gold and copper, raw mutton, beef and porkchop, sand and ancient debris turn into what a furnace makes of them (up to 128 of each, each time). The old "drops come out smelted when you mine" is gone.
- **Flamestrike** (F1, gem in your off hand, energy 3+): 15% of your melee hits set the victim alight for 8 s. Never your trusted players. The old reversed version (attackers of a Fire holder burned) is gone.
- **Fireshot** (F1, gem in your off hand, energy 4+): 15% of your arrows fly burning.

**Fireball** (Tier 2, F5):
- Left-click: "Charging 🧨fireball". A "Fireball Power" boss bar fills and a fire charge floats behind your head.
- The charge grows 2.77% a second (about 36 s to full), or 4.66% standing on obsidian, fire, lava, netherrack or magma (about 21.5 s).
- If the gem leaves your hands, the charge is dropped with no cooldown.
- Left-click again: a large fireball flies at Chapter 3's speed. Cooldown 2:30 (was 2:00).
- Where it lands it explodes with power 3 to 8 by charge, breaking blocks and leaving fire.
- The blast's own damage is replaced: every untrusted mob or player caught in it takes **true damage once**, 3 to 11 HP by charge (Chapter 3's 1.5 to 5.5 hearts, doubled to HP; armour doesn't help, a totem pops). You and your trusted players are never hurt.
- Death message: "X ate a fireball from Y".

**Meteor Shower** (Tier 2, a melee hit with the gem in your main hand, not while charging):
- 60 meteors fall on them, one every half second, from 10 blocks up (±2 sideways).
- Each is a small blast (1.85) that breaks no blocks and sets no fire. It never hurts you, your trusted players or a Blur clone.
- It stops if they die. While it rains, nobody can break blocks within 13 blocks of them.
- It **shares the Fireball's cooldown** and sets it to 1:45 (S3).
- Both of you get Chapter 3's lines. A trusted player gets the ally line instead.
- Death message: "X was caught in Y's meteor shower".

**Cozy Campfire** (Tier 2, right-click a block, F3):
- A **soul** campfire appears on top, if that spot is open air.
- For 7.5 minutes, with a countdown above it, it heals you and your trusted players inside **4 HP a second**, and gives food while you aren't full.
- Radius 5.5 at energy 5+, then 5 / 4 / 3 / 2. An orange ring shows the edge.
- Up to 4 at once; a fifth replaces your oldest. Breaking one ends it, with no drops.
- Cooldown 1:00 (was 3:00). The old version burned untrusted players inside; Chapter 3 doesn't.

**Crisp** (gem in your off hand, held right-click, F4: Chapter 3's numbers, your land engine):
- 18 s of burning ground within 5 blocks, with an orange and flame ring.
- Mobs inside take 3 HP every 4 ticks.
- Players inside (not trusted) are "crisped": they lose 1 food every 3 s, and if they die there of anything with no attacker (fire, lava, a fall), the death is yours ("X was set ablaze by Y").
- Anything that drops inside comes out smelted (the autosmelt list plus cobblestone and cobbled deepslate) (B12).
- The land engine is kept: patches, fire, lava pits, steam. It now cools back after 18 s (was 30) so it ends with Crisp.
- The cooldown is 30 s, starting when Crisp ends (was 15 s from the start).

**Chat:** Chapter 3's activation, affected, ally, Tier 2 and cooldown lines, in `fire.messages`. The Tier 2 line is now at most once a second (also for Strength), so a Tier 1 gem in your hand while mining doesn't spam it.

**Config:**
- The `fire:` section is rebuilt with Chapter 3's keys. The old fireball charge, model and explosion settings are gone.
- `cooldowns.fireball` 120 → 150, new `cooldowns.meteor: 105`, `cooldowns.cozy` 180 → 60, `cooldowns.crisp` 15 → 30.
- Balance migration 22: an old `fire:` section is replaced, keeping your Crisp land settings.
- The `/config` Fire page gains the Meteor Shower cooldown.

**Lore:** Chapter 3's power lines with how each is triggered (lore version 19).

## Files
- `FirePower.java` (new): passives, Autosmelt, Flamestrike, Fireshot, Fireball, Meteor Shower, Cozy Campfire, Crisp's timer, damage and drop smelting.
- `FireMath.java` (new): the charge, power and true-damage bands, Cozy's radius, the smelt tables.
- `GemListener.java`:
  - routing: left is Fireball, right on a block is Cozy, off hand is Crisp;
  - a cooldown helper that adds a power's duration (Crisp); new fallbacks (fireball 150, meteor 105, cozy 60, crisp 30); the HUD;
  - the old Fire code removed: fireball charge and blast, meteors, campfires, Crisp, the drop autosmelt, the auto Flame / Fire Aspect, the reversed Flamestrike.
- `GemChat.java`: a death tag that only counts when nothing else killed them (Crisp); the Tier 2 line throttled.
- `FluxPower.java`: `trueHit` is shared with the Fireball.
- `SoulboundGemsPlugin.java`: registers FirePower; migration 22.
- `GemManager.java`, `GemType.java`, `ConfigGUI.java`, `config.yml`: lore, text, settings, messages.
- Removed: `FireballCharge.java`, `FireballLook.java`, `SmeltMath.java`, `FireballLookTest.java`.
- Tests: `FireTest` rewritten for Chapter 3 (the Crisp land tests kept); `FixesRoundTwoTest`, `FluxTest`, `AuditDecisionsTest` updated.

## Tested
- `mvn -B -o clean package`: 429 tests, 0 failures.
- FireTest checks:
  - the charge rates, the power and true-damage bands;
  - Cozy's radius by energy;
  - both smelt tables against the config;
  - the cooldowns, messages and config keys;
  - the routing, the wiring and the removal of the old Fire code;
  - the energy thresholds, the shared cooldown, Crisp's cooldown from its end and the blast rules.

## Not tested
- Nothing was run in game. No Paper server was started.
- Not checked in game:
  - the fireball's flight at speed 4, its blast and the true damage;
  - meteors falling and their blasts sparing you;
  - the campfire's healing, ring and countdown;
  - Crisp's mob damage, hunger, death credit and drop smelting;
  - the inventory autosmelt;
  - the boss bar and the fire charge behind your head.

## In-game test plan
1. Hold a Tier 2 Fire gem at energy 5. You have Fire Resistance. Your sword does **not** get Fire Aspect.
2. Autosmelt: carry raw iron and raw beef with the gem in a hand. Within 15 s they become iron ingots and steak.
3. Fireball: left-click. The chat line, the "Fireball Power" bar and the fire charge behind your head appear.
   - Stand on netherrack: it fills faster.
   - Swap the gem out of your hands: the charge is dropped, no cooldown.
   - Charge again and left-click: the fireball flies, explodes and leaves fire. A friend caught in it (untrusted) loses 3 to 11 HP regardless of armour, once. You aren't hurt.
4. Meteor Shower: after the cooldown, hit an untrusted friend with the gem in your main hand.
   - Meteors fall on them for 30 s. Neither of you can break blocks near them. You aren't hurt by them.
   - Hit a trusted player: only the ally line.
5. Cozy Campfire: right-click the ground. A soul campfire with a countdown and an orange ring.
   - Stand in it hurt: you heal 2 hearts a second. An untrusted friend doesn't.
   - Place 5: the oldest goes. Break one: no drop.
6. Crisp: gem in your off hand, hold right-click.
   - The ground burns for 18 s, then cools back. Zombies inside take damage.
   - A friend standing in it gets hungry; kill a cow there: cooked beef drops.
   - The cooldown (30 s) starts when it ends.

# Gem parity, Phase 2: Strength as in Chapter 3

## What changed
Strength now plays as Chapter 3's `strength.sk` and `bliss.sk`, following your decisions ST1 to ST3 and S1 to S5.

**Passives** (gem in either hand):
- Strength I from energy 2, at both tiers.
- Sharpness on **every** sword and axe in your inventory:
  - Tier 2: V / IV / III at energy 5+ / 4 / 3;
  - Tier 1: II from energy 4, else I.
- **Bloodthorns is off**, as in Bliss (ST1). The low-health damage bonus is gone.
- `passives.strength-level` is removed.

**Frailer** (Tier 2, a melee hit with the gem in your main hand):
- Clears **all** of the victim's effects, then gives Weakness I for 20 s.
- The victim gets a draining red "Frailer" boss bar.
- A red and smoke line runs from you to them for 3 s.
- Cooldown 1:30. It shares its cooldown with Nullify (S3).
- Hitting a trusted player shows the ally line.
- The old armour-cut (+20% damage taken) is gone.

**Nullify** (Tier 2, left-click, not on anyone, so a hit is Frailer: B16):
- Everyone within 5 blocks who isn't trusted, players and mobs, loses every effect.
- Players can't drink, splash or linger potions for 30 s and get a "Nullify" boss bar.
- The radius is 4.5 at energy 4 and 3.5 at energy 3.
- Cooldown 2:00, the shared one. Red-and-smoke rings spread out from you.
- Everyone is handled at once (B6 fixed).

**Chad Strength** (Tier 2, both versions share 2:30):
- Right-click: for 60 s, three dots in front of you fill from smoke to red, one per **critical** hit. After 3 crits, your next hit deals double, and it starts again.
- Right-click a player or mob: the group version. For 60 s, you and your trusted players within 4 blocks of them each have a dot above the head. After **8** crits, the next hit deals double.

**Correction to GEM-PARITY.md:**
- I wrote that Chad made "hits 1–3 critical". In Skript, `hit is critical` is a *test*, not an effect.
- So Chapter 3 counts your real crits (jump hits) and then doubles the next hit. That's what is built now.

**Bounty Hunter** (ST2):
- Your board and item provenance are kept.
- The cooldown is now 3:00 (was 35 s), starting when a hunt begins.
- **Every item you offer comes back to you** (Chapter 3 destroyed them: B17).
- Because the items come back, a running hunt can't be extended ("You're already hunting them.").

**ST3:** Rar's alternative Strength is not ported.

**Chat:**
- Chapter 3's activation, affected, ally, Tier 2 and cooldown lines, in `strength.messages`.
- The Tier 2 line appears when a Tier 1 gem is left- or right-clicked.

**Config:**
- New `strength:` section.
- `cooldowns.chad` 120 → 150, new `cooldowns.frailer: 90`, `cooldowns.bounty` 35 → 180.
- Balance migration 21.
- The `/config` Strength page shows the Frailer cooldown in place of Strength Level.

**Lore:** Chapter 3's power lines with how each is triggered (lore version 18).

## Files
- `StrengthPower.java` (new): passives, Frailer, Nullify with its potion block, both Chad Strengths, boss bars.
- `StrengthMath.java` (new): Sharpness levels, Nullify's radius, the Chad crit counter.
- `GemListener.java`:
  - routing: left is Nullify, right is Chad, right on an entity is group Chad;
  - cooldowns and the shared-cooldown helper, the HUD;
  - the old Bloodthorns, Frailer, Nullify and Chad code removed.
- `BountyHunt.java`: items always returned, no extending.
- `SoulboundGemsPlugin.java`: registers StrengthPower; migration 21.
- `GemManager.java`, `GemType.java`, `ConfigGUI.java`, `config.yml`, `SOUNDS.md`: lore, text, settings, the new Frailer sound.
- Tests:
  - new `StrengthTest`;
  - `BountyTest`, `SpeedTest` and `FixesRoundOneTest` updated (the old Strength visuals test is removed).

## Tested
- `mvn -B -o clean package`: 430 tests, 0 failures.
- StrengthTest checks:
  - Sharpness levels;
  - Nullify's radius;
  - the crit counter (3 solo, 8 group, double after);
  - the shared cooldown, routing, config, messages, lore and migration;
  - Bounty returning items.

## Not tested
- Nothing was run in game. No Paper server was started.
- Not checked in game:
  - the boss bars;
  - potion blocking;
  - crit detection (`isCritical`);
  - the dots, the line and the rings;
  - Bounty item return.

## In-game test plan
1. Hold a Tier 2 Strength gem at energy 5.
   - Every sword and axe in your inventory gets Sharpness V. You have Strength I.
2. Frailer: drink Speed, then let a friend hit you with Tier 2 Strength in their main hand.
   - Speed is gone, you have Weakness, and a "Frailer" bar drains over 20 s.
   - The friend sees the chat line and the red line.
   - Their next hit within 1:30: the cooldown line (once a second at most).
3. Nullify: after the shared cooldown, left-click the air next to two friends, one trusted.
   - The untrusted one loses their effects and can't drink or throw potions for 30 s.
   - The trusted one is untouched.
4. Chad: right-click the air.
   - Three smoke dots ahead of you.
   - Land 3 jump-crits: all red. The next hit does double damage.
5. Group Chad: right-click a trusted friend. Both of you get a dot overhead. After 8 crits, a double hit.
6. Bounty: open the board, pick a player and offer items they owned.
   - The hunt begins and **all items come back**.
   - Offering again while it runs: "You're already hunting them."
   - Cooldown 3:00.

# Gem parity, Phase 2: Speed as in Chapter 3

## What changed
Speed now plays as Chapter 3's `speed.sk` and `bliss.sk`, following your decisions SP1 to SP4 and S1 to S5.

**Passives** (gem in either hand; Chapter 3's energy thresholds, S2):
- Speed I, or Speed II at Tier 2, from energy 2.
- Dolphin's Grace from energy 4, with any boots (SP2).
- Efficiency on **every** tool in your inventory, not just the one in your hand:
  - Tier 2: V / IV / III / II at energy 5+ / 4 / 3 / 2;
  - Tier 1: II, or I at energy 2.
- Soul Speed on every pair of boots:
  - Tier 2: III / II / I at energy 5+ / 4 / 3;
  - Tier 1: I from energy 3.
- Off hand: a yellow swim trail behind you, unless your boots have Depth Strider.
- `passives.speed-level` is removed. The level now comes from the tier.

**Thunder Step** (off hand, held right-click; renamed from "Thunderstep", and the old name still translates):
- Swaps places with whatever living thing you look at, up to 20 blocks away. You keep your facing.
- With nothing to swap with, it pushes you forward at 1.5.
- It never swaps with a player in an event, a spectator or a Blur clone.
- Cooldown 33 s. There is no "a hit cuts 8 s" (SP3).
- New Chapter 3 sound (breeze death and warden impact), a cloud ring and a spark line.

**Blur** (Tier 2, left-click; SP1):
- Left-click arms Blur: "Your next hit will inflict Blur!".
- Your next melee hit within 5 s brings four clone strikes, 5 ticks apart, at Chapter 3's four spots round the target:
  - left;
  - right and up;
  - front-right;
  - behind and up.
- The strikes deal 2, 2, 3 and 2 HP. That is final damage, and armour counts. Each strike knocks the target back.
- The clones are your existing Citizens clones, with the armour-stand fallback. Sparks link one clone to the next.
- Hitting a trusted player shows the ally line and keeps Blur armed.
- If you wait too long: "Blur Unreadied, You took too long" (B19 fixed).
- Cooldown 1:30, starting on the hit.
- Death message: "<victim> couldn't keep up with <killer>".

**Speedy Storm** (Tier 2; SP4, both versions share a 2:30 cooldown):
- Right-click starts 20 s of real lightning, one bolt a second, within 5 blocks of where you stood:
  - a bolt that hits you does no damage and gives you Speed VI for 12 s;
  - trusted players and clones are never hurt;
  - anyone else takes vanilla lightning damage and is stunned for 3 s.
- The storm's bolts start **no fires**, on blocks or on anyone.
- Right-clicking a player or mob starts the group version: attack speed 6 for 30 s for you and your trusted players within 4 blocks.

**Chat (S5, new shared GemChat)**
- Chapter 3's lines for activation, "affected by", the ally refusal, the Tier 2 refusal and the cooldown. The cooldown line appears only when you try a power on cooldown, at most once a second.
- Every line is in `speed.messages` and can be edited.
- Strength, Fire and the other gems will use the same GemChat.

**Removed:**
- the old clone-per-hit Blur;
- the cursor strike with 3 charges and stacking Slowness;
- the 5-block dash;
- `ChargePools`, `StormMath` and their tests.

**Config:**
- New `speed:` section with every number and message.
- `cooldowns.thunderstep` 15 → 33, `cooldowns.storm` 120 → 150, and new `cooldowns.blur: 90`.
- `abilities.blur` keeps only `clone-type`. `abilities.storm` and `abilities.thunderstep` are removed.
- Balance migration 20 moves old configs once and keeps your clone-type.

**Elsewhere:**
- The lore has Chapter 3's tagline, "BECOME A BLUR". It shows how to trigger each power, and Dolphin's Grace and Soul Speed drop off at low energy as in Chapter 3 (lore version 17).
- `/config` Speed page: Blur, Speedy Storm and Thunder Step cooldowns.

**Known:**
- The storm uses real bolts, so clients still hear vanilla thunder. That can't be avoided with real lightning.
- As in Chapter 3, a bolt can still turn a creeper charged or a pig into a zombified piglin.

## Files
- `SpeedPower.java` (new): every Speed passive and power.
- `SpeedMath.java` (new): the passive levels, Blur's spots and damage.
- `GemChat.java` (new): Chapter 3 chat lines, the cooldown line, death messages.
- `GemListener.java`: the routing (left arms Blur, right is the storm, right on an entity is the group storm, off hand is Thunder Step), cooldowns, the HUD, `cooldownLeft`/`cooldownStart` for gem classes, and the old Speed code removed.
- `BlurClones.java`: `strikeAt`, with the old per-hit `strike` removed.
- `BlurMath.java`: only `cloneType` and `yaw` remain.
- `SoulboundGemsPlugin.java`: registers GemChat and SpeedPower; migration 20.
- `GemManager.java`, `GemType.java`, `GemNames.java`, `ConfigGUI.java`: lore, text, the name, the /config page.
- `config.yml`, `SOUNDS.md`: the Speed section, cooldowns and sounds.
- Removed: `ChargePools.java`, `StormMath.java`.
- Tests:
  - new `SpeedTest`;
  - removed `BlurTest` and `StormTest`;
  - old tests that pinned removed code updated: AuditFixes, FixesRoundTwo, RoundThree, BalanceConfig, AuditDecisions, Hold, GemSounds.

## Tested
- `mvn -B -o clean package`: 423 tests, 0 failures.
- SpeedTest checks:
  - Efficiency and Soul Speed levels at every tier and energy;
  - Blur's four spots and their facing, and its damage;
  - the routing, cooldowns, config, messages, lore and migration.

## Not tested
- Nothing was run in game. No Paper server was started.
- Not checked in game:
  - the clones' placement and swing;
  - the storm's bolts, stun, Speed VI and the fire blocking;
  - attack speed;
  - the swim trail;
  - the death message.

## In-game test plan
1. Hold a Tier 2 Speed gem at energy 5.
   - Expect Speed II.
   - Every pickaxe in your inventory should get Efficiency V and every pair of boots Soul Speed III.
   - Drop to energy 3: Dolphin's Grace stops.
2. Thunder Step: put the gem in your off hand and hold right-click while looking at a cow 15 blocks away.
   - Expect a swap and the chat line.
   - Try again at once: the cooldown line appears, once a second at most.
   - Looking at the sky gives a push forward instead.
3. Blur: left-click to arm it, then hit a zombie.
   - Expect four clones around it, 2/2/3/2 damage and knockback.
   - Arm it and wait 5 s: "Blur Unreadied".
   - Hitting a trusted player shows the ally line and keeps Blur armed.
4. Speedy Storm: right-click the air in a grassy field.
   - Expect rings, then 20 bolts.
   - No fires anywhere.
   - Being struck gives Speed VI and no damage.
   - A friend who isn't trusted is stunned. A trusted friend takes nothing.
5. Group storm: right-click a trusted friend.
   - You both swing fast for 30 s.
   - It shares the 2:30 cooldown with the lightning storm.
6. A friend with Blur kills you: the death message reads "<you> couldn't keep up with <them>".

# Mythic action bars as the original skript drew them

## What changed
The Heretic, Auratus and Relay bars now copy the original mythic action bar (Rar's `mythics.sk`):
`🤟² Ready | 5s  🤌 Ready`.
- **The charged power** shows its icon with the **number of charges left written on it**. The original used a negative-space character; here the pack's shift glyphs (`blissgems:hud_low`) do it, pulled back `mythics.hud.count-overlap` pixels (default 5; 0 puts the number beside the icon).
- **Each charge has its own timer**, split by a white `|`: green `Ready`, aqua `5s` / `1m 5s`, or yellow `…` while in use.
- **The other powers** follow as `icon Ready` / `icon 5s`, as the original's Bloodlinking and Aegis did.
- **Which bar:**
  - Heretic: Bloodsaws (2 charges), then Bloodlinking.
  - Auratus: Perforator chains (each charge), then Aegis.
  - Relay (not in the original; same style): Rewind's charges, then Dilation, the Rift, Divinity and Tuned In. The Rift slot and Tuned In meter beside the hotbar still line up: the width maths subtracts the overlap.
- `mythics.hud.show-numbers: false` still hides the timers (icons and the count only).
- The original's "Ready" has no "!"; the standard gems keep Chapter 3's "Ready!".

## Files
- `MythicHud.java` (new): builds the charged entry (icon, count on it, timers) and the plain entries.
- `HudStatus.java`: `mythicStatus`, `mythicSlots`, `ready`, `mythicEntry`.
- `Charges.java`: `remain(slot, now)`.
- `MythicListener.java`, `AuratusGem.java`, `RelayGem.java`: their bars use it.
- `config.yml`: `mythics.hud.count-overlap`; the `show-numbers` comment.
- `MythicHudTest.java` (new): 4 tests.

## Tested
- `mvn -B -o clean package`: build succeeds, 426 tests, 0 failures.
- The status words, the per-charge timers and the bar, the ready count, per-slot charge times, and that all three mythics use the new bar.

## Not tested
- Nothing was run on a Paper server or tested in game. Whether 5 pixels puts the count neatly on the bottom-right of each icon is untested; adjust `count-overlap` if it looks off.

## In-game test plan
1. Hold the Heretic: `🤟2 Ready | Ready  🤌 Ready`. Throw one saw: the count drops to 1 and that saw's timer counts down.
2. Hold the Auratus: the chains show their count and each chain's timer; Aegis shows `Ready` or its timer.
3. Hold the Relay: Rewind's count and timers, then Dilation and Divinity; the Rift slot and Tuned In meter still sit beside the hotbar.
4. Set `mythics.hud.count-overlap: 0` and reload: the number moves beside the icon.

# Gem parity, Phase 2: the Flux beam's look (Chapter 3's beams.sk)

## What changed
The Energy Beam now looks and hits as Chapter 3's `beams.sk` does, within a particle budget.

**How it hits (corrected from the last batch)**
- **Instant:** Chapter 3's damage lines have no wait, so the beam hits everything within 5 blocks of its **whole line** at once (through blocks). The last batch moved a 1.1 blocks/tick head; that is gone (`flux.beam.blocks-per-tick` removed).
- **Repeated hits:** only the **200%** beam hits on every sweep, 7 times (at 0, 0.5, 1.2, 1.8, 2.5, 3.1 and 3.8 s), each 200% of current health with its own armour shred. Every other beam hits once.
  - Correction: I said earlier that big beams pulse 3–5 times. In Chapter 3 the 56–100% beams repeat only their **look**; the damage line runs once. The low beams' repeated dust bursts also call a damage line, but without the caster, so they deal 0 (and would hit the caster); they're looks only here.
  - Chapter 3's 76–85% damage line never moved off the start (a bug); here it covers the whole line like the others.

**How it looks, by charge**

| Charge | Chapter 3 | Here |
|---|---|---|
| 0% | energyboom651 + 6 × 6544844 | a 5-block tube of 8-point end-rod rings, then 6 expanding cyan-to-white dust cones, 3 ticks apart |
| up to 5% | 659 + 6 × 654444 | 8-point rings, 6 cones |
| 5–11% | 654 + 6 × 6544 | 12-point rings, 6 cones |
| 11–20% | 607 + 5 × 6077 | 6-point rings every 0.2 blocks, 5 cones 5 ticks apart |
| 20–41% | 609999 + 8 × 60999 | 8-point rings every 0.8, 8 cones |
| 41–56% | 609 + 8 × 6099 | 6-point rings every 0.8, 8 cones |
| 56–65% | 314 + 315 + 316–318 + 1002, 3 sweeps | thick core (size 2.5), end-rod line, one wobbling end-rod strand pair per sweep, a sonic-boom line; sweeps at 0, 0.8, 1.7 s |
| 65–76% | + 500, 4 sweeps | the same, 4 sweeps (0, 0.5, 1.3, 2.2 s) |
| 76–85% | 3144 + 500–504, 6 sweeps | 2 strand pairs, 6 sweeps |
| 85–100% | 31444 + 505–509, 6 sweeps | 3 strand pairs, 6 sweeps |
| 200% | 312 + 313 + 1001 + 510–513, 7 sweeps | core size 4, 4 strand pairs, 7 sweeps, and a cone of sonic booms that narrows from 5 to 2.8 blocks and widens again every 6.6 blocks |

- **Budget:** Chapter 3 draws up to ~3,000 particles in one tick. Every beam here goes through a painter that draws at most `particles.budget` × 120 particles a tick (new key, default 1.0) and carries the rest to the next tick, so a big beam's core appears over 2–5 ticks.
- **Sounds:** each later sweep of a 56–100% beam plays `sounds.flux.beam-pulse` (conduit hum, Chapter 3's beacon hum); each later 200% sweep plays `sounds.flux.beam-max-pulse`. Thunder stays out.

## Files
- `FluxBeamFx.java` (new): the looks, the budget painter, the ring/cone/core/strand/sonic/pulse-cone drawers.
- `FluxMath.java`: `Look` (the 11 bands with their rings, bursts, sweeps and strands), `look(charge)`, `distanceToBeam`, `coneRadius`, `pulseRadius`.
- `FluxPower.java`: the travelling beam replaced by instant `hitLine` sweeps; draws through `FluxBeamFx`.
- `config.yml`: `particles.budget`; `flux.beam.blocks-per-tick` removed; `sounds.flux.beam-pulse`, `beam-max-pulse`.
- `FluxTest.java`: 6 new tests.

## Tested
- `mvn -B -o clean package`: build succeeds, 422 tests, 0 failures.
- New tests: every charge maps to Chapter 3's band; only the 200% beam hits on every sweep (7); distance to the beam line (on it, beside it, past the end, behind you); cone and pulse radii; no look ever draws more than 120 particles in a tick, and carried-over particles go first; the travel setting is gone.

## Not tested
- Nothing was run on a Paper server or tested in game.
- How the looks read on screen, how the sweeps feel with the 200% launch, and client frame rate with several beams.

## In-game test plan
1. `/bliss flux charge <you> 0`, left-click with the Tier 2 Flux: a short ring tube and 6 cones.
2. Repeat at 3, 10, 15, 30, 50: rings change density, cones repeat 6 or 8 times; a zombie in front takes 3/10/15/30/50% of its health once.
3. At 60, 70, 80, 100: a thick cyan-white core with a sonic-boom line and swirls, swept 3, 4, 6, 6 times with a conduit hum; the zombie is hit once.
4. Stand a zombie 30 blocks out behind a wall at 60%: hit instantly through the wall.
5. At 200: 7 sweeps with the sonic-boom cone; an armoured iron golem in range takes up to 7 hits.
6. `particles.budget: 0.3` and `/bliss reload`: the same beams, thinner and drawn over more ticks.

# Gem parity, Phase 2: Flux as in Chapter 3

## What changed
Flux now works as Chapter 3 does, per decisions FX1–FX7 and S2, S3, S5, Q1, Q2. Chapter 3 counts health and damage in **hearts**; this plugin counts **HP**, so every C3 heart value is doubled here (shown below as HP).

**The watt bank and charging (FX1, FX2, Q2)**
- **Watt bank:** 0–2,000,000 watts = 0–100% (`flux.watts.max`).
- **Watt Deposit:** press **Q on the Tier 2 gem in your inventory** to open a chest called "Watt Deposit (N watts)". Put items in and close it.
  - Table items become watts, up to a full bank.
  - Everything else comes back to you, including table items that didn't fit. Items that still don't fit drop at your feet.
- **Right-click feeding:** hold a table item in your main hand and the Tier 2 gem in your off hand, then right-click. One item goes in.
- **The table (Rar's, typos fixed):**

  | Item | Watts |
  |---|---|
  | Diamond | 1,928 |
  | Diamond block | 17,352 (B1) |
  | Netherite ingot | 46,819 |
  | Netherite block | 421,378 |
  | Emerald | 723 |
  | Emerald block | 6,507 |
  | Iron ingot | 106 (B2) |
  | Iron block | 1,067 |
  | Wither skeleton skull | 112,047 |

- **One percent formula everywhere (B22).**
- **Ingot feeding and ore banking are gone.**
- **Q with the gem in your hand** starts or pauses charging: "Charging started!", "Charging paused!", or "You don't have enough energy to charge!" with an empty bank.
  - Each second, 0.667% of the bank moves into the charge, so 0 to 100% takes about 150 s.
  - Charging pauses when you hold neither hand's gem (2 s grace after Q).
  - With an empty bank: "🔮 You ran out of watts, your gem is charged at N%".
- **Saving:** watts and charge are saved per player in `plugins/SoulboundGems/flux.yml` (every minute when changed, on quit, on shutdown).
- **Death:** the charge goes to 0; the watts stay.

**Overcharge (FX4)**
- Charging past 100% starts it:
  - chat "ᴡᴀʀɴɪɴɢ: ᴅᴏ ɴᴏᴛ ʀᴇʟᴇᴀsᴇ ʙᴇᴀᴍ ᴜɴᴛɪʟ 200%";
  - a 5 s title countdown "Overcharging begins in... 5…1".
- Then every 1.5 s the charge climbs 0.667% and hurts you 2 HP once past 101%.
- At 115% it **jumps to 200%**. You take 10 HP and the bank empties.
- **As in C3, at 200% you keep taking 10 HP every 1.5 s until you fire.** Armour reduces these hits.

**Energy Beam [left-click, Tier 2, main hand] (FX3)**
- **Cooldown:** 30 s (`cooldowns.beam`), ×1.5 at energy 3–4 as before.
- **Damage:** the charge as a % of each victim's **current health**, as a normal hit (armour counts).
- **Area:** everything within 5 blocks of the beam's head is hit once. You and trusted players never are.
- **Armour:**
  - Each victim's armour pieces lose (charge + 44) durability, **each from its own durability (B3)**.
  - Trusted players caught in it get their armour **mended** by the same amount.
- **Travel:** the beam travels 1.1 blocks a tick, through blocks as in C3.
- **Wind-up and range by charge:**

  | Charge | Wind-up | Range |
  |---|---|---|
  | 0% | 1 tick | 5 blocks (no damage) |
  | Up to 41% | 0.7 s | 10–24 blocks |
  | Up to 65% | 0.95 s | 40 blocks |
  | Up to 100% | 1.7 s | 70–80 blocks |
  | 200% | 1.8 s | 132 blocks |

- **Fired between 100 and 200%:** no beam. You lose 1 energy and rings spread out from you.
- **Fired at 200%:** you're left at **half a heart** (as you approved; C3 literally sets 0.1 hearts) and thrown up 2 and back 4.
- **Death message:** "X was obliterated by Y".

**Ground [hit a player, Tier 2, main hand] (FX7, S3)**
- **Cooldown:** shares the beam's cooldown and starts it. A trusted player gets the ally message and costs no cooldown.
- **Messages:** "You have used Ground on X" and "You have been affected with Ground by Y".
- **5 ticks later:**
  - if your charge is ≥100%, their first 1–9 hotbar slots are shuffled;
  - they're **stunned for 4 s** and take **half the charge as a % of their health as true damage**, plus a tickless hit;
  - anyone else within 3 (not you, not trusted) is stunned for 3 s and gets a tickless hit.
- **After:** your charge goes to 0.
- **Death message:** "X experienced high voltage from Y".
- **Target:** players only (C3's accuracy setting; `flux.ground.players-only`).

**Kinetic Burst and Conduction (FX5)**
- **Conduction:** with Flux in your off hand, a third of the damage you take (in hearts) is banked for 15 s, each part separately.
- **Kinetic Burst** (your off-hand hold, kept):
  - **Cooldown:** 35 s (was 10).
  - **Effect:** everyone within 5 (not trusted, with the ally message) takes (bank × 5)% of their current health ÷ 2 as true damage, then is pushed away at speed 2.
  - **Look:** 10 expanding rings, the last lingering.
  - **After:** the bank is spent.
- **The HUD** shows the bank (hearts) when Kinetic Burst is ready.

**Kinetic Overdrive [right-click an entity, Tier 2, main hand] (FX6)**
- **Cooldown:** 2:00 (`cooldowns.overdrive`).
- **Marks for 30 s:** the target, plus untrusted players within 4 blocks of you (3 blocks below energy 4). Everyone is marked at once (B6).
- **ATTACK points:** every hit a marked one lands gives you one.
  - At 3/6/9/12/15 you get "You have N ATTACK points. Your next hit will do 1.1x–1.5x damage."
  - Your next melee hit with 3+ points is multiplied, knocks them back 0.7, and spends the points.
  - Past 15 points it stays ×1.5 (C3 gave nothing).
- **MINING points:** every 5 blocks the marked break gives you Haste I–V for 20–100 s.
- **When it ends:** your Haste is removed.
- **The old meter is gone.**

**Passives (S2: C3's energy thresholds)**
- **Flow State** (off hand, energy 2+):
  - **Movement:** +10% speed per 100 movement units, up to +200%, with "Now moving at +N% speed!". It stops after 1.5 s still or when you're hit. This uses a speed modifier, not the Speed effect.
  - **Mining:** more than 5 blocks in a row gives Haste I, up to Haste X past 50.
  - **Hits in a row:** +1.6 / 1.8 / 2.0 / 2.2 / 2.4 / 3.0 HP (C3's 0.8–1.5 hearts). The C3 double bonus on hit 3 is fixed.
- **Shocking Chance** (off hand, energy 4+):
  - 10% (T1) / 20% (T2) of your arrows get a cyan trail.
  - On hit: lightning (only the look), 1 HP true damage and a 2 s stun.
  - Trusted players are never shocked, and the old per-target cooldown is gone.
- **Tireless** (either hand, energy 5+): every 2 s, Slowness, Hunger and Weakness come off. They're no longer blocked outright.
- **Charged** (Tier 2, either hand, energy 5+): charged creepers can't hurt you.

**True damage (B4):** Ground, Burst and Shock set health directly, with kill credit to you. A lethal one against a totem holder pops the totem.

**Messages (S5):** C3's chat lines are used, all in `flux.messages`.
- A cooldown message only appears when you try a power on cooldown (at most once a second).
- I added one for the Energy Beam (C3 had none), worded like Ground's.

**HUD (T2):** ☄ beam cooldown · burst cooldown or bank · charge % (fading to white above 100, ⚡ while charging) · 🌀 Overdrive cooldown. T1 shows the burst only.

**Lore:** original names.
- Charged is listed at Tier 2 only.
- The power lines are "☄ ENERGY BEAM 🧑", "☄ GROUND 🤼" and "🌀 KINETIC OVERDRIVE 🤼", plus a hint for the Watt Deposit.
- The OVERCHARGE line is gone (it isn't a power in C3).
- Existing gems' lore rebuilds once (lore version 16).

**Admin:** `/bliss flux <show|watts <n>|maxwatts|resetwatts|charge <n>|resetcharge <player|all>|startcharging|stopcharging> [player]` (bliss.admin). `/bliss info` shows your watts and charge.

**Config migration 19:**
- An old `flux:` section (with `watts.per-ingot`) is replaced by the new defaults.
- The old Flux sounds are replaced.
- `cooldowns.burst` 10 → 35 and `cooldowns.beam` 8 → 30, only if they were at the old defaults.

**Sounds:** C3's beam sounds (sonic boom and explosion, axe scrape, sonic charge, zombie-villager convert at 0%). C3's thunder is left out, as for every gem.

## Files
- `FluxMath.java` (rewritten): the bank, charge step, Overcharge, bands and ranges, % damage, armour wear, Ground and Burst damage, Conduction's bank, Flow State, Overdrive points, text helpers.
- `FluxPower.java` (rewritten):
  - charging, Overcharge, the Watt Deposit and right-click feeding;
  - the beam, Ground, Burst, Overdrive;
  - Flow State, Shocking Chance, Tireless, Charged, Conduction;
  - true damage, death messages, the HUD parts, saving and the admin hooks.
- `GemListener.java`:
  - removed: the old Flux maps, meter, ingot feeding, Flow State tick, Tireless scrubbing and blocking, and Burst/Overdrive code;
  - routes the beam, burst, deposit and Overdrive (right-click entity) to FluxPower;
  - cooldowns: beam 30, burst 35, overdrive 120;
  - the new Flux HUD.
- `BlissCommand.java`: `/bliss flux …`; `/bliss info` shows watts and charge.
- `SoulboundGemsPlugin.java`: balance migration 19.
- `GemManager.java`: Flux lore, `LORE_VERSION` 16.
- `GemType.java`: Flux blurbs.
- `config.yml`: the new `flux:` section, `sounds.flux`, the cooldowns.
- `SOUNDS.md`: Flux sound rows.
- `FluxTest.java` (rewritten, 21 tests).
- `LifeFoodTest.java`: accepts a lore version of 15 or later.

## Tested (416 tests pass; `mvn -B -o clean package`)
- **The bank:**
  - the deposit table, with B1 and B2 fixed;
  - one percent formula (B22);
  - deposits capped at a full bank, with leftover items counted back.
- **Charging:** 0.667%/s takes 150 s to 100%; running out puts the rest in; past 100% goes to Overcharge; you can't charge with no watts.
- **Overcharge:** no damage until past 101%, 2 HP a step, the jump at 115% to 200% with 10 HP, and 10 HP per step held at 200%.
- **The beam:**
  - the bands, including 100.05% still firing a beam;
  - range from the bands; % of current health; charge + 44 shred;
  - armour wear clamped, and mending for trusted players;
  - each armour piece worn from its own durability (B3).
- **Ground and Burst:** the % formulas; Ground shares the beam cooldown and an ally costs none; true hits pop totems (B4) and give kill credit; the death message keys.
- **Conduction:** each part runs out after 15 s, and spending clears it.
- **Overdrive:** multipliers, milestones, mining Haste, radius by energy, marks all at once, the meter gone.
- **Flow State:** steps, Haste levels, the hit bonus with no double at 3.
- **Passives:** thresholds and hands for each passive; the lightning is only a look; trusted players are never shocked.
- **Text and wiring:** colours, number formatting, cooldown text; the Q drop is cancelled; no ingot feeding; the deposit cancels the click; the routing; migration 19; `/bliss flux`; the sounds exist and are Flux-only; the lore names.

## Not tested (nothing was run on a Paper server)
- **Everything in game:**
  - charging and Overcharge timing and titles;
  - the Watt Deposit GUI (open, deposit, item return);
  - right-click feeding (and that a diamond block isn't placed);
  - beam travel, hits, armour wear, the 200% launch;
  - Ground's stun and shuffle, Burst, Overdrive points;
  - Flow State speed, Shocking arrows, Tireless, Charged;
  - the HUD, death messages, `flux.yml` saving and `/bliss flux`.
- **Watch for:**
  - **At 200% you're left at half a heart and launched about 20 blocks up.** As in C3, nothing stops the fall damage, so this can kill you without water or a slow-fall source.
  - **Holding 200% without firing** keeps costing 10 HP every 1.5 s (C3).
  - **🧑 and 🤼 in the lore** may show as boxes if the pack's font doesn't have them.
  - **The beam goes through walls** (C3).

## In-game test plan
1. `/bliss give <you> flux 2 10`, then `/bliss flux maxwatts`. Hold the gem and press Q: "Charging started!", cyan dust each second, and the HUD charge % rises (⚡). Switch to another slot: "Charging paused!" after 2 s.
2. `/bliss flux charge 50`, look at a zombie 20 blocks away and left-click. Check: a 0.95 s wind-up (axe scrape), then a cyan/white beam travels; the zombie loses about half its health. Left-click again: "Your Energy Beam is on cooldown for 30s".
3. With a trusted friend in diamond armour in the beam's path: no damage, and their armour durability goes **up**. With an untrusted player: they take damage and each armour piece loses durability on its own.
4. `/bliss flux charge 150` and fire: no beam, rings, and your energy drops by 1.
5. `/bliss flux charge 99`, `/bliss flux maxwatts`, Q to charge. Check: past 100%, the warning chat and the 5…1 titles, then damage every 1.5 s, then the jump to 200% (10 HP) and the bank empties. Fire: a 1.8 s wind-up, a huge beam, you at half a heart and thrown back. **Stand over water.**
6. Ground: with the beam off cooldown and charge at 100, hit an untrusted player with the gem in your main hand. Check:
   - both messages;
   - their hotbar shuffles;
   - they're frozen for 4 s and lose half their health;
   - a player standing next to them is frozen for 3 s;
   - your charge resets;
   - the beam is now on cooldown.
7. Hit a trusted player: the ally message, no cooldown.
8. Q on the T2 gem in your inventory: "Watt Deposit (N watts)" opens. Put in 2 diamond blocks, 3 iron ingots and a stick, then close. Check: the watts message is +35,022, and the stick comes back. Right-click a diamond block with the gem in your off hand: +17,352 and the block isn't placed.
9. Gem in your off hand: take damage from a zombie, then hold right-click (Kinetic Burst). Check: mobs within 5 lose health and fly off; rings; HUD burst shows the cooldown 35 s.
10. Right-click a player with the T2 gem in your main hand (Overdrive). Check:
    - they get "affected with … Radius 4";
    - let them hit a mob 3 times: "You have 3 ATTACK points…";
    - your next hit is stronger and knocks back;
    - let them break 5 blocks: "1 MINING point, Haste level 1 for 20s".
11. Gem in your off hand, sprint for about 10 s: "Now moving at +10% speed!", speed rises; stop for 2 s and it resets. Mine 6+ blocks quickly: Haste.
12. Gem in your off hand at energy 4+, shoot about 20 arrows at a mob. Check: some have a cyan trail and strike lightning (no fire), and the mob is frozen for 2 s.
13. Relog and check `/bliss info` shows the same watts and charge. Restart the server and check again.
14. Die with charge: after respawn the charge is 0 and the watts are kept.

# Gem parity, Phase 1: read and report (no code changes)

## What changed
- **New `GEM-PARITY.md`:** every standard gem compared across three sources: Chapter 3 (the source of truth), the original rar scripts, and this plugin.
- **For each gem:** passives, the ability, every power (trigger, effect, damage, radius, duration, cooldown at each energy level), messages, death messages, sounds and colours.
- **Also listed:**
  - lore-only proposals (Flux Conduction);
  - 22 Skript bugs not to copy, with the intended values;
  - what I lack and what I have extra;
  - Chapter 1–2 items;
  - disabled features and the accuracy settings;
  - a particle budget;
  - **numbered decisions to answer before Phase 2**.
- **No plugin code changed.** The jar is the same build as the last batch.

## Files
- `GEM-PARITY.md` (new) and `CHANGELOG.md`.

## Tested
- Nothing to test: documentation only. The build still passes (`mvn -B -o clean package`).

## Not tested
- Nothing was run on a Paper server.

## In-game test plan
- None for this phase. Phase 2 starts with Flux once the decisions are answered.

# Puff: every particle is white dust

## What changed
- **All of Puff's particles are now plain white dust** (size 1.0), one shared setting `PUFF_DUST`:
  - **Double Jump:** the cloud puff under you is now 15 white dust specks.
  - **Dash trail:** the cloud trail is now 10 white dust specks a tick.
  - **Combo float:** the cloud burst under the floated target is now 12 white dust specks.
  - **Breezy Bash wind blast:**
    - **The ring:** the drifting clouds and the gust/gust-emitter bursts are now one white dust speck per point of the ring, which still grows outward over 8 ticks.
    - **The streaks:** the cloud streaks flying out are now short white dust lines (4 specks each, 6 a tick for the first 3 ticks).
- **The hold particles at your off hand** were already white dust (the gem's colour is white).
- **Unchanged:** sounds, timings, damage and everything else.

## Files
- `GemListener.java` (the five Puff particle spots and `PUFF_DUST`) and `PuffTest.java` (+1 test).

## Tested (408 tests pass; `mvn -B -o clean package`)
- **Puff's power code:** every particle in Double Jump, Breezy Bash (both kinds), the wind ring and the Dash is `Particle.DUST` with the white `PUFF_DUST`. No cloud or gust is left there.
- **The combo float:** its particles are white dust too.

## Not tested (nothing was run on a Paper server)
- How the white dust looks in game.

## In-game test plan
1. Double jump, dash, wind blast (left-click) and float someone with a 5-hit combo. Everything shows as white dust specks: no clouds, no gusts.
# Puff: no more "random" dash damage

## What was happening
- **Contact damage:** the Dash's contact check hurt anyone inside one box drawn around where you were last tick *and* where you are now.
  - **Straight dashes:** that's fine.
  - **Diagonals:** the box is a square about 2.5 blocks across (bigger going up at an angle), so people standing *beside* your path took 11.1 HP through armour.
  - **Lag:** when the server gets several movement packets at once, the box could stretch to about 8 blocks.
- **The launch:** Breezy Bash [Hit] fired on *any* damage you dealt, ability damage included. So a dash bump (or the wind blast) also launched the bystander about 16 blocks and slammed them.

## Fixed
- **The dash hits only what your hitbox really passes through:** your box is moved along the straight line from last tick to now, checked every quarter block.
  - **Fast dashes:** a fast dash still can't skip past someone in its way.
  - **Beside the path:** people beside the path, or off to the side of a lag jump, aren't touched.
  - **Teleports:** a jump of more than 12 blocks in one tick (an ender pearl, /tp, a portal mid-dash) counts only where you end up.
- **Your own are spared:** the dash never hurts what you're riding, what's riding you, or your own tamed pets. Trusted players and armour stands were already skipped.
- **Breezy Bash [Hit] fires only on your own melee hits** (like the combo). The dash bump, the wind blast and other ability damage never launch anyone.
- **Unchanged:** the contact damage amount (3.7 × 3 = 11.1 HP, once per target every 10 ticks), the 8 s cooldown on the hit version, and everything else.

## Files
- **Changed:**
  - `PuffMath.java`: `sweptTouch` replaces the corner-to-corner `swept` box.
  - `GemListener.java`: `dashContact` and the Breezy Bash [Hit] trigger.
  - `PuffTest.java`: +2 tests, 1 updated.

## Tested (407 tests pass; `mvn -B -o clean package`)
- **On the path:** a 2-block-a-tick dash still catches someone it passes; someone on a diagonal path is hit.
- **Beside the path:** someone at either corner beside a diagonal is not hit; an 8-block lag jump doesn't hit someone 2 blocks to the side.
- **Teleports:** a 30-block teleport only counts the landing spot.
- **The code:** dashContact uses the new check and skips your mount, passengers and pets; Breezy Bash [Hit] needs a melee hit with no ability damage.

## Not tested (nothing was run on a Paper server)
- Real dashes past players and mobs with real ping.

## In-game test plan
1. **Diagonal dash:** stand a friend 2 blocks to the side of a diagonal dash line and dash past. No damage. Dash *through* them: 11.1 HP, and no launch.
2. **Lag:** dash past a group with some lag. Only the ones you touched are hit.
3. **Mounts and pets:** ride a horse with a tamed wolf nearby and dash through the wolf. Neither the horse nor the wolf is hurt.
4. **Breezy Bash [Hit]:** punch someone with Puff held. The launch happens on that melee hit, at most every 8 s. A dash bump or the wind blast never launches.
# Smoother Puff dash, a fall-damage-only Breezy slam, quiet hold for middle abilities

## Puff Dash: one impulse
- **Before:** the dash re-set your velocity every tick for 8 ticks (2 blocks a tick). Each re-set fought the client's prediction, which made it choppy.
- **Now:** one velocity impulse that your client flies itself.
  - **How it's worked out:** from vanilla air physics (sideways ×0.91 a tick; up and down (v − 0.08) × 0.98), so you land 16 blocks along your look after the same 8 ticks.
  - **The curve:** it starts fast and eases off.
  - **Level dashes:** a level dash has a small hop and ends at the height it started.
  - **Climbs:** straight up goes 16 up, and a climb follows your look.
  - **Top speed:** 2.7 blocks a tick at most, under the 3.9 a tick the motion packet can carry.
- **From the ground:** the ground's friction eats the first tick's speed, which would cut the dash by about a third. So one top-up a tick in re-aims the rest. In the air there's no top-up.
- **Looking down while on the ground** dashes level instead of into the floor. In the air, looking down still dashes down.
- **The end:** after the 8 ticks (or 16 blocks, or max-rise) one stop leaves 20% of your sideways speed and no upward speed, so nothing carries you on.
  - **Walls:** a wall just stops you there.
  - **Unchanged:** the contact damage (11.1 HP, once per target every 10 ticks, trusted players skipped), fall distance reset each tick, the particles, the 40 s cooldown and the config keys.

## Breezy Bash [Hit]: the fall is the damage
- **Removed:** the 6 × 3 = 18 HP ability hit after the slam.
- **Kept:** the launch (straight up, about 16 blocks) and the slam (thrown down at 2.5 a tick).
- **The fall:** the victim's fall counter starts at the top, so the landing does vanilla fall damage from about 16 blocks, about 13 HP before reductions.
  - **Reductions:** Feather Falling, Protection, slow falling, landing in water and Puff's own fall immunity all count.
  - **Kill credit:** a kill still goes to the Puff player, as with any fall after a hit.

## Middle (off-hand) abilities: no bar, no sound
- **Removed:**
  - **The bar:** the filling bar on the action bar while you hold right-click.
  - **The sound:** the rising amethyst sound that played with it.
  - **The HUD hold:** the "hold the HUD" it used, so the gem HUD stays as it is.
  - **The blank on let-go:** letting go no longer blanks the action bar.
- **Removed from config:** `sounds.general.hold-charge`, from existing configs once (balance-version 18).
- **Unchanged:**
  - the hold itself (0.75 s, letting go early costs nothing, the same cancels);
  - the small gem-coloured particles at your off hand while it fills;
  - the ability firing.

## Files
- **Changed:**
  - `PuffMath.java`: `dashTarget`, `dashImpulse`, `dashTopUp` and `dashOver` replace the per-tick `dashSpeed`, `dashStep` and `dashDone`.
  - `GemListener.java`: `useDash` and `useBreezyHit`.
  - `GemType.java`: the description notes the fall does the damage.
  - `AbilityHold.java`: no bar or sound.
  - `HoldMath.java`: `bar` removed.
  - `SoulboundGemsPlugin.java`: balance-version 18.
  - `config.yml`.
  - Tests: `PuffTest` (+2), `HoldTest`, `LifeFoodTest`.

## Tested (405 tests pass; `mvn -B -o clean package`)
- **The dash maths** (simulated with vanilla air physics):
  - in the air: 16 flat, 16 straight up, and a 30° climb end exactly on target after 8 ticks;
  - from the ground: without the top-up it falls about a third short, and with it, 16;
  - max-rise is respected;
  - looking down from the ground goes level;
  - no speed reaches 3.9.
- **The dash code:** exactly 3 velocity sets (the impulse, the ground-only top-up at tick 1 and the stop), nothing per tick.
- **The slam:** no damage call of its own; the launch and slam velocities are kept; the launch is about 16 blocks high.
- **The hold:** the fill shows only particles, with no action-bar call or sound; the sound key is gone and migrated.

## Not tested (nothing was run on a Paper server)
- How the dash feels with real ping, especially the ground top-up.
- The real fall damage from the slam.
- That the HUD stays steady while holding.

## In-game test plan
1. **Dash in the air:** jump, then right-click while looking level. It should be one smooth burst of about 16 blocks that stops, with no stutter.
2. **Dash from the ground**, looking level: about 16 blocks too. Looking down: it goes level. Looking straight up: about 16 up, then you fall (no fall damage with Puff).
3. **Dash into a wall:** you stop at it.
4. **Breezy Bash [Hit]:** hit an unarmoured friend or a mob. They go about 16 up, get slammed, and take only fall damage (about 6.5 hearts unarmoured). With Feather Falling IV much less. A victim holding Puff takes none.
5. **Hold Crisp or Double Jump** with the gem in your off hand: the action bar keeps showing the gem HUD, with no bar and no sound. Particles show at your hand, and the ability fires after 0.75 s.
# Life: bonuses come from food, not for free

## What changed
- **No free Absorption:**
  - **Before:** the passive refilled Absorption II (4 yellow hearts) whenever yours were gone and you'd gone 15 s without being hurt.
  - **Now:** it's removed, along with its out-of-combat timer. `life.absorption.refill-after-seconds` is removed from existing configs once (balance-version 17).
- **No permanent Saturation:** the passive no longer re-adds a Saturation effect every 2 ticks, so a Life holder gets hungry like anyone else.
- **Any food:** eating it with Life gives `life.food.bonus-saturation: 4` extra saturation on top of what the food gives, never above 20.
- **Golden food** gets the saturation bonus and absorption one level higher:
  - a golden apple gives Absorption II;
  - an enchanted golden apple gives Absorption V;
  - a golden carrot has no absorption of its own, so with Life it gives Absorption I for `life.food.golden-carrot-absorption-seconds: 120` (0 turns it off).
  - Totems and potions still give one level higher too, as before.
- **Unchanged:**
  - the Regeneration passive;
  - Wither immunity;
  - the Vitality Vortex's Absorption;
  - the Circle of Life blessing's full hunger and saturation.
- **When it applies:** like the rest of Life's kit, only when it's your gem, its passives are on (energy) and it isn't disabled.
- **Text:** the lore reads "Bonus Saturation [any food]" and "Bonus Absorption [golden food]". `LORE_VERSION` 15 rebuilds old Life gems' lore once. The gem description is updated too.

## Files
- **Changed:**
  - `GemListener.java`: the passive no longer gives Absorption or Saturation; the refill timer is removed; the new `onLifeEat` handler.
  - `LifeMath.java`: `fedSaturation` replaces `absorptionDue`.
  - `GemManager.java`: the lore.
  - `GemType.java`: the description.
  - `SoulboundGemsPlugin.java`: balance-version 17.
  - `config.yml`: `life.food`.
  - Tests: `LifeTest`, `FixesRoundTwoTest` (the refill tests removed), `EdgeTest` (version pins loosened).
- **New:** `LifeFoodTest.java` (4 tests).

## Tested (403 tests pass; `mvn -B -o clean package`)
- **The passive:** no Saturation or Absorption left in it; Regeneration and Wither immunity kept; the timer is gone.
- **The saturation maths:** +4, capped at 20, never negative.
- **The eat handler:**
  - runs only for food actually eaten, and only edible items;
  - uses the same Life gem checks as the rest of the kit;
  - a golden carrot gives Absorption I;
  - the golden apple boost is still in place.
- **Config, migration and lore:** checked.

## Not tested (nothing was run on a Paper server)
- Saturation and absorption amounts in game, hunger draining normally, and the lore rebuild on old gems.

## In-game test plan
1. **Hunger:** hold a Life gem and sprint around. Hunger should drop, with no Saturation effect icon.
2. **No refill:** take damage, then wait 20 s. No yellow hearts come back.
3. **Food:** eat bread, then run `/data get entity @s foodSaturationLevel`. It should be about 4 higher than without the gem (6 + 4 for bread from empty).
4. **Golden apple:** Absorption II (4 yellow hearts). Enchanted golden apple: Absorption V.
5. **Golden carrot:** Absorption I (2 yellow hearts) for 2 minutes, plus the saturation bonus.
6. **Without Life:** do the same with no Life gem. Everything is vanilla.
# Smoother air dash, a thicker Shrine slash, a 5×5 drill, no "n/10" energy

## The air dash: one impulse
- **How it moved before:** it set your velocity on 4 ticks in a row and again on a stop tick. Each set fought the client's own prediction, which is the choppiness you saw.
- **Now:** one `setVelocity` when you dash. Your client flies the arc itself, and nothing re-sets it each tick. There's no teleport and no top-up; one impulse already covers the distance.
- **The numbers** (Minecraft air drag ×0.91 a tick across, gravity on the way up):
  - `prismatic-edge.dash.horizontal-speed: 1.0`: about 6 blocks across by the top of the arc, about 8.7 by the time you're back at your starting height.
  - `prismatic-edge.dash.vertical-speed: 0.62`: about a 2.5-block rise, topping out at tick 8.
  - The old `distance`, `rise` and `ticks` keys are removed from existing configs once (balance-version 16).
- **Kept:**
  - **Wall stop:** if a wall is 0.6 blocks ahead, your sideways speed is cut once and your vertical speed is kept. It never teleports you back.
  - **Breadcrumbs** for 4 ticks, drawn from where you actually are each tick.
  - **Charges:** 2 per time in the air.
  - **Sound and direction keys.**
- **Fall distance** is reset to 0 at the start of every dash.
- **Anti-flight:** nothing in the plugin cancels it. The only flight checks are Temporal's and the Revenant's, which block toggling flight. Vanilla's "flying is not enabled" kick needs about 4 s of hovering; a dash arc is under a second of normal falling.

## The Shrine slash: 3 blocks thick
- **The cut is `prismatic-edge.slash.thickness: 3` blocks thick:** the arc plus a copy one block either side, across the swing plane.
  - A level swing cuts a band 3 blocks tall.
  - The thickness is never along your look.
  - About 3× the blocks of the old thin cut.
- **Unchanged:**
  - **Damage:** 10, as you said.
  - **Who it hits:** the hit box is the cut band, so the wider band reaches a little further.
  - **Never-break list and drops:** the same never-break list and right-tool drops.
  - **Particles:** still on the centre arc.
- `1` gives the old thin cut back.

## The Prismatic Drill: a 5×5 tunnel
- **`prismatic-edge.drill.tunnel-size: 5`:** a 5×5 cross-section every tick (at most 25 blocks a tick, was 9), at right angles to the way it goes.
- **Odd sizes only:** 3 gives the old 3×3.

## No "n/10" energy anywhere
- **Lore:** every "Tier N • Energy n/10" line is now "Tier N • <stage>". The "Energy: n/10 (stage)" line is now "Energy: <stage>". `LORE_VERSION` 14 rebuilds old gems' lore once.
- **Messages now show the stage name instead of the number:**
  - Absorbed/Repaired "+1 energy (stage)";
  - kill "+1 energy (stage)";
  - death "-N energy (stage)";
  - the pedestal rite;
  - `/bliss` give, info, set and withdraw.
- **Left alone:** Flux's watts and ore meters (/100), which aren't energy.

## Files
- **Changed:**
  - `EdgeMoves.java`: the dash is one impulse plus a 4-tick watch for the breadcrumbs and wall stop.
  - `EdgeMath.java`: `thick(...)` and `crossSection(center, dir, size)`. The 3×3 form stays as a shortcut.
  - `ShrineSlash.java`: cuts the thick band.
  - `EdgeDrill.java`: uses `drill.tunnel-size`.
  - `SoulboundGemsPlugin.java`: balance-version 16.
  - `config.yml`.
  - Energy text: `GemManager.java`, `GemListener.java`, `Pedestal.java`, `BlissCommand.java`.
  - Tests: `EdgeTest.java` (+6), `AuditFixesTest.java` (the death message pin).

## Tested (401 tests pass; `mvn -B -o clean package` against paper-api 1.21.11 and Citizens)
- **The dash:**
  - exactly one `setVelocity` per dash;
  - fall distance reset before it;
  - no teleport in EdgeMoves;
  - the watch only cuts sideways speed at a wall, once, keeping vertical;
  - breadcrumbs for 4 ticks from the real path.
- **The dash speeds:** a simulation of vanilla air physics gives the 2.5 rise, ~6 across at the top and ~8.7 by landing height. The old keys are gone and migrated.
- **The slash:** 3 thick = 3× the points and blocks; a level swing spans y−1..y+1; looking straight down it's never along your look; ShrineSlash uses it.
- **The drill:** 5×5 = 25 distinct blocks, centred, at right angles; 3 still gives 9; EdgeDrill uses the config.
- **Energy text:** no "energy … /10" text in any source file; the lore shows the stage.

## Not tested (nothing was run on a Paper server)
- How smooth the dash feels with real latency, and the distances in game.
- The wall stop against real walls.
- Paper's moved-too-quickly check (it shouldn't trigger: the velocity is set by the server).
- Slash and drill break counts and drops in a real world, and server load at 25 blocks a tick.
- The lore rebuild on old gems.

## In-game test plan
1. **Dash:** jump, double-tap W. It should be one smooth arc, about 6 blocks to the top and about 8–9 by landing, with no stutter or rubber-band. Do it twice in one jump (2 charges); a third does nothing.
2. **Dash into a wall:** it stops dead sideways and you fall straight down, with no snap back.
3. **Fall damage:** dash from a big fall just before landing. The fall counter resets, so you take only what you fall after the dash.
4. **Slash:** double left-click a wall while looking level. The cut is a 3-tall band about 10 long. Look up and down and check it follows the swing. Check nothing protected breaks.
5. **Drill:** at full mana, backstep and double left-click. The tunnel is 5×5. Watch TPS.
6. **Energy text:** check `/bliss info`, a kill, a death, absorbing a bottle, the pedestal rite and an old gem's lore. All show the stage name, and none show "n/10".
7. **Config:** set `slash.thickness: 1` and `drill.tunnel-size: 3`, then restart the server. You should get the old thin cut and the 3×3 tunnel.

# Prismatic Drill without hits, any number of Edges, Blur clones as Citizens NPCs

## The Prismatic Drill: READY at full mana, off cooldown
- **The 20-hit charge is gone:** no counting, no reset on death, no "(14/20)", and no hidden charge tag on the item (old Edges lose it when restyled).
  - The config key was `prismatic-edge.drill.hits-needed` (your prompt called it `charge-hits`). It's removed from existing configs once (balance-version 15).
- **READY** means mana is full (100) and the drill is off its own cooldown: `prismatic-edge.drill.cooldown-seconds: 45`.
  - The cooldown starts when a drill ends, including when one is cut short.
  - It's stored on the Edge itself, so passing it to someone or restarting the server doesn't skip it.
- **Activation is unchanged:** a backstep (double-tap S in the air) while READY opens the 2 s window; a double left-click fires the drill and empties the mana.
  - READY is checked before the backstep pays its 15 mana. If it isn't ready, the backstep is just a dash.
- **The signal:**
  - **Glint:** off at all times, on only while READY.
  - **When it updates:** at once when mana is spent or reaches full, and once a second for the countdown. The item is rewritten only when what it shows changes.
  - **Name:** "ᴘʀɪꜱᴍᴀᴛɪᴄ ᴇᴅɢᴇ" normally, "… (ʀᴇᴀᴅʏ)" while READY, "… (32ꜱ)" while the drill cools down.
  - **Chime:** the rising chime and rainbow burst fire once each time the Edge in your main hand becomes ready. Staying ready never repeats them, so mana bouncing at 99/100 can't spam it.
  - **Lore:** "Prismatic Drill [full mana: backstep, then double left-click · 45s]".

## Any number of Edges
- **As you asked:** the "only one Edge" rule is gone. No copies are deleted, there's no id, and `prismatic-edge.yml` isn't written any more.
- **`/blissop pris`** just gives another Edge.
- **Every Edge keeps its other protections:**
  - drops on death like any item;
  - never goes into a container, bundle, hopper or frame;
  - on the ground can't be destroyed, never despawns, and comes back from the void;
  - picking it up is announced.

## Blur: Citizens clones by default
- **Compiled against the real Citizens API:** Citizens 2.0.44-SNAPSHOT (build 4278), your jar.
  - It's in `lib/` as a compile-only (system-scope) dependency and is never shaded into our jar, which has no Citizens classes in it.
- **`CitizensClone`, rewritten on that API:**
  - an in-memory NPC registry, so nothing goes to `saves.yml`;
  - a PLAYER NPC with the attacker's skin through `SkinTrait`, from their own profile textures, no web lookup;
  - the diamond sword through the Equipment trait;
  - no nameplate, not collidable, no Minecraft AI or pathing, protected, silent;
  - the swing is `PlayerAnimation.ARM_SWING`;
  - destroyed and deregistered when the clone goes (after its 8 ticks), on plugin disable and on any spawn failure.
- **Only `CitizensClone` imports Citizens.** BlurClones only calls it while the Citizens plugin is enabled, and only for its own NPC clones, so the plugin starts without Citizens with no NoClassDefFoundError.
- **The clone type:**
  - **Default:** `abilities.blur.clone-type: citizens`. Configs on `fallback` move to `citizens` once (balance-version 15).
  - **Without Citizens:** with `citizens` set but Citizens missing or disabled, there's one startup warning, "Citizens not found: Blur uses armour stand clones", and armour stands from then on.
  - **Checked on every hit,** so installing or removing Citizens is picked up after a restart or reload.
  - **A failed Citizens spawn** uses the armour stand for that hit, logged at most once a minute. If that fails too, there's no clone and the hit still lands.
  - **`mannequin`** stays an option.

## The pack
- **The new zip:** `resource-pack/Solstice-SMP-Pack.zip` is the one you sent (only `pack.png` changed: the menu icon is the Prismatic Edge). SHA-1 `19e0dd7b64780f941606523699cd18a372bdbe98`, checked.
- **The hash:** nothing in the plugin or tests stores it, because the plugin doesn't send the pack. The pack README now notes it. Update `resource-pack-sha1` in your `server.properties` if you set it there.

## Files
- **Changed:**
  - `PrismaticEdge.java`: no charge or uniqueness; READY, the cooldown on the item, the name states, the once-per-readiness chime.
  - `EdgeDrill.java`: the window opens when READY; the cooldown starts at the end.
  - `EdgeMoves.java`: READY checked before the backstep pays.
  - `ShrineSlash.java`: no hit counting.
  - `EdgeMath.java`: `drillReady`, `state`, `nameSuffix`, `rising` (the charge maths removed).
  - `CitizensClone.java` (rewritten on the API), `BlurClones.java` (type choice, startup warning, Citizens only for its own clones), `BlurMath.java` (`cloneType`).
  - `SoulboundGemsPlugin.java` (balance-version 15, the startup check).
  - `config.yml`, `pom.xml`, `resource-pack/`.
  - Tests: `EdgeTest`, `BlurTest`, `RoundThreeTest`.
- **New:** `lib/Citizens-2.0.44-b4278.jar` and `CitizensCloneTest.java` (5 tests).

## Tested
- Compiles against paper-api 1.21.11 and Citizens 2.0.44-SNAPSHOT (build 4278); **all 395 tests pass**.
- **The drill:**
  - READY only at full mana and off cooldown;
  - the cooldown starts when the drill ends, on the Edge;
  - READY checked before the backstep pays;
  - the chime once per readiness (a full, dash, refill, full sequence gives two, never one per regen tick);
  - the name states (ready, "32ꜱ" rounded up, plain);
  - the old charge key and tag removed.
- **Citizens:**
  - the clone type with Citizens present, absent or disabled, and for mannequin and fallback;
  - a failing Citizens spawn falls back without throwing;
  - one startup warning, never per hit;
  - no other class imports Citizens;
  - the config move and the compile-only dependency.

## Not tested
- **Nothing in game.** In particular:
  - the Citizens NPC's skin, swing and clean removal (whether `/npc list` stays empty);
  - the glint and countdown in a real inventory.

## In-game test plan
1. **READY without hits:** get the Edge. With full mana it shimmers and says (ʀᴇᴀᴅʏ), no hits needed.
2. **The chime:** dash once and the shimmer goes off. When mana refills it comes back with one chime.
3. **The drill:** jump, double-tap S, double left-click: the drill fires. Afterwards the name counts down from 45s, with no shimmer until it's done and mana is full.
4. **Enchanted:** still no shimmer unless READY.
5. **Blur with Citizens:** hit a friend with the Speed gem in your main hand. A clone with your skin and a diamond sword swings and vanishes, nobody is kicked, and `/npc list` shows nothing left over.
6. **Blur without Citizens:** remove Citizens and restart. One warning in the console, then armour stand clones.

# The Prismatic Edge, rebuilt from scratch

## What I found first
- **The old PrismaticEdge.java** had:
  - Dismantle and Cleave on left-click, and a 1.25 s parry on right-click;
  - an aim tracer, reach markers and an orbit, drawn by a task that never stopped;
  - `createEdge`, `isEdge` and `give` (`/blissop pris`).
- **Outside it,** item provenance and Wealth's Amplification skip the Edge.
- **Not in this code:** the Energy Games prize, a two-worlds rule, an "only one Edge" check, or any protection on the Edge. So there was nothing of those to keep. Uniqueness is new, as you asked.
- **The hidden `prismatic` tag is kept,** so anything that recognised an Edge still does.

## The item
- **Look:**
  - a netherite sword with `item_model blissgems:prismatic_edge` (in the new pack);
  - the rainbow name "ᴘʀɪꜱᴍᴀᴛɪᴄ ᴇᴅɢᴇ (14/20)", or "(ʀᴇᴀᴅʏ)";
  - lore listing the abilities, their controls and "+1.5 reach";
  - unbreakable.
- **Existing Edges** are restyled when a player joins, picks one up or holds it.
- **Glint:** the enchantment glint is always off, even when enchanted, except while the drill is ready. The shimmer only ever means READY.
- **Only one exists.** `prismatic-edge.yml` holds its id. Any other copy is deleted wherever it's seen, with a console line:
  - an Edge that isn't the current one;
  - a second copy in one inventory;
  - a copy while someone online really has it;
  - a copy dropped on the ground.
  - `/blissop pris` makes a new Edge, and any older one becomes a copy. An Edge from before this version becomes the one, if none is registered yet.
- **Drops on death** like any item, so the killer can take it. Its drill charge resets.
- **Never in a container:**
  - not chests, barrels, the ender chest, shulkers, bundles, hoppers, droppers or furnaces;
  - not item frames, allays, armour stands, pots or shelves;
  - not crafting grids.
  - Enchanting tables and anvils are allowed, since you said it will be enchanted.
- **On the ground:** it floats on lava and never burns, cactus and explosions can't destroy it, it never despawns, and the void returns it to the world's spawn. Mobs can't pick it up.
- **Pickup is announced:** "<player> now holds the Prismatic Edge".

## Reach
- **+1.5 reach** (`prismatic-edge.reach.bonus`) as an attribute on the item, main hand only, so it never sticks to a player. Block reach gets the same (`reach.blocks: true`).
- **The sword's own damage is kept.** A modifier on the item replaces the sword's built-in damage and speed, so 8 damage and 1.6 speed are added back on the item.
- **With the Auratus** held at the same time, its +1 shrinks so the total never passes `reach.max` (5.0).
- **The indicator** is shown only to you, every 2 ticks, about 50 particles:
  - a 90° arc at your full reach, chest high, white with a scrolling rainbow line on it;
  - a dot where your look meets your reach, white with a rainbow dot on top, placed on the block or entity you'd actually hit, never through a wall.
  - It's off when the Edge isn't in your main hand, in spectator, or with `reach.indicator: false`.

## Every hit
- **Sound:** a high sweep, `ENTITY_PLAYER_ATTACK_SWEEP` at pitch 1.7 ±0.1, volume 0.8. That's the Heretic's sound pitched up; the sound check allows that one share (`sounds.prismatic-edge.hit`).
- **The arc:** a flat 140° arc around you at chest height, from your right to your left, 1.6 blocks out. Grey dust with white wax sparks. Once per hit, seen by everyone.

## Prism mana
- **The bar:** 0–100, refilling 10 a second (empty to full in 10 s), full on join, per player.
- **Costs:** dash 15, slash 35, parry 15. A successful parry refunds 10. Too little mana does nothing, with a soft tick.
- **No cooldowns** apart from anti-spam gaps: slash 1 s, parry 0.75 s.
- **Shown on the XP bar, not the hotbar sweep.** While an item is on cooldown, the vanilla client doesn't send a right-click in the air for it, so the parry would only have worked when clicking a block.
  - While the Edge is in your main hand, the bar's fill is your mana and the level number stays your real one. It's sent only to you, re-sent every 2 ticks, and your real bar comes back when the Edge leaves your hand.

## Movement: the air dash
- **Trigger:** in the air (not swimming, gliding or riding), double-tap W, A, S or D: press, release, press within 250 ms. It uses Paper's `PlayerInputEvent`, which Paper 1.21.11 has. A server without it logs one line and turns the dash and parry off.
- **The move:** 6 blocks across and 2.5 up over 4 ticks, then normal falling. A wall stops it.
- **Charges:** 2 per airtime, all back on landing.
- **Look and sound:**
  - a quiet amethyst sound (`BLOCK_AMETHYST_CLUSTER_FALL`, pitch 1.3–1.7);
  - breadcrumb circles every 0.6 blocks, alternating rainbow and white, 0.4 across and facing the dash, fading over 1 s.
- **Rules:** it's an event-blocked movement power (`edge-dash`), so Motion blocks it.

## Damage: the Shrine slash
- **Trigger:** double left-click a block within 350 ms.
- **The arc:** it lies in your swing plane, your look and your flat right. Its radius is the distance to the block you clicked (at least 3), its middle is that block, and it runs 10 blocks along the curve from your right to your left, 1 block thick.
  - Looking level, it's flat.
  - Looking down, it digs in diagonally, deepest at the middle, its ends curving back up toward eye level.
  - Looking up, it's tilted the other way.
- **The show:** white squares sweep along it over 3 ticks, then rainbow squares burst, then every block on it breaks at once with a sharp cut (`ITEM_TRIDENT_RIPTIDE_2` high, plus `BLOCK_AMETHYST_BLOCK_BREAK`).
  - I used Riptide 2 because Riptide 1 is already Speed's Blur sound.
- **What breaks** (the same rules as the drill):
  - **Drops** are as if mined with the right tool: a pickaxe for stone and ores, a shovel for dirt, an axe for wood, a hoe for leaves, otherwise the sword. Fortune or Silk Touch only if the Edge has it.
  - **Containers** drop what's in them.
  - **Liquids** are passed through.
  - **Never broken:**
    - unbreakable blocks (bedrock, barriers, command, structure and jigsaw blocks, end portal frames, light blocks, portals);
    - the land keep-out (`land.protected` boxes, the spawn radius, Pantheon arena points, running capture points, Rift areas, the finale arena);
    - the repair Pedestal, Halo reliquaries, and land a gem has changed for a while.
- **Damage:** everyone whose hitbox touches the cut, or the block above it, takes `slash.damage` once per slash. Never you; trusted players only with `slash.hit-trusted`.
- **Damage numbers, my call:** both `slash.damage` and `drill.damage` are 10 HP before armour (5 hearts), the ability cap and Broken ×2 apply, and armour counts.
  - That matches your "10 = 5 hearts" for the drill.
  - With the ×3 ability multiplier on top it would be 30 HP, so it isn't applied. Say if you want it.
- **Easy to extend:** it lives in its own class, `ShrineSlash.java`.

## Defence: the parry
- **The window:** right-click opens 500 ms. The first melee or projectile hit in it is negated.
- **Reflect:** half of that hit goes back to the attacker, and a projectile bounces back.
- **Mana:** costs 15; a successful parry refunds 10.
- **A hit that was already cancelled** never triggers it.
- **The show:**
  - white and pale-lavender four-point stars in an arc around you;
  - rainbow sparks and end rods;
  - a bright chime and a clang (`BLOCK_NOTE_BLOCK_IRON_XYLOPHONE` high plus `ITEM_ARMOR_EQUIP_NETHERITE`), not the Aegis sound.

## Ultimate: the Prismatic Drill
- **Charge:** 20 hits on untrusted players, melee and slash both counting. Mobs, yourself, and cancelled or parried hits don't count. The name shows it, and at 20 it shimmers, says READY, chimes and pops rainbow squares. Death resets it.
- **Activation:**
  - While ready, a backstep (double-tap S in the air) opens a 2 s window.
  - A double left-click in it (air, a block or a player) fires the drill, always the drill and never the slash.
  - Mana must have been full before the backstep, and the drill then empties it. If it wasn't, the double left-click just gives the "not ready" tick.
- **The phases:**
  1. **Spin-up (20 ticks):** a white double helix winds up about 6 blocks with rainbow sparks and a rising breeze whir (`ENTITY_BREEZE_WHIRL`). You're held in place but can look around.
  2. **The drill (up to 40 ticks):** you launch the way you look at 0.6 blocks a tick for up to 20 blocks, inside a 3-block-wide spinning helix.
     - It carves a 3×3 tunnel, at most 9 blocks a tick, with the slash's rules; a never-break block stops it there.
     - Anyone within 2.5 blocks of the path is pulled in and hit once for 10 HP, credited to you. The vanilla death message then names the item.
  3. **The end:** a big rainbow burst, a crack and a deep note (`BLOCK_HEAVY_CORE_BREAK` plus a low didgeridoo). The charge goes back to 0 and the glint goes off.
- **No damage** from blocks, suffocation, cramming or falling during it and for 2 s after.
- **It ends at once** on death, logout, world change, a disabled gem or an event block, with no tasks left behind. It's a movement power for the event blocks (`edge-drill`).

## Config and clean-up
- **Config:** `prismatic-edge:` has `reach`, `mana`, `dash`, `slash`, `parry` and `drill`, all commented, and sounds are under `sounds.prismatic-edge`.
- **Old keys removed once** (balance-version 14): `cleave-*`, `dismantle-*`, `parry-window-ms`, `parry-reflect-hp`, `parry-cooldown-seconds` and `marker-interval-ticks`. `reach: 6.5` becomes the new `reach:` section.
- **Nothing lingers:**
  - every repeating task stops on its own;
  - per-player state is dropped on logout, death and world change;
  - plugin disable ends any drill and gives everyone's real XP bar back.

## The pack
- `resource-pack/Solstice-SMP-Pack.zip` (your new complete pack) replaces `Relay-Temporal-Pack.zip`.
- It already contains everything the old one had, plus the glowing gems and the Edge.
- Three tests that read the pack now point at it, and the pack README says so.

## Files
- **New:**
  - `EdgeMath.java` (the maths), `EdgeMoves.java` (dash and parry), `ShrineSlash.java`, `EdgeDrill.java`, `EdgeBreak.java` (what breaks and its drops);
  - the test `EdgeTest.java` (13 tests).
- **Rewritten:** `PrismaticEdge.java` (the item, uniqueness, guards, reach, indicator, hits, mana, charge).
- **Changed:**
  - `SoulboundGemsPlugin.java`: registering the parts; shutdown; balance-version 14.
  - `GemListener.java`: `abilityHitting()`.
  - `EventBlock.java`: `edge-dash` and `edge-drill` in the movement group.
  - `AuratusGem.java`: its reach capped with the Edge.
  - `HaloHunt.java`: `isShrine` usable by the Edge.
  - `config.yml`.
  - Tests:
    - `GemSoundsTest` (the shared sweep);
    - `AuditFixesTest` and `RoundThreeTest` (pinned values);
    - `SpecialItemsTest`, `OverlayAnimTest` and `CameraOverlayTest` (the pack's name).
  - `resource-pack/`.

## Tested
- Compiles against paper-api 1.21.11; **all 387 tests pass**.
- Covered:
  - mana costs, refill, refund, the time to full, and the bar's fill;
  - the drill charge (what counts, the 20 cap, the glint rule, reset on death);
  - the drill path (20 blocks, the 40-tick cap) and the 3×3 tunnel at right angles to it;
  - double-tap timing (too slow, held, a third tap) and per-key detection;
  - 2 charges with ground recharge, and the dash direction for each key and facing;
  - the slash arc: every point at the radius, 10 blocks along the curve, its middle where you look, flat when level, at 45° down deepest in the middle with its ends rising, at 45° up tilted the other way, and its blocks gap-free;
  - the never-break list, the keep-out checks and the right-tool drops;
  - slash damage once per target, the cut band, never yourself;
  - the parry window, reflect and gaps, never on a cancelled hit;
  - the item, uniqueness and ground-protection code, and the old keys gone.

## Not tested
- **Nothing in game.** That includes:
  - every particle, sound and timing;
  - the reach in practice;
  - whether the XP-bar display holds when you pick up real XP (it's re-sent every 2 ticks);
  - the dash's feel and wall stop;
  - the slash and drill breaking real terrain;
  - the parry against real arrows;
  - the pack model in a client.

## In-game test plan
1. **Reach:** `/blissop pris` gives the new greatsword. Hit a friend from about 4.5 blocks: it lands. Swap to another item: 3-block reach again.
2. **Dash:** jump and double-tap D. You dash right and up with a soft chime, and rainbow and white circles hang and fade. Dash again with A. A third double-tap does nothing until you land.
3. **Slash:**
   - Double left-click a wall while looking level: a flat curved cut.
   - Look diagonally down at the ground and do it again: it digs in diagonally.
   - A friend on the line takes damage.
   - At spawn and on bedrock nothing breaks.
4. **Parry:**
   - Right-click just as a friend swings: no damage for you, they take some back, and white star sparkles burst.
   - Right-click more than half a second early: the hit lands.
5. **Drill:**
   - Enchant the Edge: no shimmer.
   - Hit friends 20 times: it shimmers and says READY.
   - With full mana, jump, double-tap S, then double left-click within 2 s: the helix spins up, then you drill forward through the terrain, and a friend near the path is pulled in and takes 5 hearts before armour, once.
6. **Mana:** use abilities until mana is low. The XP bar's fill shows your mana and your level number stays. The parry still works when you have 15.
7. **Uniqueness:**
   - Die with the Edge: it drops and the killer can pick it up (announced).
   - Try a chest, a bundle or an item frame: refused.
   - Throw it in lava: it floats.
   - `/blissop pris` again: the old one vanishes when seen, with a console line.

# Round 3: hold-to-use off-hand abilities, Dash, Blur main hand; Blur kick, Thunderstep 5 blocks

## Blur kicks players
- **Most likely cause (not confirmed; there's no log):** each clone was a Mannequin, a new entity (1.21.9) copying the caster's full profile and skin. Clients on 26.3 joining a 1.21.11/26.2 server go through ViaVersion, which has to rewrite the Mannequin's entity data for them. If that rewrite is wrong, the client can't read the packet and disconnects with a protocol error, which looks like a kick for everyone who sees the clone.
  - Blur never actually triggered before round 2, so round 2 was the first time testers saw these Mannequins.
  - The swing, the diamond-sword equipment, the cosmetic lightning and the clone's removal are standard packets, so they're unlikely causes. Clones aren't teleported any more either.
- **Fix:**
  - **`abilities.blur.clone-type`:**
    - **`fallback` (default):** an armour stand with arms, your head, a copy of your armour and a diamond sword. Its swing is the sword arm raised and brought down. No Mannequin and no copied-profile entity.
    - **`mannequin`:** the round 2 clone.
    - **`citizens`:** a Citizens player NPC with your skin, if Citizens is installed.
  - **Every spawn is wrapped:** a failure is logged ("Blur clone (type) couldn't spawn: …", at most once a minute per type) and replaced by the armour stand. If that fails too, the hit simply has no clone. The swing is wrapped the same way. A clone failure can never break the hit.
- **Citizens is optional** (`softdepend`). It isn't compiled against, because its download site is blocked from this build machine: it's reached by reflection through its public API, and any mismatch falls back to the armour stand.
  - NPCs live in an in-memory registry, so nothing is written to Citizens' files.
  - Your own skin comes from your profile, so nothing is looked up online.
  - The diamond sword goes through Citizens' Equipment trait.
- Everything else about Blur is as in round 2: the lightning, the 7 HP hit with armour counting, the 10-tick limit and max 3.
- **ViaVersion:** I couldn't see your `plugins/` folder (this session only has the plugin source). A 26.3 client can only join an older server through ViaVersion, so it's almost certainly installed. Update it; if a newer ViaVersion translates Mannequins correctly, `clone-type: mannequin` can come back.
- **Not changed:** Astral Projection's body is also a Mannequin. If projecting kicks people too, that confirms the cause, and it should get the same switch.

## Thunderstep only moved about 1 block
- **Cause:** round 2's path check treated any rise in the ground as a wall, even 1/16 of a block, because it measured from your exact feet height. A dirt-path or farmland edge, a slab you step onto, or a 1-block rise stopped the dash, so in a normal field it rarely got past a block or two. The dash was also only 3 blocks, as an instant teleport.
- **Fix:**
  - **Distance:** `abilities.thunderstep.dash-distance: 5` blocks, the level way you face, still an instant teleport plus Speed IV for 5 s.
  - **Steps:** it steps up onto anything up to 1 block higher (slabs, stairs, path edges, a step in the ground) when there's room on top.
  - **What stops it:** only a wall 2 or more blocks high, or no headroom on the step.
  - **Never stops it:** the floor or the block you stand in (slabs, carpet, stairs), grass, flowers or thin snow.
  - **The swap** (aiming at a player within 10 blocks) is unchanged.

## Off-hand abilities need a hold
- **What changed:** Crisp, Thunderstep, Pockets, Vitality Vortex, Dimensional Drift, the Bounty Hunter board, Kinetic Burst and Double Jump's off-hand trigger now fire only after right-click is held with the gem in the off hand.
  - **How long:** `abilities.hold-ticks: 15` (0.75 s), with `abilities.hold-ticks-per-gem.<gem>` overrides.
  - **While it fills:** a bar in the gem's colour on the action bar (the gem HUD stays off it), a soft rising chime (`sounds.general.hold-charge`) and gem-coloured particles at the off hand.
- **What cancels it**, costing nothing and starting no cooldown:
  - letting go (no click for more than `abilities.hold-release-ticks: 6`; the client repeats a held click about every 4 ticks);
  - a hotbar change, the gem leaving the off hand, or the hand-swap key;
  - death, logout, world change;
  - a hit, with `abilities.hold-cancel-on-hit: true` (default false).
- **Firing:** when full it fires once; holding on doesn't repeat it, so you let go and hold again for the next use.
- **Never starts or fills a hold:**
  - eating or drinking;
  - placing a block;
  - bows, crossbows, shields, tridents, buckets, pearls and other usable items;
  - an item already in use;
  - doors, chests, buttons and other interactable blocks (unless sneaking);
  - right-clicking an entity.
- **Unchanged:** Double Jump on double-tap space, feeding Flux an ingot (a click), every main-hand power, and mythics in the off hand.
- **Lore lines changed:**
  - `GemType`: every gem's ability line now says "[Hold right-click (off hand)]":
    - Bounty Hunter, Crisp, Thunderstep (also "dash 5 blocks"), Pockets, Kinetic Burst, Dimensional Drift and Vitality Vortex;
    - Double Jump reads "[double-tap space, or hold right-click (off hand)]".
  - `GemManager`: the Drift and Vortex item lines.

## Dash damage
- **New value:** `abilities.dash.contact-damage: 3.7` (was 4.0). It's still armour-piercing and still at most once per target every 10 ticks.
- **What a player takes:** ×3 multiplier = 11.1 HP before Protection. Through Protection IV on all four pieces (−64%) that's 4.0 HP, **2 hearts per hit**. With no Protection it's 11.1 HP (5.5 hearts), whatever the armour.
- **Existing servers:** a config still on 4.0 moves to 3.7 once (balance-version 13).

## Blur only with the gem in the main hand
- **`abilities.blur.trigger: main-hand`** (or `either-hand`, kept for later). A sword hit with the gem in the off hand makes no clone.
- **No config to move:** round 2 had no such key, so there's nothing to update. The default makes it main-hand everywhere; a config that was set to `either-hand` moves once.
- **Lore:** "Blur [Hit with the gem in your main hand]".

## Files
- **New:**
  - `AbilityHold.java` (the hold), `HoldMath.java` (its rules), `CitizensClone.java` (optional Citizens clones);
  - tests `HoldTest.java` (4) and `RoundThreeTest.java` (8).
- **Changed:**
  - `GemListener.java`: the off-hand clicks go to the hold; the Blur main-hand check; the Dash default; the 5-block step-up Thunderstep.
  - `BlurClones.java`: the clone types, safe spawning with logging, the armour stand and its swing.
  - `BlurMath.java` (`handOk`) and `ThunderstepMath.java` (`path` with step-up).
  - `GemType.java` and `GemManager.java` (lore).
  - `SoulboundGemsPlugin.java`: registering the hold; the balance-version 13 update.
  - `config.yml` and `plugin.yml` (`softdepend: [Citizens]`).
  - Tests `BlurTest`, `AuditFixesTest` and `FixesRoundTwoTest`: their checks of the old code updated.

## Tested
- Compiles against paper-api 1.21.11; **all 375 tests pass**.
- **Covered:**
  - **The hold:** fires once at 15 ticks, not before and not twice; a tap or a halfway let-go does nothing; the ignored clicks; the bar.
  - **Thunderstep:** full 5 blocks on open ground and on slabs, carpet, stairs and a dirt-path edge; stops before a 2-high wall at 3 blocks; steps up 1 block but not under a low ceiling; the swap is kept.
  - **Dash:** 2 hearts through Protection IV, and the 4.0 → 3.7 update.
  - **Blur:** the main-hand rule, and that a failing spawn (even a missing class) returns no clone and logs instead of throwing.

## Not tested
- **Nothing in game.** That includes:
  - whether the Mannequin really is what kicked players (no log);
  - the armour stand's look and arm swing;
  - the Citizens path: written by reflection without its jar; any mismatch falls back to the armour stand;
  - how the hold feels with real client click timing.

## In-game test plan
1. **Blur:** hit a friend 10 times with the Speed gem in your main hand. Clones appear with lightning, and nobody is kicked (check both players and a third watching). Hit with a sword and the gem in the off hand: no clone.
2. **Thunderstep:** in an open field you dash 5 blocks. Toward a wall you stop at the wall. On slabs and carpet, and across a dirt path: the full distance. Aimed at a player: you swap.
3. **Dash** into a friend in Protection IV diamond: about 2 hearts.
4. **The hold:** Fire gem in the off hand.
   - Tap right-click: nothing.
   - Hold under a second: the bar fills and Crisp fires once.
   - Let go halfway: nothing, and no cooldown.
5. **No accidents:** eat food and place blocks with the gem in the off hand: no ability fires. Double Jump still works on double-tap space.

# Puff: no more creative flight

## Cause
Double Jump is detected the usual way: Puff turns on `allowFlight`, so a double-tap of space asks to start flying, and Puff cancels that and jumps instead. Two things went wrong:
1. **Nothing ever turned `allowFlight` off again**, except inside a blocking event. Swap Puff out of your hands, log out and back in, die, or change worlds, and you still have `allowFlight`, but the double-tap no longer belongs to Puff. The toggle wasn't cancelled, so you flew for real. Logging out also saved `allowFlight` with the player, so it survived relogs and restarts.
2. **Energy mismatch:** flight was turned on at any energy where passives work, but the double-tap was only cancelled at an energy where powers work. Damaged (2) allows passives but not powers, so a Puff holder at energy 2 could fly while holding it.

## Fix
- **Real flight is never possible.** Puff's `allowFlight` is marked on the player. That mark is saved with the player, so a crash can't leave one without the other.
  - A double-tap with Puff's flight is always cancelled, whatever the gem, energy or cooldown. When the jump is usable, it's a Double Jump as before.
  - A player with Puff's flight is never left flying; this is checked every 2 ticks.
- **When it's on:** Puff turns it on only on the ground, while all of this holds:
  - Puff is in either hand and its energy allows powers;
  - the gem isn't disabled;
  - no event blocks double-jump (Motion, the Heretic's Games' rests);
  - the jump is off cooldown.
- **When it goes off:**
  - right after you double jump, while the jump cools down;
  - when Puff leaves your hands;
  - when the gem is disabled, Broken or blocked;
  - on death, logout, world change and plugin disable;
  - after a crash, on the next join.
- **Other flight is never touched.** Flight from `/fly`, creative, spectator or another plugin isn't Puff's: Puff never turns it on over someone else's flight, never turns it off, and never cancels its double-tap. A game mode change makes Puff forget its part.
- **One-time clean-up** (`puff.clear-old-flight: true`): the first time each player joins on this version (or is online when it loads), flight an older Puff left on is turned off. Ops and players with `soulbound.flight.keep` or `essentials.fly` are skipped.

## The other abilities, checked
- **Saved and put back flight, now fixed:** Relay's air-swim (Temporal Divinity), the Time Dilate domain, the Revenant's suspension, and the Heretic's Games stash all saved `allowFlight` and restored it later. A Puff grant saved by them would have come back after Puff stopped wanting it. They now save it without Puff's part; Puff gives it back itself when it's wanted.
  - Each of them turns `allowFlight` on only for its own duration, to stop vanilla's anti-hover kick, and cancels any attempt to fly meanwhile. That part was already fine.
- **No change needed:**
  - Auratus only reads whether you're flying.
  - The Golden Drill uses velocity, not flight.
  - Astra's projection and Unbounded go through spectator mode, and leaving spectator resets flight itself.
  - The Heretic's Games' low gravity is an attribute.

## Not handled
- A survival player whose flight came from somewhere other than Puff is left alone: the plugin can't tell `/fly` from any other source. The one-time clean-up covers the leak from older versions.

## Files
- **`GemListener.java`:**
  - the Puff flight tick for every player and the new double-tap handler;
  - the death, quit, join, world and game mode handlers;
  - the one-time clean-up and the shutdown.
- **`PuffMath.java`:** the flight rules.
- **`TemporalFlow.java`, `TemporalDomain.java`, `RevenantMace.java`, `HereticGames.java`:** they no longer save Puff's flight.
- **`config.yml`:** `puff.clear-old-flight`.
- **`plugin.yml`:** `soulbound.flight.keep`.
- **New test:** `PuffFlightTest.java` (5 tests).

## Tested
- Compiles against paper-api 1.21.11; **all 363 tests pass**.
- Covered:
  - the flight rules (every condition);
  - the always-cancelled toggle, and that only Puff's own flight is ever touched;
  - every way out turning it off;
  - the clean-up's exemptions;
  - the four systems not saving Puff's flight.

## Not tested
- Nothing in game.

## In-game test plan
1. **Survival with Puff:** a double-tap of space gives a double jump, never flight. Double-tap and hold, spam it, try it mid-air: no flight.
2. **Ways out:** swap Puff out, die, log out and back in, change worlds: no flight.
3. **Others' flight:** `/fly`, or creative from an admin, still works with Puff held.

# Speedy Storm: only the aimed strike

- **What changed:** Speedy Storm is now only the strike where you aim. Each cast is one particle bolt where you're looking, within 30 blocks. Everyone within 3 blocks of it, except you and your trusted players, goes up one Slowness level (I, II, then III at most) and can't use wind charges for 6 s. The 3 charges and their 120 s recharges are unchanged.
- **Removed:** the 30 s storm that followed you:
  - its clouds and the random bolts every 2 s;
  - Speed III for your team from those bolts, and Slowness III for enemies;
  - the Speed II the caster got.
- **Lore:** "Speedy Storm [Right-click] a lightning strike where you aim (stacking Slowness I-III, no wind charges), 3 charges."
- **Files:** `GemListener.java` (the following storm, its tick and clouds removed), `GemType.java`, `config.yml` (a comment), `StormTest.java`.
- **Tested:** compiles against paper-api 1.21.11; all 358 tests pass. **Not tested in game.**
- **In-game test plan:** cast Speedy Storm at an untrusted friend. A bolt lands on them, they're slowed and can't throw wind charges, and nothing follows you around afterwards.

# Speedy Storm: a strike where you aim

- **What it does:** each Speedy Storm cast now also strikes once where you aim, alongside the storm that follows you as before. The spot is the block you're looking at within 30 blocks, or 30 blocks ahead on the ground if you aren't looking at one. The bolt is drawn in particles like the storm's own, so there's no loud thunder.
- **Who it hits:** everyone within 3 blocks of the strike, except you and your trusted players.
  - **Stacking Slowness:** they get one more level than they have now: I, then II, then III at most. Each cast's strike adds a level, and Speedy Storm has 3 charges.
  - **No wind charges:** they can't use them while the Slowness lasts (6 s, restarted by each strike).
- **Config:** `abilities.storm.cursor`: `range` 30, `radius` 3, `seconds` 6, `max-slowness` 3.
- **Lore:** it mentions the strike.
- **Files:** `GemListener.java` (`stormCursorStrike`), new `StormMath.java` (the stacking), `GemType.java`, `config.yml`, new `StormTest.java` (2 tests).
- **Tested:** compiles against paper-api 1.21.11; all 358 tests pass. **Not tested in game.**
- **In-game test plan:**
  1. Aim at a friend who isn't trusted, 15 blocks away, and cast Speedy Storm: a bolt lands at them. They get Slowness I and can't throw a wind charge.
  2. Cast twice more: Slowness II, then III.
  3. A trusted player standing in the strike is untouched.

# Fixes from the practice server, round 2

## 1. Life: infinite absorption
- **Cause:** the passive runs every 2 ticks, not every 2 seconds (`passives.tick-seconds` is capped by `actionbar.update-ticks: 2`). It re-added Absorption II every time, and re-adding Absorption refills the yellow hearts, so they came back every 2 ticks. My last fix ("only when the effect has run out") made that about every 15 s, which is still too often in a fight.
- **Fix:**
  - Absorption II now comes back only when you have no yellow hearts left and haven't taken damage for `life.absorption.refill-after-seconds` (15). It never refills during a fight.
  - The golden apple bonus is unchanged: one level higher, once per apple.
- **Regeneration had the same cause the other way round:** re-adding Regeneration I (4 s) every 2 ticks restarted its countdown each time. Minecraft only heals when that countdown reaches its next heal mark (every 50 ticks for level I), so the passive regen never healed at all. It's now re-added only as it runs out, and heals at the normal rate (1 HP every 2.5 s). A stronger Regeneration from something else (Cozy Campfire, a potion) is left alone.

## 2. Fire: autosmelt didn't work
- **Cause:** there was no autosmelt on block breaking at all. The only smelting was Crisp turning items lying on the ground into their smelted form. The lore's "Autosmelt" was never implemented.
- **Fix:** a block-drop handler. While you hold the Fire gem in either hand (either tier, not when disabled or Broken), what a block drops comes out smelted. These are exactly the blocks:
  - **Iron, gold and copper ores**, deepslate ones too (they drop raw iron, gold and copper): you get ingots.
  - **Ancient debris:** netherite scrap.
  - **Sand and red sand:** glass.
  - **Cobblestone:** stone. Cobbled deepslate: deepslate.
- **Fortune still counts:** the drops are counted before smelting, so 3 raw iron become 3 ingots.
- **Silk Touch** drops the ore block itself, which is left as it is.
- **Not smelted:**
  - Nether gold ore (nuggets) is left as it is.
  - Logs are left out on purpose, so Fire holders can still collect wood. Add `oak_log: charcoal` (and so on) to `fire.autosmelt.items` if you want them.
- The table is in config: `fire.autosmelt.items`, plus `fire.autosmelt.enabled`.

## 3. Fire: Cozy Campfire regen stopped after a few seconds
- **Cause:**
  - Placing the campfire gave the owner Regeneration II for 10 s.
  - The campfire then re-added a 3 s Regeneration every 2 ticks, which kept restarting its countdown, so it never reached a heal (the same cause as Life's regen).
  - So the heals stopped about 7 s in, once the first effect ran down.
  - Trusted players got Regeneration I the same way and never healed.
- **Fix:**
  - While the campfire burns (60 s), the owner and their trusted players inside it get Regeneration II for 2 s, refreshed once a second. That heals about 1 HP a second the whole time and ends within 2 s of stepping out or the fire going out.
  - The one-off effect at placement is gone.
  - Enemies inside keep burning as before.

## 4. Speed: Blur
- **Cause:** Blur only triggered when the hit was made with the Speed gem itself in your main hand. A sword hit with the gem in the offhand never counted.
- **The new Blur** (the old run of up to 3 following clones is removed):
  - **Trigger:** any melee hit on a living thing while the Tier 2 Speed gem is in your main hand or off hand and its energy allows powers. At most one clone per `abilities.blur.clone-cooldown-ticks` (10).
  - **The clone:** one Mannequin appears beside or behind the target (left, right, then behind), facing them. It has your skin, a copy of your armour, and an unenchanted diamond sword in its hand, whatever you hit with; nothing it wears can drop. A cosmetic lightning bolt (no fire, no damage) strikes it, with the Blur sound.
  - **Its hit:** it swings 3 ticks later (`clone-delay-ticks`), and that's when its hit lands: `clone-damage` 7 HP, like an unenchanted diamond sword.
    - Armour counts as normal; it isn't armour-piercing any more.
    - No crit, and it's credited to you.
    - It's marked as an ability hit, so the ability-damage cap and Broken's ×2 apply.
  - **Its life:** it vanishes in yellow sparks after `clone-ticks` (8). At most `max-clones` (3) exist at once.
  - **It's only an effect:** clones can't be hit, pushed, targeted or collided with, make no sounds, drop nothing and are never saved. They're removed on logout, death, world change, chunk unload and plugin disable.
- **The 15 s Blur cooldown is gone.** Nothing else used it. Its config menu entry now sets the ticks between clones.
- **Lore:** "Blur [Hit]: each hit summons a lightning clone that strikes with your weapon".
- **Existing servers** get a one-time config update (balance-version 12):
  - clone damage 1 → 7;
  - `combo-window-seconds`, `clone-delay-step-ticks` and `cooldowns.blur` are removed.
- **Heads-up:** a vanilla lightning bolt, even a cosmetic one, makes every client nearby play loud thunder that can't be turned down. That's why Speedy Storm draws its bolts in particles. If the thunder on every Blur hit is too much, I can switch the clone's bolt to particles too.

## 5. Speed: Thunderstep
- **Cause:**
  - The audit's wall check followed your full look direction, pitch included. Players almost always look slightly down, so the first step was already in the ground and the "stop before anything solid" check stopped it where you stood.
  - Standing on a slab or path block was also treated as a wall.
  - The code never had the swap or Speed IV the lore describes; it was only a 3-block hop.
- **Fix:**
  - **Swap:** with a player you aim at within 10 blocks, you swap places; you each keep looking where you were looking. Someone in a Pantheon event or the Heretic's Games is never swapped.
  - **Dash:** otherwise you dash up to 3 blocks the level way you face, whatever your pitch, and get Speed IV for 5 s.
  - **What stops the dash:** only real solid blocks in your body's path stop it, at feet or head height. It passes grass, flowers and snow layers, and the block you stand on or in never counts.

## 6. Astra: Dimensional Drift cooldown 15 → 45 s
- **Cause of the old number:** it was hard-coded at 15 s. The config menu had a Drift setting, but it did nothing.
- **Fix:** it now reads `cooldowns.drift`, which ships at 45. It's flat, as before (Cracked or Scratched gems don't lengthen it). An existing config that holds 15 moves to 45 once (balance-version 12). The lore shows no number.

## Files
- **New:**
  - `ThunderstepMath.java` (the dash's path), `SmeltMath.java` (the autosmelt table);
  - `FixesRoundTwoTest.java` (10 tests).
- **Rewritten:**
  - `BlurClones.java` (one lightning clone per hit);
  - `BlurMath.java` (the trigger; the following/flicker/swing-order helpers are gone);
  - `BlurTest.java` (9 tests).
- **Changed:**
  - `GemListener.java`: the Life passive, the last-hurt timer, autosmelt, the campfire, Thunderstep, Drift and the Blur trigger. The old Blur run code is gone; the Puff combo reset was kept.
  - `LifeMath.java`: the regen and absorption rules, plus a vanilla regen-tick simulation for the tests.
  - `GemType.java` (Blur lore).
  - `ConfigGUI.java` (the Blur entry).
  - `SoulboundGemsPlugin.java` (the balance-version 12 update).
  - `config.yml`: `life.absorption`, `fire.autosmelt`, `abilities.blur`, `cooldowns.drift`; `cooldowns.blur` removed.
  - Tests `LifeTest`, `AuditFixesTest` and `BalanceConfigTest`: their checks of the old code updated.

## Tested
- Compiles against paper-api 1.21.11; **all 356 tests pass**.
- **Covered:**
  - the absorption refill rule;
  - a tick-by-tick simulation of how vanilla Regeneration heals. It shows the old Life and campfire refreshes never healed, and the new ones heal at the normal rate (Life) or about once a second (campfire);
  - the autosmelt table, and that the config matches it;
  - the Thunderstep path: open ground, a slab underfoot, a wall, a head-height block, no flat direction;
  - Thunderstep's swap and dash code;
  - the Blur trigger (either hand, Tier 2, energy, never a clone's own hit), the clone's placement and facing, and its damage, life and cleanup;
  - Drift's 45 s, and the old-config updates.

## Not tested
- Nothing in game. In particular:
  - the clone's look (Mannequin, sword, swing timing);
  - how loud the cosmetic lightning is;
  - the autosmelt drops with real Fortune;
  - the swap's feel.

## In-game test plan
1. **Life:** take damage until the yellow hearts are gone. They don't come back until you've gone 15 s without taking damage. Passive regen visibly heals.
2. **Fire autosmelt:** mine iron, gold and copper ore (and the deepslate ones) with a Fortune pickaxe: ingots drop, more than one with Fortune. Sand gives glass, cobblestone gives stone.
3. **Cozy Campfire:** place it and stand in it for 30 s. You regenerate the whole time, and a trusted friend does too.
4. **Blur:** hit someone with a sword, Speed gem in your off hand. A clone holding a diamond sword appears beside them with a lightning strike, swings, they take a hit, and it vanishes.
5. **Thunderstep:** try it in an open field, through tall grass, at a wall (you stop in front of it), and aimed at a player (you swap).
6. **Astra:** Drift's cooldown shows 45 s.

# Flux copper nerf, Life absorption bonus

- **Copper feeds Flux 3 W an ingot** (was 12), so a full 100 W takes 34 ingots instead of 9. Netherite 10, gold 8 and iron 5 are unchanged, and copper is now the cheapest per ingot.
  - **Existing servers:** a one-time config update (balance-version 11) changes `flux.watts.per-ingot.copper` from 12 to 3. It only does this if the value is still the old default of 12; a value you set yourself is left alone.
  - The Flux gem's lore says 3 too.
- **Life: absorption from anything else is one level higher** while you hold an active Life gem.
  - **Examples:** a golden apple gives Absorption II instead of I, an enchanted golden apple V instead of IV, a totem II instead of I. Potions count too.
  - **No double-boosting:** Life's own Absorption II and the boosted effect come from the plugin, so they are never raised again. Effects from commands aren't touched either.
  - The gem's lore already promised "bonus absorption from gapples"; until now that bonus was never applied.
- **Files:**
  - `FluxPower.java`, `GemType.java`, `config.yml`;
  - `SoulboundGemsPlugin.java` (the version 11 update);
  - `GemListener.java` (`onLifeAbsorption`);
  - tests `FluxTest.java` (the copper value; the test was named "copperIsBest" and is renamed) and `LifeTest.java` (1 new test).
- **Tested:** compiles against paper-api 1.21.11; all 350 tests pass. **Not tested in game.**
- **In-game test plan:**
  1. Feed a Flux gem copper ingots: 3 W each.
  2. Hold a Life gem and eat a golden apple: you get Absorption II (4 yellow hearts), not I.
  3. Eat one without the gem: Absorption I as normal.

# Life: no more endless absorption

- **The bug:** Life's passive re-added Absorption II on every passive tick (about every 2 s), which refilled the 4 yellow hearts each time. In a fight that was nearly unlimited absorption.
- **The fix:** Absorption II (15 s) is now given only when you don't already have it. Hearts you lose come back only after the effect runs out and the next tick gives it again. Regeneration, Saturation and the Wither removal are unchanged.
- **Files:** `GemListener.java` (the Life passive) and `LifeTest.java` (1 new test).
- **Tested:** compiles against paper-api 1.21.11; all 349 tests pass.
- **Not tested in game.**
- **In-game test plan:** hold a Life gem and get hit until the yellow hearts are gone. They should stay gone until the 15 s effect ends, not come back within about 2 s.

# Mythic events: The Lost Halo and The Heretic's Games

How the Auratus and the Heretic enter a season. Both are run by admins (one of each at a time), saved to disk, and configured under `events.halo` and `events.heretic-games` in config.yml (every key commented). Built with your six defaults, and your change to 6: fragments float on lava and never burn, and the void sends them to world spawn.

## The Lost Halo (`/halo`, permission `soulbound.halo.admin`)
- **Hiding fragments:**
  - `/halo give <1-5>`: Halo Fragment n, item model `blissgems:halo/fragment_<n>`, with a unique id. Hide it in a chest. A new fragment n makes every older copy of n void.
  - `/halo reliquary <1-5>`: the quartz-and-gold shrine (`blissgems:halo/reliquary`, one block, over a barrier) on the block you look at, with fragment n floating above it at 0.7 scale. The fragment spins and bobs, with small WAX_OFF and END_ROD sparkles only for players within 8 blocks. No beam, no glow.
  - **Taking it:** right-click the fragment. It flies into your hand with a soft chime, and the shrine crumbles (gold and quartz pieces, a crumble sound); the display, barrier and click box all go. Before the hunt starts, only admins can take one.
  - **Reliquaries:** unbreakable (breaking, pistons, explosions), saved in halo.yml, and rebuilt on enable and chunk load. Their displays are never saved with the chunk, so they are never doubled. `/halo reliquary remove <n>` removes one.
- **`/halo start [force]`:**
  - Refused if an Auratus is in an online inventory or ender chest, lying loose, or was given out by an earlier hunt; `force` overrides.
  - Three tolls of a layered deep bell, a golden sky fading out (the gold overlay), and the title "ᴛʜᴇ ʜᴀʟᴏ ʜᴀꜱ ꜰᴀʟʟᴇɴ" / "ꜰɪɴᴅ ɪᴛꜱ ᴘɪᴇᴄᴇꜱ".
- **The hunt:**
  - A first find is announced as "ᴀ ʜᴀʟᴏ ꜰʀᴀɢᴍᴇɴᴛ ʜᴀꜱ ʙᴇᴇɴ ꜰᴏᴜɴᴅ (2/5)", never saying who. Holders are never shown.
  - Copies are deleted: a second copy in one inventory, or a copy of one that someone online really holds.
  - **Fragments can't be kept safe:** no dropping, containers, ender chests, Pockets, bundles, item frames, armour stands, pots, shelves, hoppers, mobs, crafting, smithing or anvils. Admins can still hide them in chests before the hunt, or in creative during it.
  - **Death and logout:** every fragment drops where the player was, even with keepInventory.
  - **On the ground:** fragments never despawn, can't be destroyed, float on lava, never burn, and the void returns them to that world's spawn. A faint gold beam shows after 60 s on the ground.
- **The claim** (3 distinct fragments, `fragments-needed`, never in creative):
  - The player is held where they stand for 3 s and can't be hit. This uses a damage cancel, so no Invulnerable flag can stick after a crash.
  - Four gold chains lower the Auratus into their hand. Everyone gets three bells, the gold flash and the title "<name> ʜᴀꜱ ʙᴇᴇɴ ʜᴀʟᴏᴇᴅ" (scrambled while they're invisible).
  - Every other fragment vanishes: online, on the ground and in loaded chests now, in unloaded chests as they load or open, and from offline players when they join.
  - A restart or logout mid-scene still gives the Auratus. The hunt is marked as won, so the next `start` needs `force`.
- **`/halo status`** shows where each fragment is (holder, container or ground coordinates, or reliquary). **`/halo stop`** deletes every fragment and reliquary.
- **A restart resumes the hunt** (halo.yml).

## The Heretic's Games (`/hgames`)
- **Setup (admin, `soulbound.hgames.admin`):**
  - `pos1`, `pos2`, then `arena set <name>`. The box's bottom is where Rising Lava starts.
  - `arena use|list`, `spawn add` (8 or more), `spawn clear`, `lobby set`, `open`, `start [force]`, `stop`, `status`.
  - Players (`soulbound.hgames.play`, everyone by default) use `join`, `leave` and `status`.
  - `start` needs 4 players and is refused while a Heretic exists (online, ender chest, on the ground, in a player's stash, or given out before), unless you add `force`.
- **Joining:**
  - The whole inventory, XP, health, food, effects, game mode and position are written to `heretic-games-stash/<uuid>.yml` before anything is taken.
  - Mythics go into the stash; the standard gem and the Gold Gem stay and work.
  - Players wait in the lobby in adventure mode and can't be hurt.
  - **Everything comes back** on leave, the end, logout, `/hgames stop`, plugin disable, or a crash (on their next join).
- **Rounds** (5 by default):
  - Each round has a random kit and a random curse, never the same curse twice in a row.
  - A 5 s title ("ʀᴏᴜɴᴅ 2: ᴍᴀᴄᴇ · ʟᴏᴡ ɢʀᴀᴠɪᴛʏ") shows with everyone held at a random spawn.
  - A round ends with one player left, or after 180 s. When time runs out, the players still standing are placed by health, then by kills that round.
  - **A lethal hit never kills.** The player falls and spectates inside the arena until the next round, keeping everything.
  - **Points:** 5 / 3 / 2 for the top three, plus 1 per kill (the last hit within 10 s, so a fall or lava after a hit counts too).
- **Intermissions** (15 s):
  - No damage of any kind. Everyone is healed, fed and cleansed, and a boss bar shows the standings.
  - Gem powers that move anyone are blocked: `event-blocked-powers.heretic-games-rest`, which is teleport, astral, repurpose, movement and pockets.
  - During rounds the block list is `heretic-games` (astral, repurpose, pockets). Pockets is blocked because it would reach past the stash.
- **The kits** (`/hgames kits`):
  - **The list:** left-click edits a kit, right-click turns it on or off, shift-right-click deletes it (it asks first). "New kit" asks for a name in chat.
  - **The editor** is laid out like your inventory: armour and offhand on top, then the main rows, then the hotbar. Its buttons are Save, Cancel, Clear, Copy my inventory and Give me this kit.
  - **It holds copies only:** your own items never move, and the cursor is cleared when it closes. Gems and Halo fragments are refused.
  - **Storage:** `heretic-games-kits.yml` holds the exact items. The six default kits are written on first run: archer, trident (Riptide III), mace (+16 wind charges), axe and shield, naked (8 steak), sword.
  - **Kit items are tagged:** taken back at each round's end, never dropped or picked up by anyone else.
  - **Rule exceptions for kit items:**
    - Kit maces aren't counted or tracked by the 3-mace limit. Density and Breach are still capped, and the glide smash rule still applies.
    - The kit trident has no riptide fight cooldown, and Riptide works anywhere, not only in water or rain.
    - The 5 s wind charge cooldown stays.
- **The curses** (one class each, every one configurable under `curses.<id>`, each with `enabled:`):
  - **low-gravity:** gravity ×0.35, plus 10 safe-fall blocks.
  - **swap:** everyone trades places every 25 s; nobody keeps their own spot.
  - **gem-roulette:** every 30 s your standard gem becomes another, at the same tier and energy. The Gold Gem is skipped. Your real gem and your exact cooldowns come back at the round's end; the real gem is on disk first, so it survives a crash.
  - **no-sprint:** sprinting is cancelled; food stays above 6.
  - **bloodthirst:** no natural healing. After 6 s without landing a hit you bleed 1 HP every 3 s, never below half a heart. Each hit you land heals 1 heart.
  - **rising-lava:** a layer of lava every 20 s, up to 6 layers, air only, from the box's bottom. It's in the crash-safe LandWorks ledger and all goes back at the round's end.
  - **blind:** Darkness, plus the nearest player's heartbeat, louder and faster the closer they are.
  - **fists-only:** the kit's weapons go (armour and food stay), Strength II, and no projectiles.
  - **reverse-knockback:** a hit pulls you toward the attacker.
  - **one-shot:** 1 heart (absorption removed), a bow and 64 arrows, whatever the kit.
- **The Blood Duel:**
  - The top two fight. A tie for second goes to kills, then a coin flip.
  - Duel kit: `duel-kit: sword`. When the 180 s run out, more health wins, then more points.
  - Everyone else spectates.
- **The finish:**
  - The winner is lifted 3 blocks in the Heretic's blood fountain (visuals only).
  - Everyone online hears a heartbeat and sees the title "<name> ʜᴀꜱ ʙᴇᴇɴ ᴄʜᴏꜱᴇɴ ʙʏ ᴛʜᴇ ʜᴇʀᴇᴛɪᴄ".
  - Then everyone's inventory comes back, the Heretic goes into the winner's hand, and everyone goes to the lobby.
- **Season points** go through the Pantheon link, as Solstice event points on track `heretic-games`: 10 / 6 / 4 for the top three and 1 for every other finisher.
- **The arena keeps its players:**
  - Anyone else inside is set down just outside the box (admins in creative or spectator can watch).
  - A player outside is brought back, and teleports out are cancelled.
  - Players can't open chests or ender chests, break or place blocks, or drop items.
- **Counts as a Soulbound event:** no Pantheon kill points, no energy loss, no gem drops, no Gold Gem release or Revenant shatter.
- **Leaving:**
  - A leave or logout counts as falling; the last hitter gets the kill.
  - A duelist who leaves forfeits.
  - Under 2 players, the tournament is cancelled with no Heretic and no points.
- **A restart cancels it cleanly:** stashes return, the lava goes back, roulette gems are replaced by the real ones, and curse attributes come off. Nobody gets the Heretic or points.

## Pantheon 2.3.0
- **Event points:** their own Solstice ledger (`solstice.yml`, `players.<uuid>.events.<track>`).
  - **Season score:** Pantheon (best 4 of 5) + kills + event points. Eligibility still takes 4 Pantheon tracks.
  - **Where they show:** `/standings` and `/solstice` show "+ events N (heretic-games 10)".
  - **The API:** `PantheonPlugin.awardEventPoints(UUID, String, int)` is what Soulbound calls.
- **Version:** bumped from 2.2.0 to 2.3.0 because of the new API. The README covers event points.

## Also fixed
- **Shelves (1.21.9) could take a gem out of your hand** without a menu. The gem guard now treats every `*_SHELF` like a decorated pot.

## Decisions I made where the prompt left room
- **Timeout placings:** the players still standing are placed by health, then by kills that round.
- **"1 for every finisher":** the top three get 10 / 6 / 4 and everyone else who finished gets 1. If you meant +1 on top for everyone, change `season-points` to [11, 7, 5].
- **My own numbers:** Bloodthirst's design, Swap every 25 s, low gravity ×0.35, and the 16-block lobby leash (`lobby-radius`). All of them are in config.
- **Ender chests** aren't stashed. They're left untouched and can't be opened during the tournament.
- **Sounds:** `halo` and `heretic-games` count as event families, like capture and prophet. The Halo reuses the bell and the games reuse the Heretic's heartbeat; the sound test now treats them that way.
- **Arena spawns, the lobby and stash return spots** are saved as plain text. A world that isn't loaded yet then can't break the file.

## Known, not handled
- **A Pantheon event stashes inventories too.** A fragment carried into one is out of the hunt until Pantheon gives it back.
- **Copper golems** (1.21.9) moving items out of copper chests aren't checked. Don't hide fragments in copper chests.
- **Rising Lava** fills the whole box footprint at once per layer. In a very big arena (100 × 100 is 10,000 blocks a layer) that may hitch for a moment.
- **`/solstice points reset`** wipes kill points only, not event points.

## Files
- **Soulbound, new:**
  - `HaloMath.java`, `HaloHunt.java`, `HaloCommand.java`;
  - `GamesMath.java`, `GamesKits.java` (kit store and menus), `HereticCurses.java` (the 10 curses), `HereticGames.java`, `GamesCommand.java`;
  - tests `HaloTest.java` (12) and `GamesTest.java` (16).
- **Soulbound, changed:**
  - `SoulboundGemsPlugin.java`: wiring, and the tournament counts as an event in `isInSoulboundEvent` and `inPantheonEvent`.
  - `EventBlock.java`: the tournament's two lists.
  - `GemListener.java`: the cooldown snapshot and restore for Gem Roulette, Pockets refused in events, and the shelf guard.
  - `MaceRules.java` and `CombatRules.java`: kit exceptions.
  - `PantheonLink.java`: `awardEventPoints`.
  - `AuratusGem.java`: `hangingChain` for the claim.
  - `CameraOverlay.java`: `fadeOut` for the golden sky.
  - `GoldGem.java`: `flashAll` is shared.
  - `SporeFountain.java`: `stop()`.
  - `config.yml` (`events:`, sounds, blocked powers) and `plugin.yml` (`/halo`, `/hgames`, permissions).
  - `GemSoundsTest.java`.
  - `resource-pack/Relay-Temporal-Pack.zip` and its README.
- **The pack:** the repo's zip plus the new pack's 22 Halo files (fragments 1 to 5 and the reliquary). Nothing else changed; the special items and repurpose overlays are kept.
- **Pantheon:**
  - `SolsticeStore.java`, `SolsticeMath.java`, `Solstice.java`, `SolsticeCmd.java`, `PantheonPlugin.java`;
  - `pom.xml` and `plugin.yml` (2.3.0), `README.md`;
  - new `EventPointsTest.java` (3).

## Tested
- Both plugins compile against paper-api 1.21.11 (Maven, offline). **Soulbound: all 348 tests pass** (28 new); **Pantheon: all 25 pass** (3 new).
- **The Halo:**
  - fragment ids, generations and copy deletion; a find announced once and never naming the holder; the 3-fragment claim;
  - the claim scene's parts (chains, bells, flash, held in place, no Invulnerable flag);
  - every storage guard; drops on death (keepInventory too) and logout; lava, fire, void and despawn protection; the 60 s beam;
  - reliquaries saved, rebuilt and never doubled (non-persistent, despawned before spawning); unbreakable;
  - start refused while an Auratus exists.
- **The Heretic's Games:**
  - round placings (standing, then last to fall; time-up by health) and round, kill and season points;
  - no curse twice in a row over 2000 rounds, with every curse showing up; all 10 curses exist and are configurable;
  - Swap never leaves anyone in place;
  - the lava layers, Bloodthirst floor and heartbeat volumes;
  - only rounds and the duel can hurt; the rest and round block lists;
  - Gem Roulette: the real gem is on disk before the swap, then the gem and cooldowns are restored;
  - the stash: saved before anything is taken, restored on leave, logout, stop, the end and the next join after a crash;
  - the Blood Duel tie-break (kills, then a real coin flip), the duel timeout and the final order; the finish order;
  - arena box maths; the kit editor's layout round trip (all 41 slots) and its copies-only rules; the kit rule exceptions.

## Not tested
- **Nothing was run in game.** No server was started. That includes:
  - every scene, sound, title, overlay and boss bar;
  - the reliquary model's size and the fragment's height above it;
  - Riptide outside water, and the reverse knockback;
  - the kit editor's clicks in a real client;
  - the crash and restart paths.

## In-game test plan
1. **The Halo:**
   - `/halo give 1`, `2`, `3` into chests, and `/halo reliquary 4` and `5` somewhere. Then `/halo start`: three bells and a golden sky.
   - Take one fragment: the broadcast doesn't say who.
   - Die with it: it drops (and floats if it lands in lava).
   - Hold 3: you're held, four chains bring the Auratus down into your hand where you stand, and the other fragments vanish.
2. **The Heretic's Games:**
   - Set it up: `/hgames pos1`, `pos2`, `arena set test`, 8 × `spawn add`, `lobby set`. Then `/hgames open`, 4 players `/hgames join`, `/hgames start`.
   - Each round shows a kit and a curse. Try Swap, Gem Roulette (your gem changes, then your own comes back after the round) and No Sprint.
   - Try to hit someone in an intermission: no damage.
   - Also check `/hgames kits`: edit a kit, toggle one off, and make a new one.
3. **The finish:**
   - Finish with the Blood Duel. The winner rises in the blood fountain, everyone's inventory comes back, and the Heretic is in the winner's hand.
   - `/standings` shows the event points.
4. **A crash:** stop the server mid-tournament (during Rising Lava if you can) and restart. Everyone has their items back on join, the lava is gone, and nobody has a roulette gem.

# Gold Gem: the repurpose overlay is animated

## What I found first
- **The Finale's overlay** is a camera overlay: a fake helmet sent to each player (`CameraOverlay`).
  - **Fade in:** it fades in through `<style>_fade_1..N` (`finale.overlay.fade-steps`, 1 the faintest) over `fade-in-ticks`.
  - **Loop:** it then moves to the next frame `<style>_0..N-1` every `frame-ticks` (`frame-count.<style>`: gold 5, red 6). The frame is held during its flash.
  - **Style:** gold, or red during the Revenant's pulse. It fades out on its own timer.
- **The repurpose** showed one fixed texture per gem, and `showUntilRespawn` sent it again after the death.

## What changed
- **Shared helper `OverlayAnim`:** the fade-in-then-loop step and the frame/fade texture names, pulled out of the Finale.
  - **The Finale uses it unchanged:** gold/red, its own frame counts, frame-ticks, fade-in, fade-out, and the frame held during the flash.
  - **The same sequence as before:** a test replays the default gold sequence: fade 1–4, then gold_1, 2, 3, 4, 0 …
- **The victim's overlay** fades in through `repurpose_<gem>_fade_1..4` over 8 ticks, then loops `repurpose_<gem>_0..11`, one frame every 2 ticks (1.2 s a loop). It runs for the whole scene and on through the death screen, and ends at respawn.
  - **No fade-out.** Only the victim sees it; while it plays, the Finale's overlay never overwrites it.
- **`CameraOverlay.play(...)`** is the per-player animation, replacing `showUntilRespawn`.
  - **One task** runs only while someone has an animation and stops itself when none are left.
  - **Ends on:** respawn, logout, world change, `clear` and plugin disable.
  - **Through death:** an animation that plays through death is sent again after the death resets the helmet slot, then keeps looping.
- **`/goldgem testrepurpose <gem>`** now plays the overlay for you (the dummy has no screen) and clears it when the test ends. That way you can check it alone.
- **Config `gold.repurpose.overlay`:** `style: "repurpose_<gem>"` (the gem is filled in), `frame-count` 12, `fade-steps` 4, `frame-ticks` 2, `fade-in-ticks` 8.
  - The per-gem texture keys from the last change are gone. A one-time config clean-up (balance-version 10) removes them from existing configs.
- **The pack:** the repo's `Relay-Temporal-Pack.zip` is your new pack (136 repurpose overlay textures: 12 frames, 4 fades and a copy of frame 0 per gem). It keeps the Upgrader, Trader and Bottle of Energy files the new pack didn't have, and both README notes.

## Files
- **New:** `OverlayAnim.java` (shared frame/fade step and names) and `OverlayAnimTest.java` (4 tests).
- **Changed:**
  - `Finale.java`: uses `OverlayAnim`, same behaviour.
  - `CameraOverlay.java`: `play()` animations through death; `showUntilRespawn` removed.
  - `GoldGem.java`: plays the gem's animated overlay; testrepurpose shows it to the tester.
  - `RepurposeMath.java`: the overlay style per gem.
  - `SoulboundGemsPlugin.java`: the version-10 clean-up.
  - `config.yml`.
  - `resource-pack/Relay-Temporal-Pack.zip` and `overlay/README.txt`.
  - Tests: `RepurposeTest`, `CameraOverlayTest` (the Finale's textures now come through `OverlayAnim`).

## Tested
- Compiles against paper-api 1.21.11; **all 320 tests pass**.
- **Covered:**
  - the frame and fade names for all 8 gems (and that every one is in the pack);
  - the loop order (wrapping 11 → 0) and the fade-in order (1 → 4);
  - no fade means frame 0 at once;
  - the Finale's gold sequence and its config are unchanged;
  - the config, and the clean-up of the old keys;
  - the animation ending at respawn and logout, and only for the victim.

## Not tested
- **Nothing in game.** In particular, whether the client draws camera overlays on the death screen is still unknown.

## In-game test plan
1. `/goldgem testrepurpose astra`: the purple overlay fades in on your screen and swirls for the whole scene, then it's gone when the test ends. On a real victim it keeps swirling on the death screen until respawn.
2. Try two other gems: each in its own colour.
3. Start the Finale: its gold overlay is unchanged (fade in, the haze, fade out).

# Gold Gem: the new repurpose scene (no chains, no lightning)

## What changed from the plan I built
The Gold Gem was already built with the first prompt's scene: the gem rose to 7.5 blocks, four gold Auratus chains latched onto it, and cosmetic lightning struck around it. All of that is gone:
- **Removed:** the chains, the lightning, `AuratusGem.stillChain` (only the Gold Gem used it), the `repurpose.chains` / `repurpose.lightning` settings and the `chains` / `chains-snap` sounds.
- **Old servers:** a one-time config migration (balance-version 9) removes those keys from existing configs too.
- **Unchanged:** the trigger, the stun, the respawn without a gem, duplicates and the test dummy.

## The scene now (`gold.repurpose`, 5 s; every step's end time is in config)
1. **The hit (0 s):** a heavy hit sound (warden impact with a knockback thud).
2. **Torn out (0–0.5 s):** their exact gem comes out of their chest as an item display. It grows to 2.5 (`gem-scale`), with no billboard: fixed, upright, at their facing + 90°, so it's side-on. Thick white smoke (cloud and poof) bursts off its sides.
3. **Rise (0.5–2.5 s):** it rises slowly to 4 blocks above their head (`apex`), easing to a stop. White sparkles pop around it, gem-coloured orbs drift off it, and a soft hum and chime play.
4. **Look up (2.5–3.5 s):** it tips back over 0.5 s (`tilt-seconds`, smoothed) until its face points at the sky, then holds still.
5. **Quiver (3.5–4.5 s):** it shakes harder and faster: a translation jitter of up to 0.05 blocks and rotation up to 4°, every tick with interpolation 1. A strain of amethyst cracks and chimes rises in loudness and pitch, and a few white sparkles flick off it.
6. **Shatter (4.5 s):** it breaks in mid-air: its own pieces (item particles of the gem), gem-coloured dust, a white flash of end rods and sparkles, and a crack-and-amethyst shatter sound.
7. **Absorbed (4.5–5 s):** the shards stream as a gem-colour-and-gold trail into the holder, wherever they are. It ends in a gold burst at them and a deep chime only they hear.
- **Then:** "<victim>'s soul was repurposed." and a normal death: their items drop, the gem doesn't, and the death screen appears.

## Things you asked me to tell you
- **The victim's view:** I didn't use spectator mode. The victim would have to be put back into survival before the death, and that's the risky part we built Astral Projection's restore around. Instead, their camera turns every tick to keep their gem centred, from their own body (they never move). You can turn it off with `follow-camera: false`.
- **The overlay through the death screen:**
  - The death resets their helmet slot on their screen, so the plugin sends the overlay again one tick after the death and clears it when they respawn.
  - **I can't test here whether the client draws camera overlays on the death screen.** If it doesn't, they'll see it until the moment they die.
- **Overlay textures to make:** `assets/blissgems/textures/overlay/repurpose_<gem>.png` for astra, fire, flux, life, puff, speed, strength and wealth: smoke at the edges in that gem's colour, full screen like `gold_0`.
  - Then set `gold.repurpose.overlay.<gem>: blissgems:overlay/repurpose_<gem>`.
  - Until then it's `gold_0`; a missing texture would show as the purple-and-black square.
- **The pack:** the repo's pack already has every Gold Gem look (`blissgems:gold/gold_gem_<bits>`, 255 combinations, since `00000000` can't happen, plus the animated `gold_gem_awakened`). No new pack came with this message, so nothing was merged.

## New config (`gold.repurpose`)
- **Steps:** `seconds`, `steps.torn-out / rise / look-up / quiver`, `tilt-seconds`.
- **The gem's motion:** `gem-scale`, `apex`, `quiver-blocks`, `quiver-degrees`.
- **Particles:** `particles.smoke / sparkles / orbs / shatter / trail`.
- **Camera, overlays, messages:** `follow-camera`, `overlay.<gem>`, `message`, `respawn-message`.
- **Sounds** (`sounds.gold`): `repurpose-hit`, `repurpose` (the rise), `repurpose-strain`, `repurpose-shatter`, `absorb` (the deep chime).

## Files
- **New:** `RepurposeMath.java` (the steps, easing, tilt, quiver and trail; tested) and `RepurposeTest.java`.
- **Changed:**
  - `GoldGem.java` (the scene, shatter, shard stream, follow camera, overlay through death);
  - `CameraOverlay.java` (`showUntilRespawn`);
  - `AuratusGem.java` (`stillChain` removed);
  - `SoulboundGemsPlugin.java` (the version-9 config clean-up);
  - `config.yml`;
  - `GoldTest.java` (now checks there are no chains and no lightning).

## Tested
- Compiles against paper-api 1.21.11; **all 316 tests pass**.
- **Covered:** the step timings and order (even with badly ordered config), the easing rise, the size, the tilt, the quiver growing to the break, the trail, the side-on yaw, the config and sounds, and that the old keys are gone.

## Not tested
- **Nothing in game.** That includes how the gem looks side-on at 2.5, the smoothness of the interpolation, the camera turning, the sounds, and the overlay on the death screen.

## In-game test plan
1. `/goldgem testrepurpose fire`: watch the whole scene on the dummy from the side and the front. Check the gem is side-on, the rise slows at the top, it tips to face the sky, quivers harder, shatters into its own pieces, and the trail reaches you with a chime.
2. Repurpose a real marked player. Their camera follows their gem, their screen is tinted the whole time, and they die normally (items drop, gem doesn't). Check whether the tint shows on the death screen.
3. Log out mid-scene as the victim: it finishes at once and the gem is socketed.
4. On a server with an older config: start it and check `gold.repurpose.lightning` / `chains` and the chain sounds are gone from config.yml.

# The repair Pedestal, Bliss style (open and closed)

## What I found first (the old Pedestal)
- **`activate`** painted a radius-9 deepslate disc (about 253 blocks) at y−1, with netherite at the four cardinals, an ancient debris heart and a diamond block on top. **Nothing about the original ground was stored.**
- **Activating somewhere else left the old build in the world, unprotected,** free to take: 4 netherite blocks, a diamond block and the debris.
- **`deactivate`** only set a flag; nothing in the world changed.
- **Protection** was a 12-block no-break sphere that also blocked players' own blocks nearby. There was nothing against pistons, bed/anchor explosions, endermen or fire.
- **The "weathers the assault" message** always said 0/5.

## What changed
- **The build:** an 11 x 11 round floor of 97 blocks at y−1, level with the ground. It's laid out exactly like your grid, with ten parts that each swap between an open and a closed block.
  - **Config:** `pedestal.blocks.<part>.open/closed`. Basalt lies along its arm (axis x east/west, z north/south), and slabs are bottom slabs automatically.
  - **Hidden underneath** (both states): a 3 x 3 of netherite (y−2) and ancient debris (y−3).
- **The change:**
  - **First activate:** builds it and it blooms open from the heart out over `pedestal.transform-seconds` (1.5).
  - **Deactivate:** closes from the rim in. **Activate again** at the same spot: opens.
  - **Particles:** END_ROD and sparkles when opening, smoke and ash when closing. The activate sound plays at the start.
  - **Clean up:** one task, which stops itself. A plugin stop mid-wave finishes it at once.
- **The beam:** open, the beacon has its pyramid underneath, so it shines when the sky is clear. Right-clicking it does nothing (no menu), and no effects are set, so nobody gets any.
- **The heart:** the beacon. Breaking it works like the old debris: it drops nothing, comes back, the orange counter goes up, and 5 breaks end an active rite. Closed, it's bedrock and nothing breaks.
  - The message now says **5/5**.
- **Protection: only the build's own blocks** (the 97 + the hidden 10), so players can break their own blocks next to it again. Those blocks:
  - can't be broken, even in creative;
  - can't be moved by explosions (entity or block), pistons, endermen, withers or ravagers;
  - can't burn (the cherry parts are flammable);
  - can't have a slab doubled onto the rim or be filled with water;
  - can't be stripped with an axe, shovel or hoe;
  - are skipped by Crisp and Vortex (`land.site-radius` 8);
  - **never drop anything.**
- **Moving it:** the original block at every spot is recorded when it's first built (`pedestal.yml`). Activating somewhere else puts the old spot back exactly, hidden base included, before building the new one.
- **The old Pedestal is rebuilt once on start** (same centre, same open/closed state).
  - **The old ring past the new floor** is refilled with the ground block most common just outside the old disc (grass in most places).
  - **The diamond crown** is removed so the beam can shine.
  - **No recording exists for the old build,** so moving it later puts that common ground back.
- **Restart:** open stays open (beam and all), closed stays closed.
- **Particles while open:** the 8 end rods circle the heart at radius 1.6 (`pedestal.particle-radius`; it was 2.5).
- **Unchanged:** repair rites, their rules and costs. The Finale's merge pedestal (`PedestalDrop`) isn't touched.

## Files
- **New:** `PedestalLayout.java` (the layout maths: parts, blocks, wave order, base, heart counter) and `PedestalTest.java` (7 tests).
- **Rewritten:** `Pedestal.java` (build, waves, heart, guards, recording, migration; the rite code is unchanged).
- **Changed:** `SoulboundGemsPlugin.java` (`start()` on enable, `shutdown()` on disable) and `config.yml` (the `pedestal:` section).

## Tested
- Compiles against paper-api 1.21.11; **all 311 tests pass**.
- **Covered:**
  - the layout against your grid, all 97 blocks and part counts;
  - every part's open/closed block (and the config);
  - the basalt axis;
  - the hidden base;
  - the wave order;
  - the heart counter (5 ends a rite, the count restarts);
  - the guards and no drops;
  - moving, restarting and the old save.

## Not tested
- **Nothing in game.**
- **No in-game check yet of:** how it looks against your reference screenshots (they didn't come through, only the layout picture), the beam, the wave's timing, or the old Pedestal's rebuild on your actual ground.

## In-game test plan
1. `/bliss pedestal activate` on flat ground: it blooms open, matches the "Open" picture, level with the grass, with a beacon beam.
2. Right-click the beacon: no menu.
3. `/bliss pedestal deactivate`: it darkens from the rim inwards, matches "Closed", and the beam stops. `activate` again: it blooms open from the centre.
4. Start a repair rite; a friend breaks the beacon 5 times: the rite ends ("The rite is broken") and it closes. It drops nothing and comes back each time.
5. Try to break a quartz slab, a gold block and (dig down) the netherite and debris: all refused, nothing drops. Blocks you place next to it break normally.
6. Restart while open: still open with the beam. Activate somewhere else: the old one is gone and the ground is back.
7. On the server with the old Pedestal: start it and check the new build is at the same spot, the old outer ring is ground again and the diamond crown is gone.

# Audit decisions: the Pantheon link, event rules, deaths, Broken gems, starter gems

Soulbound Gems together with Pantheon 2.2.0. Every decision from section 4 of AUDIT.md, with the five defaults: 24-block Pantheon arena radius, keep the 4-track eligibility, a Broken ceiling of 40, protect players in events from being pulled, and each gem loses 1 at death.

## Question 0: death energy loss
- **Before:** only a gem held in the main hand or off hand lost energy, because `findGem` only looks at the hands. A gem anywhere else lost nothing.
- **Now:** every standard gem the player carries loses `energy.death-loss` (1), in any slot: main hand, off hand, hotbar, main inventory or armour slots. Pockets can't hold gems since the audit.
- **How:** it applies to the copies that come back on respawn, to the inventory itself when keep-inventory is on, and to the drops when `protection.keep-on-death` is off. It runs at MONITOR, once keep-inventory is final.
- **The player is told:** "-1 energy → n/10" (with the gem name if they carry more than one).
- **No loss** for deaths inside a Pantheon event (D3).

## The link (both plugins)
- **Pantheon** gets a public API that Soulbound reads by reflection: `inEvent`, `eventName`, `eventHud`, `arenaPoints`, `seasonLeaders`, `seasonScore`, `seasonEligible`.
- **Soulbound** gets `holdActionBar(Player, ms)` and `isInSoulboundEvent(Player)`.
- **Soft on both sides:** each side checks the other on every call, with no dependency. A missing plugin means "no event, no hold", with at most one log line.

## Decisions
- **D1, powers in Pantheon events:**
  - **Config:** `event-blocked-powers` (`all` plus one list per event; groups or single powers).
    - Defaults: teleport, astral and repurpose in every event, and movement in Motion.
  - **Refusal:** "ɴᴏᴛ ɪɴ ᴀɴ ᴇᴠᴇɴᴛ", at most every 2 s, and no cooldown or charge is spent.
  - **Nobody in an event can be:** ridden with Unbounded, caught by Temporal Divinity, pulled by a Rift, or hooked or hoisted by the Auratus.
  - **Already active when pulled in:**
    - Projection and Unbounded end through `end()` and leave the player where the event put them.
    - A rider whose host enters an event goes back to where they started.
    - The Drift horse is removed.
  - **Passive effects:** Speed's passive Speed, Flux's flow Speed and Puff's double-jump flight stop in Motion.
- **D2, land keep-out:** Crisp and Vitality Vortex never change blocks in:
  - `land.protected` boxes, made with `/bliss landprotect pos1|pos2|add <name>|remove <name>|list`;
  - 48 blocks around every world spawn;
  - 8 blocks around the ritual site and the pedestal;
  - 24 blocks around every Pantheon arena point (Pantheon has points, not boxes).
- **D3, event deaths:** no energy loss or gain, no Gold Gem socket release, no Revenant shatter, hunts go on, no repurpose. The held mythic stays put.
- **D4, name scramble:** Pantheon's Teams "eliminated" feed now scrambles invisible players. The Finale and Revenant holder announcements are unchanged.
- **D5, kill points in Soulbound events:** none during the Finale battle (inside its area) or the Revenant boss fight (the holder, or within `mythics.revenant.boss-radius`, 64). These are logged as "Soulbound event". Capture points still score.
- **D6, the season leader:**
  - **Who it is:** the Finale's `auto` leader is now the Solstice season leader through the link: the best season score among players who entered 4 tracks.
  - **Matching views:** `/standings`, the board (`*`), the weekly post and `/solstice standings winner` mark players who aren't eligible and show the same leader.
  - **Wording:** `/pantheon board` stays Pantheon-only; its "decides the Relay Gem" line now points to `/standings`.
- **D7, action-bar hold:**
  - **What it does:** the gem, mythic, Revenant, Gold Gem, capture, bounty and Amplification bars skip drawing while a hold runs.
  - **1.5 s holds:** Solstice kill points, combat tag start and end, rule refusals, Motion's countdown and GO, and event refusals.
  - **Event HUDs:** during a Motion run or a Teams match, the event's own bar wins and the gem HUD stays off.
- **D8, Pristine stages removed:** `EnergyManager`, its listener, tick, save and messages are gone, along with `energy.stage-cooldown-factor`. `energy.yml` is left on disk, unused.
  - **New glint:** a gem at 10 shimmers, set in `refreshVisuals` (`energy.glint-at-max: true`). It's looks only.
- **D9:** `/stalker` is admin-only (`bliss.admin`).
- **D10:** every standard gem is kept through a death. The old `respawn-gems.yml` format still loads.
- **D11, Broken (energy 0, every carried standard gem at 0):**
  - **HUD:** "ʙʀᴏᴋᴇɴ" in bold red, refreshed with the gem HUD tick.
  - **Damage:** gem abilities do ×2 (`energy.broken.ability-damage-multiplier`), mythics' abilities too (`include-mythics`). It's applied after the ability multiplier and cap, up to `energy.broken.max-damage` 40.
  - **Every ability path is now marked:**
    - **newly marked:** Fireball blast, Meteor Shower, Siphon, Heretic saws/slams/mirror, Auratus finisher and Aegis reflect, Revenant Plunge, Golden Drill;
    - **already marked:** the capped abilities, Beam/Overcharge, and the Auratus chain/Aegis/slam.
  - **Not doubled:** melee and arrows, and on-hit bonuses that only raise a melee hit (Chad, Overdrive, Ground, the Relay's +5%).
  - **Biggest hit on a Broken player:** 90 HP before armour, from Overcharge at 200 W. It's already over the ceiling, so it isn't raised. Everything else doubles up to 40.
  - **One rule change:** a Bottle of Energy now works on a Broken gem (0 → 1). It used to refuse ("Broken gems need a Restoration"). Your test plan uses the bottle to leave Broken.

## Also
- **Same-IP check:** a warning is logged once per boot, when 4 or more players are online and over half share one IP. It suggests Proxy Protocol (playit.gg tunnel settings plus `proxies.proxy-protocol: true` in paper-global.yml), or `same-ip-check: false`.
- **Gold Gem previous team:** this was already saved in `gold.yml` (per mark, `prev-team`) and restored. The audit was wrong about that, so there's no change.
- **Starter gems:**
  - **The gem:** standard only; `starter-gem.type` (random or a gem), `exclude`, `tier` (1), `energy` (5).
  - **Where it goes:** off hand if empty, else the inventory, else held in `starter-gems.yml` and retried every 30 s and on join. It's never dropped.
  - **The message:** a title plus a chat line ("Check #gem-guide").
  - **Once per player** (by UUID), never re-given.
  - **Admin:** `/bliss starter give <player>` (refused if they carry a gem or theirs is in the Gold Gem) and `/bliss starter reset <player|all>`.

## Files
- **Soulbound Gems, new:** `PantheonLink`, `EventBlock`, `ActionBarHold`, `BrokenMath`, `LandKeepOut`, `AuditDecisionsTest`.
- **Soulbound Gems, deleted:** `EnergyManager`.
- **Soulbound Gems, changed:**
  - `SoulboundGemsPlugin` (API, link, hold, event checks, starter);
  - `GemListener` (deaths, event blocks, HUD hold, Broken, ability marks, Drift, bottle);
  - `GemManager` (glint);
  - `AstralSpectate`, `SpectatorSessions` (EVENT and HOST_EVENT ends);
  - `LandWorks` (keep-out), `Pedestal` (`center()`);
  - `RelayGem`, `RelayRift`, `TemporalDomain`, `RevenantMace`, `GoldGem`, `AuratusGem`, `MythicListener` (event blocks, ability marks, D3);
  - `Finale` (season leader, `inBattle`), `BountyHunt`, `Amplification`, `CaptureManager`, `CombatRules`, `RuleCore` (hold);
  - `ShadowStalkerListener`, `StarterGem` (rewritten), `BlissCommand` (landprotect, starter);
  - `config.yml`, `plugin.yml`;
  - tests: `AuditFixesTest`, `AstraTest`, `StarterGemTest`, `SavedDataTest`, `AuratusMathTest`. Those that checked exact lines I changed on purpose were updated to the new lines.
- **Pantheon 2.2.0:**
  - `PantheonPlugin` (API), `SoulboundLink` (rewritten), `Arenas` (`all()`), `Solstice`, `SolsticeMath`, `SolsticeCmd`, `SolsticeBoard`, `TeamsPantheon`, `MotionPantheon`, `PantheonCmd`;
  - `pom.xml`, `plugin.yml`, `README.md`, and the new `LinkTest`.

## Tested
- Both compile against paper-api 1.21.11. **Soulbound Gems: 304 tests pass. Pantheon: 22 tests pass.**
- **Covered by tests:**
  - the event block (blocked in events, allowed outside, groups, Motion only);
  - land keep-out boxes and the spawn radius;
  - no death effects in events;
  - no kill points in the Finale or boss fight;
  - the season leader (eligible, ties);
  - the action-bar hold;
  - every gem kept on death;
  - energy loss wherever the gem is carried;
  - the Broken maths and ceiling;
  - the glint rule;
  - `/stalker`'s permission;
  - the starter gem rules (placement, type, exclude);
  - the shared-IP rule.

## Not tested
- **Nothing was tested in game,** and neither was the reflection link between the two jars on a server.

## In-game test plan
1. In a Pantheon Motion run, try Dash, Double Jump, Rewind and Projection: each is refused with the message and no cooldown. Outside the run they work.
2. Die in a Motion run: energy unchanged. Outside, die once each with the gem in the main hand, off hand, hotbar and main inventory: −1 each time, with the chat line.
3. Use Crisp at spawn and inside a `/bliss landprotect` box: nothing changes. Outside them: it works.
4. Kill someone: "+N kill points" stays visible for 1.5 s.
5. `/turmoil finale auto`: it picks the `/standings` leader (the top eligible player).
6. `/stalker` as a normal player: no permission.
7. `/bliss setenergy <me> 10`: the gem shimmers. At 9 it stops.
8. `/bliss setenergy <me> 0`: red "ʙʀᴏᴋᴇɴ" on the action bar.
   - A friend hits you with a gem power: double damage (up to 40).
   - A sword hit: normal damage.
   - Drink a Bottle of Energy: back to normal.
9. A new player (or `/bliss starter reset <them>`) joins: a gem lands in the off hand with a title. With a full inventory and off hand, it arrives once there's room.

# Pre-launch audit fixes

The full audit of Soulbound Gems and Pantheon (system map, checklist, decisions, permissions, test plan) is in **AUDIT.md**. This entry lists only what changed in Soulbound Gems; Pantheon is unchanged.

## Fixed
- **Gem dupe with keep-inventory.** If another plugin turned keepInventory on for a death after Soulbound Gems had kept the gem (Pantheon's Command trial and Motion runs do), you kept the gem *and* got a copy on respawn. A held mythic was also deleted. Now no copy comes back when the inventory was kept, and the mythic goes back in your hand.
- **Death energy loss never applied.** The gem given back on respawn was copied before the −1, so dying cost nothing. It loses the energy now (when the gem was held, as before).
- **Gems in containers:**
  - **Containers:** shift-click, number keys, the offhand key and dragging got gems into chests and shulkers. Crafters and furnaces are now covered too.
  - **Other ways out:** gems no longer go into bundles, item frames, allays, armour stands or decorated pots.
  - **Our own menus** (Gold Gem switch, config, menu) no longer show a false "can't be stored" message.
- **Gems used up as ingredients:** no gem (mythics included) can be used in a crafting grid, a smithing table, a loom, a villager trade, a beacon or as anvil repair material. Renaming a gem in an anvil still works.
- **Wealth's Pockets** are saved to `pockets.yml` (each close and on stop). They were lost on every restart.
- **Thunderstep** stops before anything solid: no more passing through walls or ending inside the ground.
- **Nothing left behind:** Heretic Bloodsaw stands and the Dimensional Drift horse are never saved with the world, the horse drops no saddle, and saws are removed on stop.
- **Pristine stages:** the held-gem gain runs once a minute as designed (it gained a stage every few seconds and spammed chat), and a stage that dropped to 0 no longer comes back after a restart.
- **The Revenant** "shattered at the hands of" message scrambles an invisible killer's name.
- **`/mythicconfig [heretic|auratus]`** works (it was declared but never registered).
- **26.x safety:** the Relay item clean-up uses an experimental API; if it changes, it's skipped with one log line instead of an error every 2 ticks.
- **config.yml** now lists 19 keys the code already read with defaults (`energy.stage-cooldown-factor`, `mythics.relay.enabled`, `prismatic-edge.*`, `shadow-stalker.*`), same values, so they can be tuned.

## Files
- **Code:** `GemListener.java`, `GemManager.java`, `EnergyManager.java`, `MythicListener.java`, `RevenantMace.java`, `SoulboundGemsPlugin.java`.
- **Resources:** `config.yml`, `plugin.yml`.
- **Docs:** `AUDIT.md` (new).
- **Tests:**
  - `AuditFixesTest.java` (new, 11 tests);
  - `ProphetTest.java` (checks the new `bound()` helper);
  - `LifeTest` passes unchanged (hearts are still restored first on stop).

## Tested
- Compiles against paper-api 1.21.11; all 292 unit tests pass (11 new). These are source checks plus a config check: every key read by full path must be in config.yml.

## Not tested
- **Nothing was tested in game.** The in-game test plan is section 6 of AUDIT.md, worst first.

# Upgrader, Trader and Bottle of Energy: textures, and no need to hold the gem

## What changed
- **Textures hooked up.** The three items now use your main pack's models through the `item_model` component:
  - the Gem Upgrader uses `blissgems:upgrader`;
  - the Gem Trader uses `blissgems:trader`;
  - the Bottle of Energy uses `blissgems:energy_bottle`.
  - **Older copies:** ones players already have are restyled when they join or use one.
  - **Where they came from:** the pack you sent had no textures for these items, so the models and textures (`upgrader.png`, `trader.png`, `energy_bottle.png`) come from your main Soulbound Gems pack.
  - **The overlay:** I added three item definitions to the overlay, plus copies of those models and textures, so they show even over an older main pack.
  - **The new pack:** the repo's `Relay-Temporal-Pack.zip` is now the pack you just sent (its only change was the Gold Gem's held/GUI display transforms), with these items added.
- **All three work without holding the gem.** They find a gem anywhere in your inventory: your main hand first, then the offhand, then the hotbar and storage. The Gold Gem is always skipped.
  - **Bottle of Energy:** the first gem that can take +1 energy (not Broken, not already at 10).
  - **Upgrader:** the first Tier 1 gem. Before, it picked the first gem it found, even a Tier 2 one, and then refused.
  - **Trader:** the first standard (non-mythic) gem. The new gem goes into the same slot.
  - **Messages:** each one says what's wrong: no gem; already Tier 2, or Broken/full; mythic; or only the Gold Gem.
- **The Gold Gem:** carrying it no longer blocks using these items on another gem you carry.
- **Unchanged:** the Repair Kit, including its Gold Gem refusal.

## Files
- `GemManager.java`: `KIND_MODELS`, the item model on new items, `styleKind()` for old ones.
- `GemListener.java`: `handleSpecial` for the three items, `inventoryGemSlot()` and `onlyGold()`, restyling on join; the unused `findInventoryGemForUpgrade` removed.
- `resource-pack/Relay-Temporal-Pack.zip`, `resource-pack/overlay/...`, `README.md`, `README.txt`: the pack files.
- `SpecialItemsTest.java`: new test.

## Tested
- Compiles against paper-api 1.21.11; all 281 unit tests pass (3 new: the models, the pack's files, the inventory search wiring).

## Not tested
- Nothing was tested in game, and no client was used to check how the models look.

## In-game test plan
1. Load the new pack. `/bliss give upgrader`, `trader` and `energybottle`: each shows its texture in the hotbar and in hand.
2. Put a Tier 1 gem in your storage (not held). Right-click the Upgrader: the gem becomes Tier 2.
3. With the gem still in storage, right-click the Trader: the gem in that slot changes type, keeping its tier and energy.
4. With the gem still in storage and below 10 energy, right-click a Bottle of Energy: +1.
5. With only the Gold Gem on you, each item says "The Gold Gem takes none of that." and isn't used up.

# Gold Gem test commands

## What changed
- **New admin test commands** for testing alone. They need `soulbound.admin` (ops by default), and only players with it see them in tab completion and `/goldgem` help. All of them work on your own Gold Gem, so give yourself one first with `/goldgem give <you>`.
  - **`/goldgem socket <gem>`** and **`/goldgem unsocket <gem>`** (tab-completes the 8 gems):
    - **Socket:** adds or removes a type directly, with the normal rules: no duplicates, not the core, at most 8. The item's look and lore update.
    - **Test owner:** socketed test gems belong to no one, so they never "go home" to anybody when you die or lose the Gold Gem.
    - **Unsocket a real player's gem:** it goes home to them.
  - **`/goldgem awaken`** and **`/goldgem unawaken`:** set the awakened state without the ritual. Unawakening while GOLD is active switches you back to your core.
  - **`/goldgem testrepurpose [gem]`:**
    - **The dummy:** a Mannequin "Dummy" appears 3 blocks in front of you, holding that gem (random if you don't give one: a type you can still socket when there is one).
    - **The scene:** the full repurpose runs on it: frozen, the gem rises, 4 gold chains, lightning and particles.
    - **The end:** "Dummy's soul was repurposed.", the gem flies into your Gold Gem and is socketed (as a test gem), and the dummy is removed.
    - **What's skipped:** the screen overlay, since a dummy has no screen.
    - **If the type is already socketed (or is your core),** it's held, like a real duplicate.
  - **`/goldgem testsnap`:**
    - **What runs:** Snap's gold flash and sound for everyone online, with you as the only player it can hit, so you see the flash and your own gem disable. The broadcast is marked "[test]".
    - **No cooldown, and it works without awakening.**
    - **The disable lasts the full `snap.disable-minutes`** (5); lower it in config while testing if that's too long.
- **Real Gold Gem behaviour is unchanged.** The repurpose scene is shared code: a real victim goes through exactly the same steps as before, and only the dummy takes the test path at the end.

## Files
- **Changed:**
  - `GoldGem.java`: the test methods; the scene now runs for a player or the dummy; Snap's effect split out so the test can reuse it; test gems never go "home";
  - `GoldCommand.java`: the six subcommands, their help and tab completion;
  - `plugin.yml`: `soulbound.admin`, and the usage line;
  - `GoldTest.java`: a test for them.

## Tested
- Compiles against paper-api 1.21.11, and all 278 unit tests pass (1 new). It covers: tester-only permission and tab completion; the normal socket rules; test gems never going home; testsnap only hitting you; the dummy's message.

## Not tested
- **Nothing was run in game:** the dummy Mannequin and its scene; the socket and awaken commands' effect on the item; testsnap's flash and disable.

## In-game test plan
1. **Give yourself one:** `/goldgem give <you>`.
2. **Sockets:** `/goldgem socket fire`: the look changes and Fire joins the cycle (sneak + F). `/goldgem socket <your core>`: refused. `/goldgem unsocket fire`: it's gone.
3. **The repurpose:** `/goldgem testrepurpose speed`: the dummy freezes, the gem rises in 4 gold chains with lightning, then "Dummy's soul was repurposed." and Speed is socketed. The dummy is gone.
4. **Awakening:** `/goldgem awaken`: the awakened look, and GOLD in the cycle. Then `/goldgem testsnap`: the gold flash and your own gem disabled. `/goldgem unawaken`: back.

# Trust lists and death-kept gems saved to disk

## What changed
- **Trust lists** (`/bliss trust`) are saved to `trust.yml` whenever one changes, and read back on start. A restart no longer wipes everyone's trusted players.
- **The gem kept through a death** is saved to `respawn-gems.yml` when you die, and stays saved until it's back in your inventory:
  - a restart while you're on the death screen no longer loses it;
  - logging out on the death screen (or in the few ticks after respawning) no longer loses it either: it comes on your respawn, or your next join.

## Files
- **Changed:** `GemListener.java` (saving, loading, the respawn and join hand-back).
- **New:** `SavedDataTest.java`.

## Tested
- Compiles against paper-api 1.21.11, and all 277 unit tests pass (2 new). They cover: saved on add and remove; read back on start; the gem saved at death and kept until it's given; given on join if you left.

## Not tested
- **Nothing was run in game:** a real restart with trusted players, or with someone on the death screen.

## In-game test plan
1. **Trust:** `/bliss trust add <friend>`, restart, `/bliss trust list`: they're still there.
2. **Death screen:** die, then stop the server before respawning. Start it and respawn: your gem is back.

# The Gold Gem

## What I found first
- **How gems work today:**
  - **The item:** a gem is an item with its type, tier and energy stored on it; every power reads them from the gem in your hand.
  - **Death:** standard gems are kept through death (held in memory, given back on respawn); mythics drop.
  - **Memory only:** that held gem is memory only, so a restart while someone is on the death screen loses it. The trust list is memory only too, so it's empty after every restart. Both are unchanged here; worth fixing separately.
  - **Where gems come from:** only admins (`/bliss give`, `/givegem`, the admin menu), the Trader item (which needs a gem already) and now the first-join starter gem. Non-admins have no command that gives a gem.
- **What I reused:**
  - **The Auratus chains:** echo-shard displays, link 12348 and hook 12349, laid out by `AuratusMath.chainLayout`.
  - **CameraOverlay:** a full-screen texture for one player.
  - **The finale's title flash:** glyph U+E120.
  - **The gem disable.**
  - **The stun:** the one from Flux's Ground.
  - **The combat rules:** the attacker credit, and the name scramble.
- **Glow colours:** the only scoreboard team was the Blur clones'. The Relay and Temporal glows are display-colour overrides, so a red "marked" team touches none of them. The capture points use boss bars, not teams. Pantheon is a separate plugin; if it puts players on teams, the two would conflict.
- **Leftover Gold Gem code:** none. The old overlay only had CMD 12362 → `blissgems:item/gold_gem`. Your new pack has all 256 `gold/gold_gem_<bits>` looks and `gold_gem_awakened`.
- **The textures I asked for:** your new pack has no per-gem repurpose overlays and no gold flash glyph yet. The plugin uses stand-ins for now (below), each changeable in config.

## What changed
- **The item:**
  - **Making one:** `/goldgem give <player>` (`soulbound.gold.admin`, ops) turns their gem into a Gold Gem, with that gem as the core. `gold.max-on-server` is 1. `/goldgem remove <player>` takes it back: they get their core gem, and every socketed gem goes home.
  - **It's a gem item:** its stored type is its ACTIVE gem, at Tier 2 and full energy. So each socketed gem's passives, powers, controls and action bar work exactly as holding that gem, through the existing code.
  - **Its look:** `item_model` = `blissgems:gold/gold_gem_<bits>` (astra, fire, flux, life, puff, speed, strength, wealth; the core counts), or `gold_gem_awakened`. It updates every time a gem goes in or out.
  - **Its lore:** the core, the socketed gems and the active one, in their colours, plus the controls.
  - **Soulbound** like any gem: it can't be dropped or stored, and it's kept through death.
  - **Refused on it:** energy bottles, upgrades, trades, repairs, `/bliss withdraw` and nicknames. It runs at full energy, with no gain or loss.
- **Marks:**
  - **The commands:** the holder only, `/goldgem mark|unmark <player>` and `/goldgem marks`.
  - **The rules:** Tier 2 gem users only, 3 slots, and a mark can't come off for 30 minutes.
  - **What a marked player gets:** a red name tag and red glow (a red team; the team they were on comes back after), a red tab-list name and red in chat. The invisibility scramble still wins in chat.
  - **Saved to disk.**
  - **Removed when:** they're repurposed, the holder loses the gem, or the holder unmarks them.
- **Repurposing:** the killing blow on a marked player by the holder, or any lethal damage within 10 s of the holder's last hit on them.
  - **Instead of dying:** the damage is cancelled and they're frozen for 5 s. They can't move, jump, attack, use items, eat, heal, teleport or pop a totem, and nothing hurts them.
  - **The scene:**
    - their gem is torn out of their inventory and rises about 6 blocks;
    - after 1 s, 4 gold chains from 4 sides latch onto it (the Auratus chain models);
    - 4 cosmetic lightning strikes;
    - gold and gem-coloured particles swirl round the gem;
    - their screen shows a camera overlay.
  - **The end:**
    - the chains snap, and the gem streaks into the holder;
    - "<victim>'s soul was repurposed." is broadcast (the scrambled name if they're invisible);
    - they die normally and drop their items, but not the gem.
  - **The gem is socketed,** or held if that type is already in (or is the core's type), to come back when the holder dies.
  - **No new gem:** there's no respawn re-gift (the gem is no longer in their inventory) and no second starter gem. On respawn they're told: "Your gem was taken by the Gold Gem holder. Kill them to take it back."
  - **Logging out mid-scene** finishes it at once.
  - **If the holder dies mid-scene,** the gem goes home instead.
- **The holder dies:**
  - **Every gem goes home:** socketed and held gems go back to their owners: into their inventory, or kept in `gold.yml` until they next join, with their tier and energy as they were.
  - **The broadcast:** "The Gold Gem shatters. Stolen souls return home.", with a gold burst.
  - **What's left:** core only, not awakened, and marks gone unless `keep-marks-on-death`.
- **Switching** (as you chose):
  - F swaps hands as normal, so the gem can still go in your off hand for off-hand abilities.
  - **Sneak + F** (gem in your main hand) cycles to the next gem.
  - **`/goldgem switch`** opens a picker.
  - **The cooldown:** 2 s, with a chime and the active gem's name shown briefly on the action bar.
- **Cooldowns:** every cooldown is still per power, so switching never resets one. While you hold the Gold Gem, none is longer than `max-cooldown-seconds` (170), e.g. Amplification's 240 becomes 170.
- **The ritual:**
  - **Setting the site:** `/goldgem ritual set` (the block you stand on).
  - **Starting it:** with all 8 gems, right-click that block with the Gold Gem. Everyone gets the title "The Gold Gem awakens" and a bell.
  - **The 30 s:** 8 beams in the gem colours rise from around the site and slowly bend into a gold column above you.
  - **What breaks it:** leaving the 6-block radius, dying or logging out (at no cost).
  - **The end:** the gold flash for everyone, then AWAKENED (its name, lore and look change).
- **GOLD mode** (awakened): "GOLD" joins the cycle. While it's active, no other gem's powers or controls work (the item runs at passives-only energy), and the action bar shows Snap and Drill.
  - **Snap** (sneak + left-click; 175 s, capped to 170 like everything on the Gold Gem):
    - the gold flash (0.2 s) for every online player, and a deep bell with a crack for everyone;
    - 3 random online players (never you; `exclude-trusted` off) have their gems disabled for 5 minutes, and are told;
    - "<holder> snapped. 3 gems fall silent." is broadcast;
    - Relay holders are immune to the disable, as with every gem disable.
  - **Golden Drill** (sneak + right-click, 30 s):
    - **The spin:** the real Riptide spin, launched where you look, with no trident, rain or water needed, as you chose.
    - **The hit:** 8 × the ability multiplier.
    - **One target per launch:** vanilla's spin hits the first creature it touches (with knockback) and ends there, like a real Riptide.
    - **The rings:** in all 8 gem colours, spiralling along the path. The client still draws its white Riptide swirl as well.
    - **No fall damage** for 2 s after.
- **Saved to `gold.yml`:**
  - holders, cores, the socketed and held gems, the active gem and awakened state;
  - marks (and the team each marked player was on);
  - gems waiting for offline owners, who to tell, and the ritual site.
  - **Nothing lingers:** a disable finishes every repurpose and stops every ritual, and quits clean up.
- **For your pack, when you're ready:**
  - **Per-gem repurpose tints:** full-screen camera-overlay textures (like `gold_0.png`). Name them anything, e.g. `assets/blissgems/textures/overlay/repurpose_<gem>.png`, and set `gold.repurpose.overlay.<gem>` to `blissgems:overlay/repurpose_<gem>`. Until then each gem uses `blissgems:overlay/gold_0`.
  - **The gold flash:** a font glyph (e.g. U+E121, in the same font as E120) with a solid gold full-screen texture; set `gold.flash.glyph` to it. Until then it's E120 tinted `#FFC846` (the brown flash, tinted gold).

## Files
- **New:**
  - `GoldMath.java`: the state, sockets, cycle, release, marks, credit, cap, ritual and Snap targets;
  - `GoldGem.java`: everything in game;
  - `GoldCommand.java`: `/goldgem`;
  - `GoldTest.java`.
- **Changed:**
  - `GemManager.java`: the Gold Gem marker, and its look and energy never rebuilt by normal gem refreshes;
  - `GemListener.java`:
    - clicks go to the Gold Gem first (repurpose, ritual, GOLD mode);
    - its action bar;
    - the cooldown cap on every cooldown;
    - the gem disable for Snap;
    - no special items or energy gain on it;
  - `AuratusGem.java`: `stillChain`, the Auratus chain models laid still between two points;
  - `BlissCommand.java` (`/bliss withdraw`) and `NamesCommand.java` (no nickname): Gold Gem guards;
  - `SoulboundGemsPlugin.java`: wiring and shutdown;
  - `plugin.yml`: `/goldgem` and `soulbound.gold.admin`;
  - `config.yml`: `gold:` and `sounds.gold`.

## Tested
- Compiles against paper-api 1.21.11, and all 275 unit tests pass (10 new). They cover:
  - **The looks:** `gold_gem_<bits>` for the core and sockets, and awakened.
  - **Sockets:** no duplicate types (the core counts), a duplicate is held instead, 8 at most, no mythics.
  - **The cycle and GOLD mode.**
  - **Marks:** Tier 2 only, 3 slots, already marked, not yourself, the 30-minute lock.
  - **The repurpose:** the 10 s credit window; the gem leaves their inventory; they then die normally; nothing reaches them, no totem; logging out finishes it; no new gem.
  - **The release:** every socketed and held gem back to its owner, offline ones kept until they join; core only, not awakened, marks gone (or kept).
  - **The cooldown cap,** and every cooldown going through it.
  - **The ritual:** done at 30 s, broken by leaving, dying or logging out.
  - **Snap:** 3 different random players, never the holder, everyone picked sometimes, fewer when fewer are online, trusted excluded when set.
  - **The wiring.**

## Not tested
- **Nothing was run in game:**
  - the Gold Gem's look (the pack's 256 models) and lore;
  - marks' team, glow, tab and chat;
  - the whole repurpose scene (displays, chains, lightning, overlay, the kill and the drops);
  - the release in play;
  - switching (sneak + F, the menu);
  - the ritual's beams and flash;
  - Snap and the Riptide spin with rings.

## In-game test plan
1. **Give it:** `/goldgem give <you>`. Your gem becomes a Gold Gem with it as the core.
2. **Marks:** `/goldgem mark Messy` (Tier 2): his name and glow turn red, and he's red in tab and chat. Try marking a Tier 1 player: refused. Try unmarking before 30 minutes: refused.
3. **The repurpose:** kill Messy. He's frozen for 5 s, his gem rises and is held by 4 gold chains with lightning, and his screen is tinted. Then "Messy's soul was repurposed.", he dies and drops his items, and his gem flies into yours. He respawns without a gem.
4. **Switching:** sneak + F to cycle to Messy's gem and use its powers. `/goldgem switch` to pick from the menu.
5. **The release:** let Messy kill you. His gem returns to him; yours goes back to core only.
6. **Awakening:** with all 8 gems (admin testing), `/goldgem ritual set`, then right-click the site with the Gold Gem. You get 30 s of 8 coloured beams, the broadcast and the gold flash. Then cycle to GOLD and try Snap (gold flash for everyone; 3 random players' gems disabled for 5 minutes) and Golden Drill (a Riptide launch with 8-colour rings).

# Starter gems, and the new pack

## What changed
- **Starter gems** (`starter-gem.enabled`, on): a player joining for the first time gets a random Tier 1 standard gem (Astra, Fire, Flux, Life, Puff, Speed, Strength or Wealth; never a mythic). It comes with `energy.start` energy, and a message names it.
  - **Once per player:** `starter-gems.yml` remembers who has had one, so losing a gem later (or the Gold Gem taking it) never hands out another.
  - **Existing players:** anyone who already carries a gem the first time they join after this update is only recorded, not given a second.
- **The resource pack in the repo** (`resource-pack/Relay-Temporal-Pack.zip`) is now the one you sent: glowing gems, the Gold Gem's 256 looks plus the awakened one, and the 26.x fix.
  - **The pink-and-black Astra dagger:** the pack's README explains it. Minecraft 26.x refuses an item's models if any one of them points at a missing texture. The missing pristine 2-4 gem textures broke every custom nautilus shell model, the dagger included. This pack adds them, so the dagger renders with it; nothing changes in the plugin.

## Files
- **New:** `StarterGem.java`, `StarterGemTest.java`.
- **Changed:** `SoulboundGemsPlugin.java` (registers it), `config.yml` (`starter-gem:`), `resource-pack/Relay-Temporal-Pack.zip`.

## Tested
- Compiles against paper-api 1.21.11, and all 265 unit tests pass (3 new). They cover: only standard gems; once per player; nobody who already carries a gem gets another; Tier 1 with the starting energy; wired in.

## Not tested
- **Nothing was run in game:** a real first join; the pack in the client.

## In-game test plan
1. **First join:** join with a fresh account. You get a random Tier 1 gem and a message.
2. **Only once:** rejoin: nothing more. Lose the gem and rejoin: still nothing.

# Fixes from testing, round 1 (and /bliss, /blissop)

## What I found first
- **Why the Astra daggers didn't follow you:** the follow code ran from the gem tick, which runs every **10** ticks (the action-bar rate), not every tick.
  - **The parity check:** inside, "every 2 ticks" was worked out from the server's tick count. On a 10-tick schedule every call lands on the same parity.
    - **Odd:** depending on when the plugin was enabled, it was odd every time and the daggers **never moved**.
    - **Even:** otherwise they moved only every half second.
  - **Nothing else was wrong:** the entity, the teleport and the interpolation were fine.
- **The pink-and-black dagger:** on the plugin side, the dagger is built exactly like the custom items that render.
  - **The item:** a NAUTILUS_SHELL with `setCustomModelData(12350)` (the same component the Auratus chain links use, 12345-12349), and no item_model override.
  - **The display:** its item is set after the meta, in the spawn callback.
  - **So the missing texture comes from the pack,** not the plugin. Things to check in your main pack:
    1. **The item definition:** `assets/minecraft/items/nautilus_shell.json` (1.21.4+ needs it; old `models/item` overrides are ignored) has a `range_dispatch` on `custom_model_data` with 12350 → `blissgems:custom/astra_dagger`.
    2. **The model file:** `assets/blissgems/models/custom/astra_dagger.json` exists at that exact path.
    3. **The texture:** its texture path (e.g. `blissgems:custom/astra_dagger` → `assets/blissgems/textures/custom/astra_dagger.png`) matches a real file.
    4. **The client log** (`logs/latest.log`) says which: look for "Missing textures in model blissgems:custom/astra_dagger" or "Unable to load model".
  - **The repo's pack zip** doesn't contain the dagger, so I couldn't check the file itself. Send the pack and I'll look.
- **Astral Projection** used the generic 20 s power cooldown (it had no entry of its own).
- **Unbounded's exit** called a 30 s gem disable on you.
- **The daggers' summon sound** was BLOCK_AMETHYST_BLOCK_RESONATE, shared with the Auratus Aegis by a test whitelist.
- **BLOCK_AMETHYST_BLOCK_CHIME is already shared** by Relay and Life (Life's blessing). See the sound change below.
- **Puff's Breezy Bash hit version** had no cooldown.
- **`/bliss`:** `giveitem` offered six items that do nothing when used: revive, revival, spiritdagger, fragment, totemtoken, remote. The enchanted obsidian works but wasn't in tab completion.
- **`/blissop`:**
  - `assessment` ran a `/bliss assessment` that doesn't exist.
  - `energy` edited an old "Pristine" energy system that nothing reads any more.
  - `test` was particle previews.
  - `mythic gold` isn't a gem.
  - Its plugin.yml usage line was out of date.

## What changed
- **Astra:**
  - **The daggers** follow from their own every-tick task, gliding every 2 ticks in the fan behind you and turning with you, as specified.
  - **Astral Projection's cooldown** is 60 s (`cooldowns.projection: 60`; a /config override still at 20 moves to 60 once).
  - **Leaving Unbounded** no longer disables your gem. Its own cooldown stays.
  - **The daggers' summon sound** is BLOCK_AMETHYST_BLOCK_CHIME, and the RESONATE sharing whitelist is removed, so RESONATE is the Aegis' alone.
  - **CHIME is now shared three ways:** it was already Relay's and Life's, so I added Astra to that entry. If you'd rather it stayed unique, pick another (BLOCK_AMETHYST_CLUSTER_STEP is unused) and I'll switch it.
- **Strength visuals** (what the powers do is unchanged; everyone nearby sees them):
  - **Chad Strength:** on the 4th-hit double damage, the three dots flash red (#D01A1A, slightly bigger) for a moment, with a red burst on the target, then back to normal.
  - **Frailer:** on each hit it triggers, two thin intertwined lines, #8B0000 and #111111, from you to the target for about 6 ticks.
  - **Nullify:** a red ring (#C81E1E) at the feet of everyone it lands on, widening a little and fading over about 10 ticks.
- **Puff:** Breezy Bash's hit version (launch and slam) has a cooldown, `abilities.breezy-bash.hit-cooldown-seconds` (8, with the energy multiplier). It shows on the action bar as a second Breezy Bash icon with ⇣ while cooling down.
- **`/bliss`:** only finished subcommands.
  - **For players:** `info`, `withdraw`, `track <player>`, `trust <add <player>|remove <player>|list>`.
  - **For admins:**
    - `give <player> <gem> [tier] [energy]`
    - `setenergy <player> <0-10>`
    - `giveitem <player> <upgrader|trader|repairkit|energybottle|eobsidian>`
    - `menu`, `config`
    - `pedestal <activate|deactivate>`
    - `build <create <name> [size]|save <name>|paste <name>|list|exit>`
  - **The help** (`/bliss` alone) lists each with its full arguments. Players without `bliss.admin` see only their four; the admin ones are hidden from them, in the help and in tab completion.
  - **Tab completion** covers every argument: players, gems, tiers, energy 0-10, items, trust actions, build names and sizes. Admins get all of it; everyone else only their own subcommands.
- **`/blissop`:** only finished subcommands, with full help and completion:
  - `give <gem> [1|2]`
  - `mythic <auratus|heretic|relay> [player]`
  - `progression <1|2|3|4>`
  - `border <blocks> <seconds>`
  - `stalker <player|stop>`
  - `pris [player]`, `mace [player]`
  - `reloadconfig`
- **Removed:** `assessment`, `energy`, `test` and `gold`. The plugin.yml usage lines are updated for both.

## Files
- **New:** `FixesRoundOneTest.java`.
- **Changed:**
  - `GemListener.java`: the dagger tick; the projection cooldown; the Unbounded exit disable removed; the Strength visuals; the Puff hit cooldown and its HUD entry;
  - `SoulboundGemsPlugin.java`: the dagger task, and the balance 8 migration (projection 20 → 60);
  - `AstralSpectate.java`: no gem disable on leaving Unbounded;
  - `BlissCommand.java` and `BlissOpCommand.java`: finished subcommands only, full help and tab completion;
  - `plugin.yml`: the two usage lines;
  - `config.yml`: `cooldowns.projection`, the summon sound, `hit-cooldown-seconds`;
  - `GemSoundsTest.java` and `AstraTest.java`: the sound change.

## Tested
- Compiles against paper-api 1.21.11, and all 262 unit tests pass (5 new). They cover:
  - **The daggers:** they run on their own every-tick task, no longer from the 10-tick gem tick or the server-tick parity.
  - **Astra:** projection 60 s, no Unbounded disable, the CHIME sound.
  - **Strength visuals:** the colours and durations wired, and the powers' effects unchanged.
  - **Puff:** the hit cooldown and its HUD entry.
  - **The commands:** only finished ones (the item list and the removed `/blissop` subcommands).

## Not tested
- **Nothing was run in game:**
  - the daggers following you;
  - the dagger's texture (a pack matter, see above);
  - the Strength particles;
  - the Puff cooldown in play;
  - the commands and tab completion in a client.

## In-game test plan
1. **Daggers:** summon the daggers and walk and turn: they follow in a fan behind you.
2. **Astra:** the Projection cooldown is 60 s; leaving Unbounded doesn't disable your gem.
3. **Strength:** Chad Strength: crit someone and the dots flash red. Frailer: a red and black line on the hit. Nullify: a red ring at their feet.
4. **Puff:** hit with Puff repeatedly: the launch and slam only happens every 8 s.
5. **Commands:** type `/bliss ` and `/blissop ` and tab through: only the commands above, with every argument suggested.

# Puff revamp (and Flux: Q again at 100 W for Overcharge)

## Flux change first
- **Charging now holds at 100 W** for as long as you like. **Q again at 100 W switches Overcharge on**; Q once more drops you back to 100.
- **Removed:** the automatic 1 s hold, and `flux.overcharge.hold-seconds`.
- **Ground works the same:** left-click a player while at 100 W.

## What I found first
- **Dash:** your velocity was set once to your look × 6, with the upward part forced to at least 0.2.
  - **The launch:** looking up, that's 6 blocks a tick straight up, so you flew far higher than 40 blocks.
  - **The damage:** anyone within 3 blocks during its first half second was hurt once a second for 3 s (3.0 × the ability multiplier each time).
- **Slow Falling:** there was no Slow Falling from the dash itself. Puff's held passive gave you Slow Falling all the time, which is what you noticed after a dash.
- **Breezy Bash, left-click:** it wasn't radial at all. It launched the **single nearest** untrusted player within 8 blocks up and slammed them down (6 × the multiplier). The guide called it a "radial launch".
- **Breezy Bash, hit:** it has **no cooldown**. It launches and slams on every Tier 2 melee hit. It's left as it is, as you asked.
- **The hit passive:** a 25% chance per hit of 3 s Levitation or 5 s Slow Falling.
- **Unchanged:** Double Jump (double-tap space or off-hand right-click), no fall damage, auto Power/Punch, Sculk Silence and Crop Tramp-Less.

## What changed
- **Dash** (right-click, the 40 s cooldown, the sounds and the cloud trail kept):
  - **Distance:** it covers `abilities.dash.distance` (16) blocks where you look, in `ticks` (8): any direction, up included.
  - **Going up:** never more than `max-rise` (16) blocks, so looking straight up takes you 16 blocks up and stops.
  - **When it ends:** it pushes you each tick and stops when the distance (or the rise) is used up. At the end your upward speed is cut to 0 and your sideways speed to a fifth, so nothing carries you on.
  - **Looking down** still dashes down. A wall ends it.
  - **Contact damage:** anyone whose hitbox touches yours takes `contact-damage` (4.0 × the ability multiplier).
    - **Catching fast passes:** the check sweeps from your last position to this tick's, so a fast dash can't skip past someone.
    - **The limit:** at most once per target every 10 ticks.
    - **Removed:** the damage-over-time.
  - **Trusted players** are never hurt.
- **Slow Falling** is gone: Puff has no fall damage anyway.
- **Breezy Bash, left-click: a wind blast that repels** (60 s cooldown and its sound kept).
  - **Who:** everyone within `radius` (6) is shoved straight away from you.
    - **The push:** `push` (1.8) sideways and `up` (0.35) at point blank, falling to 40% at the edge.
    - **The damage:** `damage` (2.0 × the multiplier).
    - **Trusted players** are left alone (`affect-trusted: false`).
  - **The look:** a ring of gusts and white cloud spreads out from you at chest height over 8 ticks, with white streaks flying outward.
- **Breezy Bash, hit: launch and slam**, unchanged. The lore and guide now explain both versions.
- **The combo** replaces the random levitation:
  - **The trigger:** `puff.combo.hits` (5) melee hits in a row on one target, each within `window-seconds` (1.5) of the last.
  - **The result:** Levitation for `levitation-ticks` (20). That target then can't be combo-levitated for `cooldown-seconds` (6).
  - **Starting over:** switching targets, a slow hit, or being hit by them restarts your combo.
- **The lore and guide text** cover Dash, both Breezy Bashes and the combo. The lore version is bumped.

## Files
- **New:**
  - `PuffMath.java`: the dash's speed, step, end, the rise cap, touching and swept boxes, the 10-tick limit, the repel and its falloff, the combo;
  - `PuffTest.java`.
- **Changed:**
  - `GemListener.java`: Dash, the wind blast, the combo and its reset; the Slow Falling passive and the old damage-over-time removed;
  - `GemType.java` and `GemManager.java`: guide and lore;
  - `config.yml`: `abilities.dash`, `abilities.breezy-bash` and `puff.combo`;
  - **Flux:** `FluxMath.java`, `FluxPower.java`, `FluxTest.java`, the Flux lore and guide, and config.

## Tested
- Compiles against paper-api 1.21.11, and all 257 unit tests pass (13 new for Puff). They cover:
  - **Dash contact:** only a touch hurts (passing beside, above or a little to the side doesn't); a fast pass is caught by the swept box; once per target per 10 ticks; trusted players are safe; the damage-over-time and Slow Falling are gone.
  - **Distance:** 16 blocks flat; exactly 16 up looking straight up, in the same short time; looking down goes down; a wall ends it; nothing carries you on.
  - **The repel:** straight away from you, mostly sideways with a little lift, nothing outside the radius, stronger closer (40% at the edge), the config, and the 60 s cooldown.
  - **Both Breezy Bashes** wired, and the lore.
  - **The combo:** 5 quick hits levitate; again right away doesn't (6 s); a slow hit or another target starts over; being hit by them resets it (someone else doesn't); the random levitation is gone.
  - **Double Jump and no fall damage** are untouched.
  - **Flux:** what each Q press does, and holding at 100 W.

## Not tested
- **Nothing was run in game:**
  - how the dash feels (a push every tick is how the plugin moves players elsewhere, but the exact distance depends on the client);
  - real contact hits;
  - the wind ring's look;
  - the shove in a real group;
  - the combo's levitation;
  - Flux's Q at 100 W.

## In-game test plan
1. **Contact damage:** dash past a friend without touching: no damage. Dash through them: one hit. Dash through someone stuck in cobwebs repeatedly: a hit each pass.
2. **Distance:** dash looking straight up: about 16 blocks up, and you stop there, not a launch to space. The dash distance is about 16 blocks, with no Slow Falling afterwards.
3. **The wind blast:** Breezy Bash in a group: everyone is shoved away from you, not up, with light damage and an expanding wind ring.
   - **The hit version:** Breezy Bash by hitting someone: they're launched up and slammed down, as before.
4. **The combo:** hit a friend 5 times quickly: they float for a second. Again right away: no levitation for 6 s.
5. **Flux:** charge to 100 W: it holds. Q again: Overcharge starts climbing. Q once more: back to 100.

# Flux revamp

## What I found first
- **Watts** (0-100) came from feeding with Flux in the off hand, the item in your main hand and a right-click: copper 10, iron 15, diamond 30, netherite 50, blocks 80-100, raw ores 8. **Gold ingots gave nothing.**
- **Ore energy** banked by mining (+5 an ore) was converted into watts by pressing Q with the gem.
- **Energy Beam:** a left-click on a **120 s** cooldown.
  - **The cost:** it needed 10 watts and used 30.
  - **The damage:** 2 + watts/8 (× the ability multiplier), along 20 blocks. It could hit the same target several times.
- **Ground** was a melee passive, not a button: every Tier 2 hit on a player cost 20 watts for +watts/10 damage and a Slowness stun. At 100 W it shuffled their **whole** inventory, armour included.
- **Kinetic Overdrive:** right-click on a 180 s cooldown. For 30 s, every 3rd hit you take arms a ×2 next hit.
- **The arrow stun:** a 25% chance that your arrows root a player (Slowness X, 3 s).
- **The action bar:** the beam (cooldown), Kinetic Burst (charge %), the watts, and Overdrive (cooldown).
- **The Flux gem's configured colour is yellow** (`§e`, in names.yml), not cyan; the watts were shown in dark aqua. The new readouts use the configured colour, as you asked. For cyan, run `/gems color flux #55FFFF` (or any hex).
- **Amplification:** no Flux code or lore uses it.
- **Flow State, Tireless and Kinetic Burst** are untouched.

## What changed
- **Watts from ingots** (`flux.watts.per-ingot`): copper 12, netherite 10, gold 8, iron 5. Max 100.
  - **No longer feedable:** diamonds, blocks and raw ores. Add anything back by its own name, e.g. `copper_block: 100`.
  - **Banked ore energy** goes in when you start charging.
- **Energy Beam, charged:**
  - **Charging:** Q with the Tier 2 gem in your main hand starts charging. The drop is cancelled, so the gem stays in your hand.
    - **The watts** rise by `charge-per-second` (12) on top of what you had.
    - **On the action bar,** the beam entry shows the watts ("64W") in the gem's colour instead of Ready!/cooldown.
    - **Above your head:** blue particles, more the more watts you have.
    - **The hum:** `sounds.flux.beam-charge`, getting louder and higher.
  - **Firing:** left-click fires.
    - **Damage:** from 3 HP at 1 W up to `damage-at-100` (24) at 100 W, before armour.
    - **Range:** 12 to 30 blocks.
    - **Who it hits:** everyone along it, once each, never you or your trusted players.
    - **The cost:** every watt, and charging ends.
  - **Stopping:** Q again, switching away from the gem, logging out or dying stops the charge. The watts stay. A big hit can stop it too (`stop-on-damage`, off by default).
  - **The cooldown** is now 8 s (`cooldowns.beam`; a server on the old 120 gets 8 once).
  - **No watts:** left-click with 0 W tells you to charge (Q) or feed ingots, and costs no cooldown.
- **At 100 W: Ground or Overcharge.**
  - **Charging holds at 100 W** for as long as you like, so you can Ground. **Press Q again at 100 W to switch Overcharge on.**
  - **Ground:** at exactly 100 W, left-click a player within beam range.
    - **The cost:** all 100 W.
    - **The stun:** `ground.stun-seconds` (1.5) of no moving or jumping.
    - **The shuffle:** their hotbar and main inventory (armour and off hand untouched), with an electric arc between you.
    - **Trusted players can't be grounded:** it tells you, and costs nothing.
    - **The old Ground on every melee hit is gone.** This replaces it, reusing the scramble.
  - **Overcharge** (Q again at 100 W): the watts go on toward 200.
    - **The cost:** 2 HP a second (`damage-per-second`), through armour; it can kill you.
    - **On the action bar:** the % ("173%"), fading from the gem's colour to white as it nears 200.
    - **Stopping:** Q once more drops you back to 100 and the damage stops.
    - **The beam:** it keeps scaling, to exactly `max-damage` (90) at 200 W. That's past the ability cap, before armour. At 200 the watts stop rising, but the damage goes on until you fire or stop.
- **Wilder with watts (charging):** within 60 particles a tick.
  - **0-50 W:** a few blue dust particles and sparks above your head.
  - **50-100 W:** blue and light blue swirls round your upper body, and more sparks.
  - **100-150 W:** white joins, small sonic-boom puffs swirl round you, and a layered crackle starts (`sounds.flux.overcharge`).
  - **150-200 W:** a full swirl of sonic booms, blue and white spirals, sparks everywhere, and a louder, higher hum.
- **Wilder with watts (the beam):** it gets thicker, denser, glows longer, and sounds lower and louder.
  - **At 200 W:** a huge blue-white beam with a sonic-boom trail, a flash at the end, and `sounds.flux.beam-max` (Warden sonic boom layered with an explosion).
- **Kinetic Overdrive's meter (0-100)** replaces its cooldown. It fills from activity within `overdrive.radius` (12), at most `max-per-second` (6):
  - any hit (yours, on you, or a fight nearby): 3;
  - any block mined nearby: 1;
  - anyone moving nearby (you too): 0.25 a block.
  - **On the action bar:** % in the gem's colour, then "FULL".
  - **Activating:** right-click when FULL activates the same Overdrive as before, and empties the meter.
- **Shocking Chance** (both tiers) replaces the arrow stun.
  - **When:** your arrows and crossbow bolts have a 10% chance on a hit, at most once per target every 3 s. Trusted players are never shocked.
  - **What it does:** a lightning look only (no fire, nobody else hurt), +2 damage, and a 1 s freeze (no moving or jumping, sparks).
- **The lore and guide text** cover watts, the charge, Ground, Overcharge, Overdrive's meter and Shocking Chance.
- **The `/config` tuner:** the Flux page's dead Overdrive cooldown is now the meter's fill per second.

## Files
- **New:**
  - `FluxMath.java`: ingot watts, the charge and hold, stopping, the beam's scaling, the readout, particle counts, the meter, the shock roll;
  - `FluxPower.java`: charging, visuals and sounds, the beam, Ground, Overcharge, the stun, the meter's sources, Shocking Chance, cleanup;
  - `FluxTest.java`.
- **Changed:**
  - `GemListener.java`: the controls (Q, left-click, right-click), feeding, the HUD entries, the beam hit past the cap. The old beam, melee Ground and arrow stun are removed.
  - `GemSounds.java`: `playScaled`, for sounds that grow with the watts;
  - `SoulboundGemsPlugin.java`: wiring, shutdown, and the balance 7 migration (beam cooldown 120 → 8);
  - `ConfigGUI.java`: the Overdrive tuner entry;
  - `GemType.java` and `GemManager.java`: guide and lore (lore version bumped);
  - `config.yml`: `flux:`, the four sounds, `cooldowns.beam: 8`, and the dead `cooldowns.overdrive` removed;
  - `GemSoundsTest.java`: allows the explosion sound for both Fire and Flux, as you asked.

## Tested
- Compiles against paper-api 1.21.11, and all 243 unit tests pass (12 new). They cover:
  - **Ingot watts:** copper 12, netherite 10, gold 8, iron 5; nothing else unless listed; feeding stops at 100.
  - **The charge:** 12 a second on top of what you have, holding at 100, Overcharge (Q again at 100 W) up to 200, what each Q press does, and stopping keeps the watts but not Overcharge.
  - **Ground** only at exactly 100 W.
  - **The readout:** "64W" and "173%", and the colour.
  - **Beam power:** stronger, longer, thicker and glowing longer with watts; 100 W is much stronger than 30 W; exactly 90 at 200 W.
  - **Particles** grow with watts and stay within 60.
  - **The Overdrive meter:** per-second cap, fill, never past 100, empty, and its three sources wired.
  - **The shock chance:** about 1 in 10, never twice in 3 s on the same target, lightning look only, never on trusted players, and the old stun is gone.
  - **The wiring:** Q cancels the drop and toggles, charging stops when you switch away or log out, the messages, Ground shuffles only slots 0-35, the 8 s cooldown, and the sounds.

## Not tested
- **Nothing was run in game:**
  - Q keeping the gem in its slot;
  - every particle stage and the beam's looks;
  - the sounds and their scaling;
  - the stun and the shuffle;
  - Overcharge self-damage;
  - the meter filling in real fights;
  - lightning on real hits.

## In-game test plan
1. **Feeding:** feed a copper ingot: +12 watts; iron: +5.
2. **Charging and the beam:** press Q with Flux. The gem stays, the beam entry shows rising watts in the gem's colour, with blue particles above your head and a hum. Left-click at 30 W and at 100 W: the 100 W beam is much stronger, and the watts go to 0.
   - **Ground:** at 100 W, left-click a friend. They're stunned for 1.5 s and their hotbar and inventory are shuffled; your watts go to 0.
   - **Overcharge:** at 100 W, press Q again. The watts climb toward 200 and you lose a heart every second; the particles get wilder (white, swirling sonic booms). Press Q: back to 100, and the damage stops. Charge to 200 and fire at a zombie with around 100 HP (or a dummy): about 90 damage, with the huge beam and boom.
3. **Overdrive:** fight near a friend, mine and run around. The Overdrive meter fills; when FULL, right-click activates it and the meter empties.
4. **Shocking Chance:** shoot 20 arrows at a zombie: about 2 shocks, each with lightning, a little damage and a 1 s freeze, never twice within 3 s on the same target.

# Auratus damage rebalance

## What I found first
- **How Auratus hits were dealt:** the chain hook, the Aegis shield and Gilded Slam went through `abilityHit`: the config value × `ability-damage.multiplier` (3.0), capped at `ability-damage.cap` (40). They landed as normal player damage, so **armour and Protection both reduced them**. They didn't use `pierce-armor`.
- **The values (key: config value, then raw HP):**

  | Hit | Key | Config value | Raw HP (×3) |
  |---|---|---|---|
  | Chain hook | `chain.hit-damage` | 3.0 | 9 |
  | Aegis shield | `aegis.strike-damage` | 5.0 | 15 |
  | Slam centre | `slam.damage-center` | 6.0 | 18 |
  | Slam edge | `slam.damage-edge` | 3.0 | 9 |
  | The launch | `flagpole.finisher-damage` | 72, raw (no multiplier, no cap) | 72 |
  | Aegis reflect | `aegis.reflect` | 0.5: half the parried hit sent back raw | — |

  The launch went through armour and Protection as normal; it was tuned to kill full Prot IV diamond.

## What changed
- **Protection is ignored** by every Auratus hit: the chain hook, the Aegis shield, Gilded Slam, the launch and the Aegis reflect.
  - **What still reduces them:** armour points and toughness, by vanilla's formula, plus Resistance and totems.
  - **What no longer does:** Protection, Blast Protection and Projectile Protection.
  - **How:** a last-step change to just the enchantment part of the damage, only for the player being hit by Auratus at that moment, never anyone else.
- **The config values are now raw HP** (not × the multiplier), tuned against full unenchanted diamond (20 armour, 8 toughness):
  - chain hook **14.495**, which deals exactly 5 HP (2.5 hearts) through full diamond. It's 10√6 − 10, solved from the formula.
  - Aegis shield **20.0**: exactly 8 HP (4 hearts);
  - slam centre **18.0** and edge **9.0**, the same raw damage as before;
  - the chain, shield and slam keep the 40 HP ability cap.
- **The launch is the combo:** it has no setting now.
  - **How it's worked out:** whenever it lands, from the chain, shield and slam-centre settings, so that through full diamond it deals exactly their sum: 5 + 8 + 6.84 = **19.84 HP** (35.65 raw). Changing any of the three moves it.
  - **Unchanged:** the 30-block throw, the fall, the cooldown, the gold burst and Angels Grasp.
  - **One consequence:** on its own the launch no longer quite one-shots full diamond from full health (19.8 of 20). The whole combo (chain + shield + launch) is 32.8 HP, which kills, with a golden apple's absorption too.
- **What each hit deals** (Protection ignored):

  | Hit | Unarmoured | Full iron | Full diamond | Full netherite |
  |---|---|---|---|---|
  | Chain hook | 14.5 | 10.0 | 5.0 | 4.6 |
  | Aegis shield | 20.0 | 16.0 | 8.0 | 7.2 |
  | Slam centre | 18.0 | 13.7 | 6.8 | 6.2 |
  | Slam edge | 9.0 | 5.2 | 2.6 | 2.5 |
  | Launch | 35.7 | 31.4 | 19.8 | 17.3 |

- **Upgrading:** a server with the old Auratus section (it had `finisher-damage`) is converted once (balance 6).
  - **Old defaults** get the new numbers.
  - **Numbers you'd changed** keep their raw damage (× your multiplier).
  - **`finisher-damage` is removed.**
  - The server log lists each change.
- **Docs:** the table is in AURATUS.md, the config comments, the gem's lore (the through-diamond hearts) and the guide text. The `/mythicconfig` labels say "raw HP", and the launch's entry is gone.

## Files
- **Changed:**
  - `AuratusGem.java`: hits go through a new helper that ignores Protection; the launch is worked out; the reflect ignores Protection;
  - `AuratusMath.java`: `throughDiamond`, `rawFor` (the formula inverted), `finisherRaw`;
  - `GemListener.java`: `rawAbilityHit` (raw HP, capped, armour counts);
  - `SoulboundGemsPlugin.java`: the balance 6 migration;
  - `MythicListener.java`: the tuner entries;
  - `GemManager.java` and `GemType.java`: lore (version bumped) and guide;
  - `config.yml`: the values and the table;
  - `AURATUS.md`;
  - `AuratusMathTest.java`: the old Prot IV one-shot test is replaced with the new ones.

## Tested
- Compiles against paper-api 1.21.11, and all 231 unit tests pass. They cover:
  - **Through full diamond:** the chain deals 5 HP and the shield 8; the slam is unchanged.
  - **The launch:** exactly the sum through full diamond (19.84, 35.65 raw); it moves when the chain is retuned; there's no separate setting.
  - **Armour counts, Protection doesn't:** armour cuts the hits; Prot IV would have cut them more; only the enchantment part is removed, on every Auratus hit; nothing goes through the ×3 multiplier.
  - **The docs table** (iron, netherite) and the exact raw value.

## Not tested
- **Nothing was run in game:**
  - the real damage numbers on a server;
  - the Protection removal through Paper's damage modifiers (deprecated but working API);
  - the migration on a real old config.

## In-game test plan
1. **Chain hook:** a friend in full diamond, with and without Protection IV. Hook them: 2.5 hearts either way.
2. **Aegis shield:** catch them with the Aegis: 4 hearts.
3. **The launch:** chain + shield + launch: they're thrown 30 blocks and die from full health, even after a golden apple.
4. **Unarmoured:** the chain deals 7 hearts, the shield 10.

# Wealth: Amplification change

## What I found first
- **Amplification** (Tier 2, 240 s cooldown) was right-clicking *any entity* (a cow would do) with the gem in the main hand.
  - **Who got it:** you and every player you trust within a hard-coded **15** blocks.
  - **The trust check:** it used your trust list (`isTrusted(you, them)`), the same as the other gems.
- **The buff raised the real enchantment levels on items** (+1, at most 10). After 30 s it put them back by inventory slot. Several ways left items enchanted higher **for good**:
  - **Moving an item** to another slot during the 30 s: the item in the old slot was checked instead.
  - **Logging out, a restart, or a crash** in the 30 s: the timer never ran.
  - **Dying:** the dropped items were never put back.
  - **Casting twice:** the second cast recorded the already-raised levels as the "originals".
  - **Armour got +2:** it was raised once as part of the inventory and once more as armour.
- **Rich Rush** is a plain right-click, which did nothing when a player was in your crosshair (to leave room for Amplification).
- **The other controls:**
  - Item Lock is left-click.
  - Pockets is off-hand right-click.
  - Unfortunate is a melee hit.
  - Nothing in Wealth used sneaking: sneak + right-click just did Rich Rush. **There's no clash.**
- **The trust list** is per player (`/bliss trust`).

## What changed
- **Amplification is sneak + right-click** with the Tier 2 Wealth gem, at the air, a block or someone. A plain right-click is always Rich Rush now (aiming at a player no longer blocks it). Item Lock, Pockets and Unfortunate are unchanged.
- **Who's buffed:** you and every trusted player within `wealth.amplification.radius` (8) when it's cast. Untrusted players get nothing. There's no sneaking requirement for them.
- **The buff:** +1 to every enchantment level (at most 10) for `wealth.amplification.seconds` (30) on everything they carry: armour, off hand, every slot.
  - **Never touched:** gems, mythics, the Revenant's mace and the Prismatic Edge.
- **What each buffed player gets:**
  - the message "ᴀᴍᴘʟɪꜰɪᴇᴅ ʙʏ <name>: +1 ᴇɴᴄʜᴀɴᴛᴍᴇɴᴛꜱ ꜰᴏʀ 30ꜱ";
  - gold and green sparkles (HAPPY_VILLAGER and small gold dust) and the existing sound;
  - a countdown on the action bar, at the end of the gem, mythic or Revenant bar, or on its own;
  - "ᴀᴍᴘʟɪꜰɪᴇᴅ ꜰᴀᴅᴇᴅ" when it ends.
- **Never stacks:** casting again refreshes the time, and an item that's already buffed isn't buffed again.
- **Always removed:**
  - **The record:** each buffed item carries its levels from before.
  - **When it goes back:**
    - when the time ends;
    - on death (the drops too);
    - on logout, before your inventory is saved;
    - on plugin disable;
    - after a crash or restart, on join.
  - **Anywhere else it turns up:** dropped, put in a container (or found in one when it's opened), or picked up by someone who isn't buffed. No item can stay enchanted higher.
  - **During the buff:** if something raised an enchantment further, only the +1 comes off. If something lowered it, it's left as it is.
- **The cooldown** is the same (`cooldowns.amp`, 240 s).
- **The guide text and gem lore** now say sneak + right-click and give the radius. The lore version is bumped, so existing gems update.

## Files
- **New:**
  - `AmpMath.java`: who's buffed, the levels up and back, no stacking, the per-item record;
  - `Amplification.java`: casting, the message, sparkles and countdown, and taking it off everywhere;
  - `WealthTest.java`.
- **Changed:**
  - `GemListener.java`: the controls, and the old slot-based boost is removed. The countdown is on the gem bar.
  - `MythicListener.java` and `RevenantMace.java`: the countdown on their bars;
  - `SoulboundGemsPlugin.java`: wiring and shutdown;
  - `GemType.java`: the guide;
  - `GemManager.java`: the lore, and the lore version;
  - `config.yml`: `wealth.amplification.radius` and `seconds`.

## Tested
- Compiles against paper-api 1.21.11, and all 229 unit tests pass (7 new). They cover:
  - **Targeting:** you plus trusted players in the radius only; not untrusted players, not trusted players further away; exactly 8 counts; never twice.
  - **The levels:** +1 and back (Sharpness V acts like VI, then V), the cap at 10, and changes made during the buff.
  - **No stacking:** the time refreshes, and an already-buffed item isn't raised again.
  - **The record** round trips, and a broken one is ignored.
  - **The buff always comes off:** at the end, on death, logout, join after a crash, disable, drops, pickups and containers. The old slot-based boost is gone.
  - **The controls:** sneak + right-click is Amplification, plain right-click is Rich Rush, left-click is Item Lock, and the cooldown is the same.
  - **The message, sparkles, trust check, guide and config.**

## Not tested
- **Nothing was run in game:**
  - the sneak + right-click (air, block, entity);
  - the levels changing on real items (and Sharpness VI actually hitting harder);
  - the message, sparkles and countdown;
  - every way of putting the buff back on a real server.

## In-game test plan
1. **Who's buffed:** sneak + right-click with a trusted friend 5 blocks away and an untrusted player nearby. You and your friend get +1 enchantments for 30 s with sparkles; the untrusted player doesn't.
2. **It always comes off:** a Sharpness V sword acts like Sharpness VI during it, and goes back afterwards. Log out mid-buff and rejoin: the sword is normal.
3. **Rich Rush:** a plain right-click still does Rich Rush.

# Speed: Blur clones rework

## What I found first
- **The clones were three real Vexes,** all spawned on the first hit at random spots within 2 blocks of the target. They had Speed II, and their AI chased the target.
  - **Their own vex damage was cancelled.** Instead, each time a vex's AI attacked, the target took `abilities.blur.clone-damage` (1.0 × the ability multiplier, armour-piercing), at most once a second per clone.
  - **They looked like vexes, not like you,** and appeared and vanished in purple portal particles.
- **The rules** (unchanged):
  - **How it starts:** a melee hit with the Tier 2 Speed gem in the main hand, off cooldown, with powers allowed.
  - **What keeps it going:** each melee hit with the gem.
  - **How it ends:**
    - the target hits you back;
    - `combo-window-seconds` (3) without a hit;
    - you die or change worlds, or the target dies or leaves.
  - **The cooldown** (15 s) starts when it ends.
- **Cleanup gaps:**
  - **Logout and the plugin stopping:** the vexes were only removed on the next 0.5 s tick, and stopping the plugin didn't remove them. A `/reload` could leave them standing until a restart.
  - **The damage timers** were never cleared.
- **Glow colours:** no part of the plugin uses scoreboard teams. The Relay and Temporal outlines are colour overrides on display entities. A team of its own for the clones can't change any other glow.
- **Mannequins** are already used for Astra's body (`MannequinBody`, kept separate so servers without them never load it). The clones use the same class.

## What changed
- **Each clone is a Mannequin** with your skin, a copy of your armour and what's in your hands, and a yellow outline.
  - **The outline:** the clones' own `sg_blur_clones` team, coloured yellow, also with no collision and no name tags.
  - **Only part of the effect:** they can't be hurt, pushed, collided with, targeted by mobs or hit by projectiles (arrows fly through), and make no sounds.
  - **Nothing they wear or hold can ever drop.**
  - **Without Mannequins** (before Paper 1.21.9) they're vexes again. They stand in the same spots and use their charge pose for the swing.
- **One clone per hit in the run,** up to `max-clones` (3):
  - the first on the target's left, the second on their right, the third behind them;
  - 1.2 blocks away (`clone-distance`), facing the target;
  - "the target's front" is the side facing you.
- **They follow the target smoothly:** a third of the way to their spot every tick (the client smooths the moves), or straight there if far behind.
- **The swing:** after each of your hits, each clone swings its arm `clone-delay-ticks` (3) later, and 2 more ticks for each extra clone (`clone-delay-step-ticks`), so they go tk-tk-tk.
  - **That's when its damage lands:** the same `clone-damage`, armour-piercing, still at most once a second per clone.
  - **A clone's own damage never counts as one of your hits.**
- **Sparks:** five times a second, a thin crackling arc of ELECTRIC_SPARK and small yellow dust jumps between two clones (or from the only clone to the target).
- **Two hits within 10 ticks:** every clone flickers out for 2 ticks.
- **When the run ends** (hit back, you stop hitting, you switch away, a death, a world change), every clone shatters at once: yellow dust and sparks where each stood, and a quiet, sharp crackle (`sounds.speed.blur-shatter`, ENTITY_LIGHTNING_BOLT_IMPACT, pitch 2.0, volume 0.4).
- **Removed at once, with nothing left behind:**
  - on logout (yours or the target's), death, world change or chunk unload;
  - on plugin disable;
  - they're never saved.
- **Unchanged:**
  - how Blur starts, the combo window, its endings, the clone damage and the cooldown;
  - Speedy Storm, Thunderstep and the passive.
- **One difference in feel:** the clones arrive one per hit, so on the first two hits there are fewer clones swinging than the old three vexes. That was your design. Each clone's damage and its once-a-second limit are exactly as before.

## Files
- **New:**
  - `BlurMath.java`: the spots, the count, the swing delays, the flicker, facing, smooth following;
  - `BlurClones.java`: the clones, outline, following, swings, sparks, flicker, shatter, removal;
  - `BlurTest.java`.
- **Changed:**
  - `GemListener.java`: Blur uses BlurClones; the clone damage lands on the swing; cleanup on logout, death, world change, chunk unload and disable. The old vex handlers are gone.
  - `MannequinBody.java`: `spawnClone`.
  - `config.yml`: `abilities.blur.max-clones`, `clone-distance`, `clone-delay-ticks`, `clone-delay-step-ticks`, and `sounds.speed.blur-shatter`.

## Tested
- Compiles against paper-api 1.21.11, and all 222 unit tests pass (11 new). They cover:
  - **Placement:** one clone a hit up to the max; left, then right, then behind, 1.2 blocks away, turning with the target; facing it; smooth following.
  - **The swing delay:** 3, 5 and 7 ticks.
  - **The flicker:** fast hits within 10 ticks.
  - **The damage is unchanged:** the same value, once a second per clone, a clone's hit never counts as yours, and being hit back still ends it.
  - **Cleanup:** every end path removes the clones (combo timeout, being hit back, death, world change, logout, chunk unload, disable), they're never saved, and they leave the glow team.
  - **The clones are only an effect,** and the config.

## Not tested
- **Nothing was run in game:**
  - how the Mannequin clones, the yellow outline, the swing, the following, the sparks, the flicker and the shatter look;
  - the vex fallback;
  - whether a swing at the target can be blocked by a clone's hitbox. A hit landing on a clone does nothing, and they stand beside or behind the target, not between you.

## In-game test plan
1. **Three clones:** hit a friend with the Speed gem 3 times. Three copies of you with a yellow outline appear (left, right, behind), each swinging just after you, with sparks between them.
2. **The flicker:** hit fast, and the clones flicker.
3. **The shatter:** your friend hits you back, and every clone shatters into yellow sparks with a crackle.
4. **Logout:** log out mid-Blur. No clones are left behind.

# Item provenance + Bounty Hunter rework

## What I found first
- **ItemProvenanceListener (before):**
  - **No owners:** it wrote a lore line, "STOLEN by X" (red), "GIFTED by X" (yellow) or "STORED by X" (blue), and kept only a name and a kind in the PDC. There was no owner UUID, so a renamed player broke the link, and bounties matched names in the lore text.
  - **"STOLEN by X" named the victim,** so "by" really meant "from".
  - **Lines never cleared:** an item given back to its owner kept its STOLEN or GIFTED line forever.
  - **Container takes:** taking an item out became STOLEN only if a "STORED by" line was on it.
  - **Missing item types:** it tracked swords, axes, pickaxes, shovels, hoes, armour, bows, crossbows, tridents, maces, shields and elytra, but not shears, fishing rods, flint and steel or brushes.
  - **Not excluded:** the plugin's own items (the Revenant, the Prismatic Edge, the finale kit) could pick up lines.
  - **A real bug:** it treated *any* hopper-type inventory as a container, the bounty offering included.
    - **What happened:** putting a stolen item into the offering rewrote its line to "STORED by <you>". The offering then read your own name and refused it.
    - **Result:** the provenance half of the old offering could never work; only the target's player head did.
- **The old Bounty Hunter:**
  - **What it already had:** activation was already Strength in the off hand + right-click. That opened a 54-slot "Bounty Board" of heads (no pages, so players past 54 were cut off). A head opened a hopper ("Offer for <name>").
  - **The offering:** on close it was valid if it held the target's head or an item whose lore line named them. Nothing was used up; every item came back. The 35 s cooldown started then.
  - **The tracking:** it then lasted forever:
    - the compass pointed at them;
    - a CRIT particle line toward them, which everyone nearby could see;
    - the target was told "You feel like you are being watched..." and got "Your hunter is nearby" / "Someone is watching you…" on their action bar.
  - **`/bliss track <player>`** set a bounty for free, with no offering.
  - **A player head in the off hand** stopped Strength's main-hand right-click (Chad Strength).
- **SmallCaps:**
  - `of()` writes small caps.
  - `isHistoryLine` keeps the old history lines out of small caps, and gem lore carries them over when it's rebuilt.
- **Strength config:**
  - `cooldowns.bounty: 35` (fallback `cooldowns-seconds.tier2-ability`), the `strength.bounty-hunter` sound and the HUD icon.
  - There was no `bounty:` section.
- **Strength's other powers** (Nullify, Chad Strength, Frailer, Bloodthorns, the passive) are untouched.

## What changed
### Item provenance (`provenance:`)
- **Tracked:**
  - all armour (elytra, shields and the turtle shell too);
  - swords, spears (all seven, wooden to netherite and copper), axes, bows, crossbows, tridents and maces;
  - pickaxes, shovels, hoes, shears, fishing rods, flint and steel and brushes.
- **Never tracked:** gems, mythics, the Revenant's mace, the Prismatic Edge and the finale kit.
- **One owner, who never changes,** and one status, kept in the item's PDC: `prov_owner` (UUID), `prov_name` (their name at the time) and `prov_type` (the status). The old keys are reused, so nothing new is needed on disk.
- **The rule** (applied whenever an item reaches a player):
  - **Nobody owns it yet:** it becomes theirs, ORIGINAL. That covers crafted, bought, looted, fished, mob drops, and any item from before this update.
  - **The owner gets it:** ORIGINAL again.
  - **The owner dropped it alive (Q, or dragged out of the inventory)** and someone else picks it up: GIFTED.
  - **Anyone else gets the owner's ORIGINAL item** any other way (their death drop, a chest, a frame, an armour stand, a pot): STOLEN.
  - **Passed on again:** it keeps its status and owner (stolen from Moon stays stolen from Moon).
- **How it's applied:** at pickups, and to everything in your inventory after clicks, closing a container, joining, armour stands, frames and pots. So no single way of taking an item can be missed.
- **STORED** is only the display while an item sits in a real container: a chest, barrel, shulker box, ender chest, hopper, dispenser, dropper, pot, frame or armour stand. It's set when you open or use one, or when a hopper picks it up. Plugin menus never count.
- **Keeping provenance through changes:**
  - **Anvils, smithing (diamond to netherite), enchanting and grindstones** keep it: they keep the item's data.
  - **A crafting-grid repair** (two worn tools), dyed leather and a shield with a banner keep the first item's provenance.
  - **Hoppers and droppers** moving items change nothing.
- **The line:** one small-caps line at the bottom of the lore, no italics, replaced (never doubled) whenever the status changes.
  - **ORIGINAL:** "ᴏʀɪɢɪɴᴀʟ" (#D8C3A0) "·" Moon
  - **STOLEN:** "ꜱᴛᴏʟᴇɴ" (#E04848) "ꜰʀᴏᴍ" Moon
  - **GIFTED:** "ɢɪꜰᴛᴇᴅ" (#FFC846) "ʙʏ" Moon
  - **STORED:** "ꜱᴛᴏʀᴇᴅ" (#8FD3FF) "·" Moon
  - **Colours:** the joining word is gray #9A9A9A and the name white.
  - **Config:** words, joiners and colours are all under `provenance:`; `show-line: false` keeps tracking without the line; `enabled: false` turns it all off.
  - **The owner's name** is written as it's spelled (`name-small-caps: true` to change that).
- **Old items:** their "STOLEN by X" lines are removed, and they become ORIGINAL for the next player who holds them.

### Bounty Hunter (`bounty:`)
- **The board:** Strength in your off hand + right-click (off cooldown) opens a 54-slot "Bounty Board".
  - **The heads:** every online player except you, sorted by name. Hover shows their name.
  - **Pages:** with more than 45, arrows on the bottom row and "Page n/m".
  - **Another dimension** shows "ɪɴ ᴀɴᴏᴛʜᴇʀ ʀᴇᴀʟᴍ".
  - **An invisible player** is a faceless head with a scrambled name (rule 16), except for see-invisible admins.
- **The offering:** clicking a head opens a 5-slot hopper, "Offer to the hunt: <name>".
  - **What counts:** items stolen from or gifted by that player, by owner UUID. ORIGINAL items and items linked to anyone else don't count.
  - **On close:** each counting item is used up for 1 minute (`seconds-per-item` 60), up to `max-seconds` (300) left at once. Only the items needed are used; the rest come back, at your feet if your inventory is full.
  - **Messages:** "The hunt begins: 3 minutes." Offering again on the same target adds time: "The hunt grows: 4 minutes left."
  - **Nothing counted:** nothing happens and there's no cooldown, with a line saying why.
  - **The 35 s cooldown** starts when a hunt begins, with the existing sound.
  - **Closing it any other way** (logout, death, teleport, another menu, the plugin stopping) gives everything back. On death the items drop with yours, or stay with keep-inventory.
- **The hunt:**
  - **The thread:** only the hunter sees two thin intertwined DUST strands, #111111 and #8B0000, refreshed every 5 ticks.
    - **Where it runs:** from 1.5 blocks ahead of you toward the target, 14 blocks long (`trail-length`), curving and swaying slightly like a thread. It ends at the target if they're closer.
  - **In another dimension:** no thread, and "ᴛʜᴇʏ ᴡᴀʟᴋ ᴀɴᴏᴛʜᴇʀ ʀᴇᴀʟᴍ" while the timer keeps running.
  - **The time left** is on the action bar: at the end of the gem, mythic or Revenant bar, or on its own otherwise.
  - **When it ends:**
    - when the time runs out ("ᴛʜᴇ ʜᴜɴᴛ ɪꜱ ᴏᴠᴇʀ");
    - when the target logs out (the time is lost) or dies;
    - when the hunter logs out.
  - **The target isn't told** (`notify-target: false`); `true` sends them "ʏᴏᴜ ꜰᴇᴇʟ ᴡᴀᴛᴄʜᴇᴅ".
  - **Removed:** the compass, the CRIT line, and the target's messages.
- **Other changes:**
  - **`/bliss track <player>`** opens the same offering (on the same cooldown) instead of a free bounty.
  - **`/bliss info`** says who you're hunting.
  - **The nearest-player hint** you get holding Strength is unchanged, and is skipped while you're hunting.
  - **Chad Strength** now also works with a player head in your off hand.
- **Cleanup:** a hunt is held only by player ids, and logouts, deaths and the plugin stopping end everything. Nothing lingers.

## Files
- **New:**
  - `ProvenanceMath.java`: the statuses, the rule, what counts for a bounty, the line text;
  - `BountyMath.java`: the offering, the pages, the thread;
  - `BountyHunt.java`: the board, the offering, the hunts, the thread, the action bar, cleanup;
  - `ProvenanceTest.java` and `BountyTest.java`.
- **Changed:**
  - `ItemProvenanceListener.java`: rewritten on the same keys (owners, the rule, STORED, the new line, exclusions, more item types);
  - `GemListener.java`: the old board, offering, compass, line and head checks are removed; it routes to BountyHunt, starts the cooldown and adds the hunt to the gem bar; the quit handler is renamed `onLeave`;
  - `MythicListener.java` and `RevenantMace.java`: the hunt's time on their action bars;
  - `BlissCommand.java`: `/bliss track` and `/bliss info`;
  - `SoulboundGemsPlugin.java`: wiring and shutdown;
  - `SmallCaps.java`: a comment;
  - `config.yml`: `provenance:` and `bounty:`;
  - `LifeTest.java`: follows the renamed quit handler.

## Tested
- Compiles against paper-api 1.21.11, and all 211 unit tests pass (24 new). They cover:
  - **What's tracked:** the full list, nothing else (not horse or wolf armour, totems, heads...), and the game items excluded.
  - **Status changes:**
    - crafted is ORIGINAL;
    - the owner's death drop is STOLEN;
    - a Q drop picked up by a friend is GIFTED;
    - someone else taking it out of a chest is STOLEN;
    - back to the owner (stolen or gifted) is ORIGINAL with the original name;
    - passed on keeps STOLEN or GIFTED and the owner;
    - items from before become the next holder's.
  - **The offering:**
    - only that player's stolen or gifted items count;
    - a minute each, at most 5 minutes;
    - adding time uses only what's needed;
    - at the limit, everything comes back.
  - **The lore line:**
    - the small-caps text for all four statuses;
    - found again so it's never doubled, with other lore left alone;
    - the three colours, no italics, and the config defaults.
  - **The thread:** it starts 1.5 blocks ahead and is about 14 blocks long, the two strands wind round each other, a close target is where it ends, and the bend is slight.
  - **Pages of 45.**
  - **The wiring:** the new board, offering, messages, particles and cleanup; the old head-and-compass version is gone.

## Not tested
- **Nothing was run in game:**
  - the board, its pages and heads;
  - the offering hopper and its close reasons;
  - how the thread looks;
  - the action bars;
  - the real pickup, container, frame, stand and pot events;
  - smithing, anvil and grindstone results keeping the line;
  - how the line looks in the inventory.
- **Smithing, anvils and grindstones** keeping provenance relies on the game copying the item's data (it does in 1.21). It isn't seen running here.

## In-game test plan
1. **Craft a sword:** "ᴏʀɪɢɪɴᴀʟ" in beige, "·" in gray, your name in white.
2. **Containers:** put it in your chest: it shows "ꜱᴛᴏʀᴇᴅ" in light blue. Take it out yourself: original again. A friend takes it: "ꜱᴛᴏʟᴇɴ ꜰʀᴏᴍ you" in red. They give it back: original again.
3. **Gifts:** drop it with Q and a friend picks it up: "ɢɪꜰᴛᴇᴅ ʙʏ you" in gold.
4. **Death drops:** kill a friend and take their armour: stolen from them.
5. **The board:** Strength gem in off hand + right-click shows every online head. Click a friend and put in 2 of their stolen items and 1 random item: 2 minutes of trail, and the random item comes back.
6. **The trail:** follow the black and red thread to them. They go to the Nether: "They walk another realm".
7. **Smithing:** netherite-upgrade a stolen chestplate: still stolen.

# Combat rules module

## What I found first
- **The trust list** (`GemListener.isTrusted`) only decides who gem abilities hit. Plain hits between trusted players aren't blocked, so sparring with a friend counts as a fight.
- **The Revenant:** its mace is a mythic (`RevenantMace.isLiveItem`), so the mace rules never count or touch it. `rules.exempt-revenant` (default false) can exempt its holder from every rule.
- **Gem abilities don't fire the item events these rules use.** Abilities launch projectiles and deal damage in code, never through a player throwing a pearl or wind charge, drinking or eating. Two spots needed care, and both are handled:
  - **A gem hit while holding a mace:** the glide rule only takes away real smash damage (vanilla's `mace_smash` damage type), so a gem hit is never reduced.
  - **Another plugin's revive:** the totem rule only counts real totems.
- **Pantheon** is a separate plugin; this plugin only reads its `points.yml`. Its kill-point messages can't be scrambled from here.
- **Capture** messages name the leader and winner; they now use the scrambled name. Bounty messages get it in the Bounty Hunter rework (next delivery).
- **Finale and Revenant announcements** name players as story beats ("THE SIGNAL HAS CHOSEN ...", "The Revenant rises. ..."). I left them as they are.
- **Existing overlaps:**
  - **Potions and tipped arrows:** progression 1–2 already removes them from inventories; this module bans the harmful ones at every progression.
  - **The finale kit** gives 64 + 64 golden apples, exactly the 128 cap.
  - **`/blissop mace`** (the "Heirloom Mace") still works; that mace gets a hidden id and counts once a player holds it.
- **No config helper class exists;** the plugin reads `getConfig()` directly, and so do the rules. New keys reach an existing config.yml on the next start (copy defaults), as before.
- **SmallCaps.of** writes every refusal and the In combat / Out of combat bar.

## What changed
- **A new `rules:` section in config.yml.**
  - **Switches:** every rule has its own `enabled`.
  - **`rules.worlds`:** set a world to `false` to turn every rule off there (for event worlds).
  - **Exempt from the carry caps and bans:** ops and creative players (and spectators).
  - **Gem and mythic abilities are never affected.**
- **Messages:**
  - **Refusals** go on the action bar, in red small caps, at most once every 2 s per rule per player ("ᴛɪᴘᴘᴇᴅ ᴀʀʀᴏᴡꜱ ᴀʀᴇ ʙᴀɴɴᴇᴅ", "3/3 ᴇɴᴄʜᴀɴᴛᴇᴅ ɢᴀᴘᴘʟᴇꜱ ᴛʜɪꜱ ꜰɪɢʜᴛ").
  - **Cooldowns** use the vanilla item cooldown overlay, and never shorten a longer cooldown something else set.
- **The combat tag (`combat`):**
  - **What starts a fight:** hurting or being hurt by a player: directly, by projectile, by their lit TNT, their tamed pet or their lingering cloud.
  - **When it ends:** after `tag-seconds` (15) with no player damage either way.
  - **The action bar** shows "ɪɴ ᴄᴏᴍʙᴀᴛ" when it starts and "ᴏᴜᴛ ᴏꜰ ᴄᴏᴍʙᴀᴛ" when it ends, nothing in between.
  - **The per-fight counters** reset when the fight ends, on death and on logout.
- **The 16 rules:**
  1. **Enchanted golden apples:** 3 per fight; the 4th is refused and not eaten. No limit outside a fight.
  2. **Golden apples:** you can carry at most 128.
     - **Counted:** the inventory, off hand, cursor and bundles. Enchanted golden apples don't count.
     - **Pickups:** you pick up only what fits; the rest stays on the ground.
     - **Over the cap** after a container take goes back into that container. Otherwise (crafting, anything else) it drops at your feet.
     - **Where it's taken from:** the cursor first, the off hand last.
  3. **Totems:** one totem saves you per fight. A second doesn't activate, so you die. Carrying more is fine.
  4. **Tipped arrows** are banned. They can't be crafted (by hand or in a crafter), shot (bows, crossbows, dispensers), picked up or bought (villager trades are removed). Old ones become normal arrows, same amount, when touched: clicked, picked up, held, on join, or when a container is opened. That includes a loaded crossbow.
  5. **Debuff potions** are banned: any potion with an effect on `rules.debuff-potions.effects`.
     - **The list:** the 15 from your prompt (Weakness, Slowness, Poison, Harming, Wither, Blindness, Darkness, Nausea, Mining Fatigue, Hunger, Levitation, Infested, Oozing, Weaving, Wind Charged).
     - **Brewing** one gives water. They can't be thrown, drunk or bought, and old ones become water bottles when touched.
     - **Positive potions are untouched.**
     - **Turtle Master** has Slowness, so it's banned too. Take `slowness` off the list if you want to keep it.
  6. **Cobwebs:** carry at most 128, handled like golden apples.
  7. **Ender pearls:** a 7 s cooldown in a fight (vanilla's otherwise).
  8. **Wind charges:** a 5 s cooldown, always.
  9. **Chorus fruit:** a 7 s cooldown in a fight.
  10. **Maces:** only `max-on-server` (3) can exist.
      - **Hidden ids:** every mace gets one, recorded in `maces.yml`.
      - **Maces from before the rule** get an id and count as soon as a survival player holds one, picks one up or joins with one. A mace in the creative menu doesn't count until a survival player has it.
      - **Race mode** (default): crafting is open until 3 exist, and each craft is announced to everyone ("ᴀ ᴍᴀᴄᴇ ʜᴀꜱ ʙᴇᴇɴ ꜰᴏʀɢᴇᴅ (1/3)"). After that the recipe gives nothing, with a message.
        - **Shift-click crafting** is refused, so each mace is counted.
        - **Crafters** (the block) count too.
      - **Event mode:** no crafting; `/rules mace give <player>` still counts toward the 3.
      - **A lost mace** (burnt in lava or fire, blown up, fallen into the void, or despawned) is marked destroyed. With `destroyed-frees-slot: true` its slot opens again.
      - **Enchant caps:** Density at most III and Breach at most II, lowered at the enchanting table, on the anvil, and when the mace hits.
      - **No smash damage** while gliding or within 2 s after gliding; the hit does plain mace damage. Vanilla already blocks the smash while gliding; the 2 s after landing is new.
  11. **End crystals** don't hurt players; they still work for the dragon. Block damage: `break-blocks`.
  12. **Bed and respawn anchor explosions** don't hurt players. Block damage: `break-blocks`.
  13. **TNT minecarts** can't be crafted (by hand or in a crafter), placed (by hand or by a dispenser) or used on rails.
  14. **Riptide:** an 8 s cooldown in a fight. The cooldown is on tridents, so it also covers throwing one.
  15. **Elytra:** no gliding for 5 s after taking damage from a player.
  16. **Invisibility hides your name.** It covers a potion, or anything that makes you invisible, gem abilities included.
      - **Death messages:** an invisible killer or victim is an obfuscated scramble of 4–10 letters, and "using [item]" is removed.
      - **Chat:** only the name is scrambled, never the message (`chat-name`).
      - **Capture:** the boss bar leader and the win title and message are scrambled.
      - **The tab list** is left alone (`tab: false`); `true` hides them from it while invisible.
      - **Who sees the real name:** players with `soulbound.rules.see-invisible` (ops by default) in chat, death messages and the capture win. The console log always does.
- **`/rules`** (`soulbound.rules.admin`, ops by default, with tab completion):
  - `status`: every rule, on or off, with its numbers, how many are in a fight, and the mace count;
  - `reload`: reads config.yml again;
  - `toggle <rule>`: turns one rule on or off and saves;
  - `mace give <player>` and `mace list` (each mace's id, who was last seen with it, and how it was made).

## Files
- **New:**
  - `RuleMath.java`: the parts that need no server (fights and their counters, carry caps, the debuff check, mace modes, the smash window, the scramble, the rule list);
  - `RuleCore.java`: what every rule shares (on or off, per world, exemptions, refusal messages);
  - `CombatRules.java`: the combat tag, gapples, totems, the cooldowns, elytra, crystals, beds and anchors, TNT minecarts, invisible names;
  - `ItemRules.java`: carry caps, tipped arrows and debuff potions;
  - `MaceRules.java`: the mace count, modes, ids, enchant caps and the smash rule;
  - `RulesCommand.java`: `/rules`;
  - `RulesTest.java`.
- **Changed:**
  - `SoulboundGemsPlugin.java`: creates and registers the module, `/rules`, and the scrambled-name helpers; puts the tab list back on disable;
  - `CaptureManager.java`: the leader and winner names go through the scramble;
  - `plugin.yml`: `/rules`, `soulbound.rules.admin` and `soulbound.rules.see-invisible`;
  - `config.yml`: `rules:`.

## Tested
- Compiles against paper-api 1.21.11, and all 187 unit tests pass (15 new). They cover:
  - **The combat tag:** a fight lasts 15 s after the last hit, each hit pushes the end back, In combat / Out of combat show once, and players' fights are separate.
  - **The per-fight counters:** 3 gapples then refused (a refused one isn't counted), no limit outside a fight, and a fresh count in the next fight. One totem per fight, and both counters reset on death or logout.
  - **Carry caps:** what fits, a third stack refused, the excess, and the order extra is taken in (off hand last).
  - **The debuff check:** namespaced keys, any case, Turtle Master, positive potions untouched, and all 15 effects from the prompt on the list.
  - **Maces:** race and event modes, the 4th blocked, a give counting, the enchant caps and the smash window.
  - **Invisible names:** the scramble is 4–10 letters (every length comes up), and the death message drops the weapon and scrambles an invisible killer or victim but not the other.
  - **The wiring:** every rule has its own `enabled` with the prompt's defaults, every switch is read, the listeners and `/rules` are registered, the permissions exist, capture uses the scramble, the Revenant's mace is excluded, and lost maces are caught.
- **A bug caught by the existing tests:** the carry count read the inventory in a way that throws on empty slots. Fixed before delivery.

## Not tested
- **Nothing was run in game.** Every event handler is untested on a real server:
  - pickups, container clicks and drags, crafting, brewing, villager trades, dispensers, crossbows, the conversions;
  - the cooldown overlays, the totem cancel, the glide cancel;
  - crystal, bed and anchor explosions;
  - the mace announcements, ids and `maces.yml`, the anvil and table caps, the smash damage;
  - death message and chat scrambles, the tab list option, `/rules`.

## In-game test plan
1. **Gapples:** fight a friend; eat 3 enchanted gapples fine, the 4th is refused. After 15 s out of combat you can eat 3 again.
2. **Totems:** pop a totem, then take lethal damage again in the same fight: you die.
3. **Carry caps:** try to pick up a third stack of golden apples or cobwebs: refused.
4. **Bans:** craft or shoot a tipped arrow, brew a Weakness potion, throw a Harming potion: all blocked. Old ones turn into arrows / water bottles.
5. **Cooldowns:** pearl twice in a fight: 7 s cooldown. Wind charge: 5 s. Chorus in a fight: 7 s.
6. **Maces:** craft 3; each is announced and the 4th is blocked. Enchant Density V: it's reduced to III. Mace-smash while gliding: no smash damage.
7. **Explosions:** blow up an end crystal, a bed in the Nether and an anchor in the Overworld next to a friend: no damage to them.
8. **Elytra:** take a hit, then try to glide right away: you can't for 5 s.
9. **Invisibility:** drink Invisibility and kill a friend: the death message shows a scrambled name and no weapon. Chat while invisible: your name is scrambled and the message is normal. An admin with see-invisible sees your real name.

# Renameable gems and player nicknames

## What I found first
- **Gem names and colours** came from fixed fields on GemType (`display`, `color`), used in 64 places: item names, chat, the `/bliss` menu and config titles, capture, finale and energy messages, `/bliss` and `/blissop` replies.
- **Ability names** were hardcoded in about 200 player-visible strings across 17 files: the "◆ Used Crisp." lines, hit and cooldown messages, the Heretic, Auratus and Relay messages, rift and finale texts, and the tuners' labels.
- **Each gem's lore** is written by hand, with uppercase names and icons ("🔥 FIREBALL 🔥").
- **No separate in-game "Auratus page" exists.** The Auratus text players see is its item lore and its messages, which are covered here. AURATUS.md is a doc only.
- **Tier names** appeared in the `/bliss` menu ("Tier I" / "Tier II"), and as "Tier 2" in the lore.
- **Refreshing:** gems already rebuilt their lore when a version stamp changed; that's reused here.
- **Upgrades and repairs** change the same item, so a nickname stored on it survives them. The Trader makes a new gem, so the nickname correctly doesn't follow.
- **No `/gems` or `/gem` command existed, and nothing touched anvils.**

## What changed
- **`names.yml`** (in the plugin folder) holds every gem's name, colour and ability names, the tier names, and `max-length` (32).
  - It's created with the current names, so nothing changes until someone edits it.
  - It covers the mythics (Heretic, Auratus, Relay) and named passives (Phasing, Autosmelt, Hemorrhage, Feathered Fall, Tuned In ...).
  - Generic stat passives ("Speed", "Strength", "Luck", "Fire Resistance", "Enchants Sharpness") aren't in it: they're descriptions, and swapping those words would change unrelated text.
  - The ids (FIRE, crisp, ...) never change, so configs and saves keep working.
- **What uses the names:**
  - gem item names and lore (the lore heading takes the new name and colour);
  - the `/bliss` menu (tier labels too) and `/bliss config`;
  - the mythic tuners, every chat message, title and action-bar text that names a gem or ability;
  - capture, finale, Prophet, Rift and death/drop messages;
  - `/bliss` and `/blissop` replies.
- **How the swap works:**
  - Gem names and colours are looked up where they're used.
  - Ability names in messages and lore go through one pass that swaps a renamed name, as written and in CAPITALS, including the old spellings ("Unfortunate", "Aegis", "Time Dilation").
  - It works on whole words only, and only for names that were changed.
  - With an untouched `names.yml`, every item, message and menu is exactly as before (tested).
- **Names may use MiniMessage (`<gold>`) or `&` colour codes.** Clicks, hovers, inserts, fonts and newlines are stripped. A name can be at most `max-length` letters (colour codes don't count). A coloured name inside a line is followed by that line's own colour again.
- **Commands** (`soulbound.admin.names`, ops by default, with tab completion):
  - `/gems rename <gem> <name...>` and `/gems rename <gem>.<ability> <name...>` (an ability id, or its current name with `_` for spaces);
  - `/gems color <gem> <#hex or chat colour name>`;
  - `/gems names reset [gem]` (one gem, or everything including the tiers);
  - `/gems names refresh` (re-reads `names.yml` after editing it by hand);
  - `/gems info <player>` (their gems, tiers and nicknames).
  - Every change saves `names.yml` and rebuilds every online player's gems at once.
- **Gems also pick up the current names** on join and on a hotbar switch.
- **Nicknames:**
  - **Setting one:** rename your gem on an anvil, or `/gem nickname <name...>`. `/gem nickname clear` removes it, and `/gem nickname clear <player>` (admin) removes theirs.
  - **Shown as** `"Sunny" (Fire)` (`nicknames.format`), with the server's gem name.
  - **Stored on the gem,** so it stays through death and keep-on-death, upgrades, repairs and restarts, and doesn't move to a different gem.
  - **The rules (`nicknames:`):**
    - `enabled`;
    - `max-length` 16;
    - `allowed` characters (letters, numbers, spaces, basic punctuation);
    - no colour codes unless you have `soulbound.nickname.color`;
    - `blocked-words`, checked anywhere in the name, any case, even split up with dots or spaces;
    - `cooldown-minutes` 10 (admins aren't held to it).
  - **When a name is refused,** you get a clear message (on the action bar at the anvil).
  - **An anvil rename** costs 1 level. A blank or unchanged name gives no result, so a gem can never lose its name.
  - **Mythics** can be nicknamed (`mythic-nicknames`), and the nickname is wiped when one changes hands (picked up, on join, or on a hotbar switch by someone else).

## Files
- **New:**
  - `GemNames.java`: `names.yml`, lookups, the swap pass, cleaning, colours;
  - `Nicknames.java`: the rules, the format, the cooldown;
  - `NamesCommand.java`: `/gems` and `/gem`;
  - `GemNameListener.java`: refresh on join and hotbar switch, anvil nicknames, the mythic wipe;
  - `GemNamesTest.java`.
- **Changed:**
  - `GemType.java`: `shown()` and `tint()`;
  - `GemManager.java`: item names, lore through the names, the refresh stamp, nicknames on the item;
  - `SoulboundGemsPlugin.java`: loads `names.yml` before any gem is made, and wires the commands and listener;
  - `plugin.yml`: the two commands and two permissions;
  - `config.yml`: `nicknames:`;
  - `MenuGUI.java`: the tier names;
  - Messages, titles and labels routed through the names: `GemListener`, `MythicListener`, `AuratusGem`, `RelayGem`, `RelayRift`, `Finale`, `LooseMythics`, `CaptureManager`, `CaptureCommand`, `ConfigGUI`, `EnergyManager`, `BlissCommand`, `BlissOpCommand`, `TurmoilCommand`.
- **Left out on purpose:**
  - `/bliss give`'s tab completion keeps the ids it parses;
  - the Temporal domain's ownership marker file;
  - console-only logs.

## Tested
- Compiles against paper-api 1.21.11, and 172 unit tests pass. They cover:
  - **Name lookup:** the defaults (exactly the old names and colours, Relay's hex included), and the fallbacks for unknown abilities and tiers.
  - **Untouched names:** text comes back exactly as given.
  - **Renaming a gem:** in messages and CAPS headings; "Fire Resistance" is left alone; a mythic name too.
  - **Recolouring.**
  - **Renaming an ability:**
    - plain, after a colour code, in CAPS, and the old spellings;
    - longest names first, whole words only;
    - a coloured name restoring the line's colour.
  - **Cleaning:** clicks stripped, colours kept, no newlines, the length cap.
  - **Tiers, and reset:** for one gem and for everything.
  - **`names.yml`:** created with the defaults, and a round trip.
  - **Nickname validation:** length, blocked words (even split up), characters, colour codes with and without the permission, turned off, a clear message.
  - **The format and the cooldown,** and the config defaults.
  - **The wiring:** every lore list goes through the names, item names use them, every "Used ..." line goes through them, more than 100 messages and labels are routed, and the commands are registered.

## Not tested
- Nothing was run in game:
  - the anvil (PrepareAnvilEvent, the result, the cost);
  - the commands and tab completion;
  - how renamed and recoloured names look in lore, menus and the action bar;
  - the refresh on join and hotbar switch;
  - the mythic nickname wipe.

## In-game test plan
1. **`/gems rename fire Solaris` and `/gems rename fire.crisp Scorch`:** the item, action bar, menus and messages all say Solaris / Scorch right away.
2. **`/gems color fire #FF8A2A`:** the colour changes everywhere.
3. **Rename your gem on an anvil to "Sunny":** it shows "Sunny" (Solaris). Die, upgrade, restart: the nickname stays.
4. **Refusals:** try a blocked word and a 30-character name; each is refused with a clear message. Try again within 10 minutes: refused with the time left.
5. **`/gems names reset`:** everything is back to the defaults.
6. **Mythic nicknames:** nickname Auratus, drop it, let a friend pick it up: the nickname is gone.

# Life revamp

## What I found first
- **Circle of Life:**
  - The steal took 5 hearts from **every** player within 12 blocks, trusted friends included, not just the one you clicked.
  - With nobody around it only mended your armour, which every cast also did (20 durability per piece).
- **The heart locks** (Heart Drainer, the steal) had two bugs:
  - **Bonuses could become permanent:** they saved your current max health (including any bonus) and later wrote it back as your *base*. A blessed player who got Heart Drained would have kept the +4 hearts for good.
  - **Logging out lost hearts:** if you logged out during a lock, your hearts never came back.
- **Vitality Vortex:**
  - It turned logs into gray concrete and leaves and flowers into light gray concrete within 8 blocks, **permanently**.
  - With fewer than 5 of those blocks it failed and refunded the cooldown.
  - Its buffs lasted 20–60 s and its Resistance level (0 to 2) grew with the count.
- **Unchanged:** the passive (Regeneration, Absorption II, Saturation, Wither removed), Heart Drainer, and every cooldown (Circle 120 s, Vortex 60 s).
- **The sound rules** said Life has "no amethyst". The blessing uses the amethyst chime as you asked; the comment is updated, and the sound test allows the chime to be shared with the Relay.

## What changed
- **Circle of Life has two versions, with one shared cooldown:**
  - **The steal:** an untrusted player in front of you (within 12 blocks) means the steal, as before. It now never takes from your trusted players.
  - **The blessing:** anything else (the air, a block, nobody, a friend).
    - **The ring:** about 5 s of pink rings flat on the ground (radius `life.circle-of-life.blessing.radius`, 6), slowly turning, with hearts, a few green sparkles and a soft white shimmer rising at the edge. The sound is `sounds.life.blessing`.
    - **Who's blessed:** you and every trusted player in the ring when it's cast. Untrusted players get nothing.
    - **What they get:**
      - +4 hearts (max health +8) for `seconds` (30);
      - full hunger and saturation;
      - Regeneration II for `regeneration-seconds` (10).
    - **The hearts can't stick:** they're one keyed max-health modifier that's never saved, so they can't stack. They come off when the time's up, and on death, respawn, logout, rejoin, plugin reload and server stop. A restart can't keep them.
  - **Armour mending** still happens on both versions.
- **Heart locks:** they now read and restore your own base max health, so a bonus is never baked in. A logout or server stop mid-lock gives the hearts back at once. Heart Drainer works exactly as before.
- **Vitality Vortex works anywhere:** it always gives its buffs, with the same formula as before, counted on the blocks it drains. A bare spot still gives 20 s with Resistance I.
- **Vitality Vortex drains the land** (`life.vitality-vortex`):
  - **The patches:** in `drain-radius` (5), a patchy `drain-chance` (0.45) share of eligible blocks turns into weighted dead blocks (`dead-blocks`): the five dead coral blocks, andesite, tuff, gravel, coarse dirt and cobblestone.
  - **Plants and leaves:** plants on them wither (a dead bush, or gone; both halves of a tall plant). Crops on farmland wither on their own. Drained leaves vanish.
  - **The spread:** outward over a second, with green-to-grey motes flowing from the drained blocks into you.
  - **Underground** (no sky, a ceiling within 6 blocks): a sphere, so the floor, walls and ceiling turn grey.
  - **The same filter as Crisp:** only natural blocks; never block entities, anything built, bedrock, capture points, Rift blocked areas or the finale's arena.
  - **Liquids:** it never touches a block next to water or lava, so it never opens a way for a liquid. Gravel is only placed on solid ground, so nothing it places can fall.
  - **Regrowing:** after `restore-after-seconds` (30) it grows back outward over about 1.5 s, exactly as it was, with green sparkles and `sounds.life.regrow`. A spot a player broke or changed is left as it is.
  - **Drops:** breaking a drained block drops its dead version.
  - **Saved:** pending restores are saved, so a restart or crash puts the land back on start.
  - **`drain: false`** turns the land effect off.
- **The shared land engine:** Crisp and the Vortex now share one land engine (no second copy), and Crisp works exactly as before. `LandWorks` holds:
  - the ledger (`LandLedger`, renamed from `CrispLedger`);
  - saving, to `land-restore.yml` (it also reads the last version's `crisp-restore.yml`);
  - the natural-blocks filter and the places it keeps out of;
  - the guards (pistons, explosions, endermen, buckets, liquid flow, fire spread, leaf decay).
- **Lore and guide:** they explain both Circles of Life and the Vortex (lore version 9).

## Files
- **New:**
  - `LandWorks.java`: the shared engine;
  - `LandMath.java`: the shared filter, plants, patches, underground check;
  - `VortexDrain.java`;
  - `LifeBlessing.java`;
  - `LifeMath.java`: the Circle choice, who's blessed, the hearts timer;
  - `LifeTest.java`.
- **Renamed:** `CrispLedger.java` → `LandLedger.java`.
- **Changed:**
  - `CrispLand.java`: now built on LandWorks, same behaviour;
  - `CrispMath.java`: pits only, the rest moved to LandMath;
  - `GemListener.java`: the Circle of Life routing, the steal skipping trusted players, the blessing, the Vortex, and heart locks on the base value restored on logout and stop;
  - `SoulboundGemsPlugin.java`: wiring;
  - `GemType.java` and `GemManager.java`: lore and guide text;
  - `config.yml`: the `life:` section, two sounds, the life sound comment;
  - `FireTest.java`: the shared names;
  - `GemSoundsTest.java`: the amethyst chime.

## Tested
- Compiles against paper-api 1.21.11, and 162 unit tests pass. They cover:
  - **The blessing target choice:** an untrusted player in front gives the steal; a friend in front, or nobody, gives the blessing.
  - **Trusted-only buffs:** you and your trusted players once each; strangers get nothing; it's your own trust list that counts.
  - **The extra hearts:** a second blessing refreshes the timer, never +8; they come off when the time's up and on death, logout and rejoin; never taken twice. The modifier is unsaved and replaced, every cleanup path calls it, and the plugin start and stop clear it.
  - **Heart locks:** on the base value, given back on logout and stop, and the steal skips friends.
  - **The eligible-block filter:** naturals and leaves yes; placed leaves, chests, beds, doors, redstone, signs, banners, heads, bedrock, planks, farmland, ores and block entities no; flowers, grass, ferns, crops and tall plants wither.
  - **The Vortex:** it always works, with its buffs; the drain skips blocks holding back liquids and never places gravel that can fall.
  - **The config.**
  - All the Fire and Crisp tests still pass on the shared engine.

## Not tested
- Nothing was run in game. Unverified:
  - the ring and motes;
  - the hearts on a real player;
  - the drain and regrow in a real forest, desert and cave;
  - the restart restore.

## In-game test plan
1. **Steal:** right-click a player: steal 5 hearts as before (a trusted friend standing nearby keeps theirs).
2. **Blessing:**
   - right-click the air with a trusted friend and an untrusted one nearby;
   - a pink ring appears; you and your friend get +4 hearts, full hunger and Regen II; the untrusted player gets nothing;
   - after 30 s the hearts go away;
   - die during it: no leftover hearts. Log out and back in during it: none either.
3. **Vortex in a forest, a desert and a stone cave:** it works everywhere; the ground around you turns patchy dead coral, andesite and gravel, with particles flowing into you.
4. **Vortex in a cave:** the floor, walls and ceiling around you all turn patchy grey (a sphere), and it all grows back after 30 s.
5. **Vortex next to a chest, a door and a bed:** they're untouched.
6. **Regrowth:**
   - wait 30 s after a Vortex: the ground regrows outward with green particles, exactly as it was;
   - break one dead block before then: that spot stays broken;
   - restart the server mid-drain: the land is restored on start.
7. **Heart Drainer on a blessed player:** after both wear off, their max health is exactly what it was.

# Fire revamp

## What I found first
- **Fireball cooldown:** 180 s in the code fallback, `cooldowns.fireball` and the config comment. No lore mentions the time.
- **Fireball charge:** a fixed time worked out from how long you'd held it: a full charge in 3 s, or 1.5 s on fire blocks (obsidian and crying obsidian were on that list too). It then decayed after 8 s off fire blocks.
- **Crisp's land change was permanent, with no restore and no safety checks:**
  - It used a radius of 6 at Tier 1 and 8 at Tier 2.
  - It converted the block *under* the top block (the dirt under the grass), so you mostly couldn't see it.
  - Its fire and lava never appeared: their check for an empty spot could never pass.
  - Nothing stopped it converting chests or anything built.
- **Kept unchanged:** the damage (4 plus 5 s of fire to untrusted players and mobs), the smelting of drops, Cozy Campfire, Meteor Shower and the passives.
- **No Life revamp code exists,** so the land change, restore and safety code is new (CrispLedger can be reused for Life later).

## What changed
- **Fireball cooldown 180 → 120 s**, in the config and the code fallback. A server still on 180 is moved to 120 once (balance version 5).
- **Fireball charge:**
  - **Full charge:** `fire.fireball.charge-seconds` (20). Standing on or in a block from `fire.fireball.fire-blocks` it charges twice as fast, a full charge in `charge-seconds-on-fire` (10).
  - **The fire-block list:** netherrack, magma, every blackstone (`*BLACKSTONE*`), basalt and its variants, soul sand and soil, both nyliums, both campfires, fire and lava. Crisp's blocks all count. Obsidian is no longer on it.
  - **How it charges:** the charge grows every 2 ticks, so stepping off slows it again from where it is and never resets it.
  - **While boosted:** the bar text turns a brighter orange with " x2", and a few flames rise from your feet. Boss bars have no orange colour, so the bar itself stays yellow.
  - **The 8 s decay is gone:** with a 20 s charge it would drain before it ever filled.
  - **Unchanged:** the charge still sets the explosion power and the model size.
- **Crisp: the land catches fire** (`fire.crisp`, with comments):
  - **Patches:** in `radius` (5), a `chance` (0.45) share of eligible blocks turns into Nether blocks from `blocks` (weighted). They form random clumps, each its own block type, never a solid disc, and different every cast.
  - **The spread:** outward from you over a second, with flames and lava bursting up.
  - **Fire:** on some new netherrack (`fire-chance` 0.15), only where fire can sit. It never spreads or lights anything.
  - **Lava pits:** up to `lava-pits-max` (2), each with `lava-pit-chance` (0.5).
    - **Shape:** 1-deep, 1 to 3 across (one block, a 2×2 or a plus).
    - **Where:** on the floor only, solid on every side and below so it can't flow, and never next to or under water.
    - **Never under anyone:** not within a block of the caster's feet, and never under anyone standing, checked as the pit forms.
    - **Distance from the edge:** at least 2 blocks inside it, away from water flowing in.
  - **Underground** (no sky, and a solid ceiling within 6 blocks; leaves don't count, so standing under a tree isn't a cave):
    - **The area is a sphere** of the same radius: the exposed floor, walls and ceiling turn.
    - **Pits stay on the floor,** and lava drips from the ceiling for the whole duration.
  - **Evaporation (`evaporate`):**
    - **At the cast:** all water in the area goes at once, with steam and a hiss (`sounds.fire.crisp-evaporate`): sources, flowing water, waterlogged blocks, seagrass and kelp.
    - **While it lasts:** water flowing in from outside steams away every 4 ticks.
    - **On cooling,** it all comes back exactly as it was.
    - **Exceptions:** water touching lava is never removed (no lava can flow into it), and a waterlogged chest or sign keeps its water.
  - **Cooling:** after `restore-after-seconds` (30), every changed block goes back to exactly what it was, over about 1.5 s with steam and a soft hiss (`sounds.fire.crisp-cool`).
    - **The order:** fire out first, then the pits, then the land, the plants, and the water last.
    - **A spot a player broke or replaced** is left as it is now.
  - **Plants:** a single plant on a block that turns (grass, flowers) is cleared and comes back with it. A block under a double plant, a torch, a slab and so on is left alone.
  - **Only natural ground changes:** grass, dirt, coarse and rooted dirt, podzol, mycelium, moss, mud, sand, red sand, gravel, clay, stone, granite, diorite, andesite, deepslate, tuff, calcite, dripstone, snow blocks, logs (not stripped) and leaves that grew there.
  - **Never:** anything with a block entity, anything built, bedrock, ores, a running capture point, a Rift blocked world or area (or the Temporal domain), or the running finale's arena.
  - **While it lasts:**
    - breaking a Crisp block drops nothing;
    - its lava can't be picked up with a bucket and never flows;
    - pistons, explosions and endermen leave its blocks alone;
    - leaves near it don't decay (a log turned to netherrack would otherwise make them fall for good).
  - **Saved:** pending restores go in `crisp-restore.yml`, so a restart (or a crash) puts the land back on start. A normal stop cools everything at once.
  - **`land: false`** turns the land effect off. Crisp still hurts and smelts as before.
- **Guide text:** Crisp's line says it cools back.

## Files
- **New:**
  - `CrispMath.java`: the block filter, patches, pits, the underground check;
  - `CrispLedger.java`: what changed and the exact restore, saved as text;
  - `CrispLand.java`: the cast, spread, evaporation, dripping, cooling, saving and guards;
  - `FireballCharge.java`: the charge and the fire-block list;
  - `FireTest.java`.
- **Changed:**
  - `GemListener.java`: the new fireball charge and boss bar, the cooldown fallback, and Crisp calling the land effect (its old permanent land code removed);
  - `SoulboundGemsPlugin.java`: wiring, and balance version 5 (the fireball cooldown);
  - `RelayRift.java`: `configuredBlock`, the blocked worlds and areas without the finale's seal;
  - `RelayGem.java`: a `rift()` accessor;
  - `Finale.java`: `inArea`;
  - `GemType.java`: Crisp's guide text;
  - `config.yml`: `fire.fireball` charge keys, `fire.crisp`, two sounds, the fireball cooldown and comment.

## Tested
- Compiles against paper-api 1.21.11, and 154 unit tests pass. They cover:
  - **The fireball cooldown:** 120 in the config, the fallback and the migration.
  - **The charge:** exactly 20 s, or 10 s on fire; stepping off at half carries on from half; never over full.
  - **The fire-block list:** every listed block, including blackstone variants; grass, stone and obsidian are not on it; every Crisp block is.
  - **The eligible-block filter:** naturals yes; chests, beds, doors, redstone, signs, banners, heads, bedrock, planks, cobble, ores and stripped logs no; placed leaves no; any block entity no.
  - **The underground check:** no sky plus a ceiling within 6 blocks.
  - **The patches:** the exact share, never all of them, different per cast, and clumped.
  - **Lava pits:** on the floor only, enclosed, solid below, never at or beside the caster's feet, never under someone standing, never next to water or under water flowing in.
  - **The restore:** the exact block data back; a player-changed spot left; the order fire → pit → land → water; nothing twice; saved entries read back the same.

## Not tested
- Nothing was run in game. Everything that needs a world is unverified:
  - how the patches, spread, fire, pits, dripping lava, steam and cooling look;
  - the underground sphere in a real cave;
  - evaporation and keeping a real lake dry;
  - the restart restore;
  - the boss bar x2 and the flames.

## In-game test plan
1. **Fireball:**
   - the cooldown is 120 s;
   - charging on grass takes 20 s to full;
   - on netherrack or magma it takes 10 s and the bar shows x2;
   - stepping off halfway slows it again without resetting.
2. **Fireball on Crisp's blocks:** cast Crisp, then charge a fireball standing on the Nether blocks: 10 s.
3. **Crisp in a plains biome, three times:**
   - random Nether patches, some fire, sometimes one or two small lava pits, never under you;
   - after 30 s it cools back with steam, exactly as before.
4. **Crisp in a cave:**
   - the floor, walls and ceiling turn to Nether blocks;
   - lava drips from the ceiling;
   - pits only on the floor;
   - it all cools back.
5. **Crisp next to a chest and a bed:** they're untouched.
6. **Crisp at the edge of a lake:**
   - the water in the area steams away;
   - it stays dry while it lasts, and water from outside doesn't refill it;
   - when it cools, the lake is back exactly as it was.
7. **Restart the server during Crisp:** the land is restored on start.
8. **Also check:**
   - break a Crisp block: nothing drops;
   - try to bucket a pit: you can't;
   - Crisp's fire doesn't spread to grass or trees.

# Astra revamp

## What I found first
- **Controls (Tier 2, gem in the main hand):**
  - left-click Daggers;
  - right-click air or a block: Projection;
  - right-click a creature: Astral Void;
  - hitting something: Unbounded;
  - off-hand right-click: Drift.
- **Drift:** Tier 1 was the ghost horse; Tier 2 was Speed V and Jump III. Both lasted 5 s, with a 15 s cooldown.
- **Daggers** always circled in front of you while the Tier 2 gem was held, snapped into place every tick. Each click threw a hidden arrow carrying the dagger model, and the 90 s cooldown started after the 5th.
- **Projection:**
  - Invisibility and flight (not spectator) for up to 60 s, leaving a zombie body.
  - It already sent you back to the body at the end.
  - Ghost hits disabled the victim's gem for 10 s at half damage.
  - **Its real cooldown is 20 s,** not 120: `projection` isn't in the cooldown table, so it falls back to `cooldowns-seconds.power`. It's kept at 20 s, and the config comment is fixed.
- **Unbounded:** on a hit, you rode the creature as an invisible passenger for up to 15 s, with 30 s between uses. Leaving disabled your own gem for 30 s. Nothing happened to the target.
- **Void:** a 120 s cooldown; it disabled untrusted players' gems within 10 blocks for 20 s, centred on the creature you clicked.
- **Phasing:** a 10% (Tier 1) or 15% (Tier 2) dodge, with portal particles.
- **Mannequin** is in paper-api 1.21.11 (and 26.2).

## What changed
- **Controls (Tier 2, main hand):**
  - left-click Daggers;
  - right-click a player: Unbounded;
  - right-click anywhere else: Astral Void;
  - sneak + right-click: Astral Projection (nothing else uses it, so there's no clash);
  - off-hand right-click: Drift, unchanged.
  - A right-click on a player can arrive as two clicks in the same tick; only the first counts.
- **Lore, guide text and menu:** the gem lore now shows each control, and the guide blurbs are rewritten. Existing gems rebuild their lore once (lore version 8).
- **Dimensional Drift:** the ghost horse at both tiers. The Tier 2 speed surge is gone. Same 5 s and 15 s cooldown.
- **Daggers:**
  - **None until you use them.** The first left-click makes 5 appear in a fan behind your shoulders, tips forward, growing in over 4 ticks, and throws the first at once. Each click after throws the next one from behind you, at what's under your crosshair (same speed and damage).
  - **Following you:** the waiting daggers follow you smoothly and turn with you. They glide to you every 2 ticks, smoothed by the client, and their turning is an interpolated pose.
    - **Why not mount them:** a player carrying passengers can't be teleported by plugin abilities, so Rift, Rewind or the finale would silently fail.
  - **The linger timer:** `astra.daggers.linger-seconds` (8) without a throw, and the rest fade out and the cooldown starts, as if all 5 were thrown. The cooldown still starts after the 5th.
  - **Cleanup:** death, logout, world change, gem swap, projection and plugin disable all clear the waiting daggers and start the cooldown, so swapping can't reset a volley.
- **Astral Projection:**
  - **Spectator** for `projection.seconds` (10). Your body is left exactly where you stood: a Mannequin with your skin and armour (copies), or on a server without Mannequin, a no-AI silent zombie with your head and armour.
  - **The body** can't burn, despawn, drop anything or be pushed, isn't saved to the world, and hangs in place even mid-air.
  - **Limits:** you can't go past `max-distance` (48) from your body (pulled back to the edge), can't possess anything, and can't use portals or the spectator teleport menu.
  - **Tagging:** left-click a player within `tag-range` (4) to tag them.
    - Their gem locks for `tag-lock-seconds` (6) through the existing gem disable.
    - They get the spook: `sounds.astra.tag-spook` (Vex charge plus quiet cave ambience, only they hear it), a 1.5 s Darkness pulse, and purple soul particles at their face, which only they see.
    - Each player is tagged once per projection, at most `max-tags` (3) times in all.
    - They're never told who did it: their message says "something unseen".
    - Trusted players can't be tagged, as with Astral Void.
  - **Hits on the body come to you** (`body-takes-hits`): attacks, arrows and explosions only, never a fall. One that would kill you ends the projection first and lands on you in your body.
  - **The end:** time up, sneak, or a lethal body hit puts you back at the body's exact spot and facing, in your old game mode, and the body goes.
- **Unbounded:**
  - **Entering:** right-click a player. You go into spectator with your camera inside them for `unbounded.seconds` (4). They hear a faint whisper (`unbounded-whisper`).
  - **Leaving:** sneak is the only early way out. Clicking someone else or the teleport menu does nothing.
  - **Coming out:** just behind them, facing their back (the nearest safe spot if that's in a wall or over lava), in your old game mode. If they die, log out or change worlds, it ends at once and you come out where they were.
  - **Kept as before:** the 30 s between uses, and leaving disables your own gem for 30 s. It still does nothing to the target.
- **Never left in spectator:**
  - **One path out:** every way out goes through one place that restores your game mode and spot exactly once. That covers time up, sneak, a body hit, the target leaving, logout, death, world change, someone else changing your game mode, plugin disable and server stop.
  - **The restore record:** a record in `astral-restore.yml` is written when you go out. A logout restores you on the spot and again when you rejoin, and a crash restores you when you rejoin. A record never restores anyone to spectator.
- **Astral Void:**
  - Right-click anywhere that isn't a player: the same mass gem disable as before.
  - It's now centred on you (it was centred on the creature you clicked).
  - It no longer says "on cooldown" in chat: right-clicking the air is common.
- **Phasing:** when you dodge, a ring of amethyst-purple and white dust and portal particles flashes at your waist, and you vanish for `phasing.vanish-ticks` (8) ticks.
  - **How:** invisibility, plus client-side equipment changes that hide your armour and held items on other players' screens only. The real ones are sent back afterwards, and your items are never touched.
  - Same dodge chances and Soul Healing.
- **New sounds** (`sounds.astra`): `daggers-summon` (amethyst resonate, soft), `projection-end`, `unbounded-enter`, `unbounded-exit`, `unbounded-whisper`, `tag-spook`, `phasing` (a quiet, high Enderman teleport). The sound test allows the amethyst resonate to be shared with the Auratus Aegis, since you asked for it.
- **Removed:**
  - the old orbiting daggers;
  - Unbounded on hit and its passenger ride;
  - the invisible flying projection, its "ghost hits" and its right-click return;
  - the Tier 2 Drift surge.

## Files
- **New:**
  - `AstraMath.java`: controls, fan, linger, leash;
  - `SpectatorSessions.java`: every end path;
  - `AstralSpectate.java`: Projection, Unbounded, body, tagging, safety;
  - `MannequinBody.java`: the Mannequin, isolated for servers without it;
  - `AstraTest.java`.
- **Changed:**
  - `GemListener.java`: the routing, daggers, Drift, Phasing, Void, HUD; the old Unbounded and Projection removed.
  - `GemType.java` and `GemManager.java`: lore and guide text, lore version 8.
  - `SoulboundGemsPlugin.java`: wiring, with the restore done first on disable.
  - `config.yml`: `astra.daggers`, `astra.projection`, `astra.unbounded`, `astra.phasing`, the new sounds, and the cooldown comment.
  - `AstraDaggerTest.java`: the new volley.
  - `GemSoundsTest.java`: the shared resonate.

## Tested
- Compiles against paper-api 1.21.11, and 144 unit tests pass. They cover:
  - **Control routing:** left, right on a player, right elsewhere, sneak.
  - **The linger timer:** 7.999 s vs 8 s, and a throw restarting it.
  - **The fan:** behind your shoulders, symmetric, turning with your yaw.
  - **The leash:** inside it is left alone; past 48 you're pulled to 47.5 along your path.
  - **Every end path,** for both kinds:
    - it restores the old game mode exactly once;
    - Projection always goes back to the body's spot and facing;
    - Unbounded comes out behind the target, or where they were if they're gone;
    - each path is wired to its event, plugin disable restores first, and a record never restores spectator.
  - **Drift and the config:** Drift has no Tier 2 branch, and all the config values are in.

## Not tested
- Nothing was run in game. Everything that needs a real server or client is unverified:
  - how the Mannequin and the zombie body look;
  - spectator behaviour (the possess click being cancelled and turned into a tag, camera lock-in, portals, the teleport menu);
  - the daggers' glide and fade;
  - Phasing's hidden equipment;
  - the restore after a real logout or crash.

## In-game test plan
1. **Drift** at Tier 1 and Tier 2: both give the ghost horse.
2. **Daggers:** left-click and 5 fan out behind you, one throws per click. Wait 8 s with some left: they fade and the cooldown starts. Swap off the gem mid-volley: they go and the cooldown starts.
3. **Projection:** sneak + right-click.
   - You're in spectator, and your body stays behind with your skin and armour.
   - Fly past 48 blocks: you're pulled back. Hit the body: you take the damage. When it ends you snap back to the body.
   - Left-click a player: their gem locks for 6 s and they get the spook (sound, darkness pulse, particles). A 4th tag, or tagging the same player twice, does nothing.
4. **Unbounded:** right-click a player. You see through their eyes for 4 s, then pop out behind them. Sneak to leave early.
5. **Void:** right-click the air: Astral Void as before, around you.
6. **Phasing:** take hits until you dodge: a purple ring, and you vanish (armour and items too) for a moment.
7. **Safety:** log out mid-projection and mid-Unbounded, then rejoin: you're back in survival at the right spot. Also try `/stop` mid-projection, and `/kill` on the body.

# Next batch: pedestal follow-ups, the Spore fountain, the Tier 2 bar, the fireball, droppable mythics and the Prophet

## What I found first
- **Pedestal:**
  - The Q release and the "gems can't be dropped" rule already checked `PedestalDrop.owns` (through `Finale.claimsDrop`).
  - The one-time id did stay on a gem that wasn't placed, but only in these cases: the finale ended (or was stopped) before the next tick, it couldn't be taken back, or the player logged off that tick. Too far and spammed Q never stamp it. Ending the finale cleared the waiting drops before their tick, so that case always left the id.
- **Heretic 1–3 were already done** in the last batch: no `SWEEP_ATTACK` anywhere, contact slams with an instant bounce, and 1.9 / 11 / 4 plus `bounce-launch-y`. BloodlinkBounceTest covers them. Nothing changed there.
- **Spore today:** a burst of crimson spores and dust when it spawns, then a thin dust layer every 4 ticks.
- **Action bar:**
  - The config key is `actionbar.icons` (not `hud.icons`).
  - Tier 2 showed left, right, then the ability, and the ability always used the Tier 1 crystal.
  - Flux showed all four entries at every tier.
  - The bar is redrawn every 2 ticks from the gem's tier, so an upgrade switches it at once.
- **Fireball: not done before.** Nothing in the plugin resized it. It's a vanilla small fireball the whole flight (it only looks smaller as it flies away), and the charge only changed its explosion, so it had no charged size to keep.
- **Mythics:**
  - `GemListener.onDrop` refused every gem drop, and `onChestStore` kept gems out of 7 container types.
  - Nothing protected a mythic on the ground (despawn, lava, cactus, void, hoppers, mobs).
  - Nothing stops a player picking one up.
  - F hauled a hooked creature and otherwise was the normal swap, so there's no clash.

## What changed
### Part 1: pedestal drop
- **A gem that goes back keeps no id.** Whenever a stamped gem isn't placed (the finale ended or was stopped, it couldn't be taken back), the id comes off wherever it is: any slot, the cursor, an open inventory or the ground.
- **A player who logged off that tick** has it removed when they join. During the drop phase, any stray id (the gem changed hands that tick, say) is swept off every second.
- **Ending the finale no longer forgets the waiting drops,** so each one still settles.

### Part 2: the Spore blood fountain (visual only; the field, bleed and timings are unchanged)
- **The column:** dark blood red dust (#7A0010, #B0101C, sizes 1.4–2.0) rises from the ground at the centre to `pillar-height` (18, kept within 15–20). Dust doesn't move by itself, so it's drawn a little higher each tick; that makes it flow upward and read as one solid column.
- **A heartbeat every `pulse-seconds`:** for 4 ticks the column surges brighter (#D01A28), thicker and with more particles. `sounds.heretic.spore-pulse` plays (Warden heartbeat, 0.6, 0.8).
- **The canopy:** rings out to `canopy-radius` (5) that arc up from the column and fall away, with a sine ripple rolling outward.
- **Blood rain** across the field: falling redstone-block dust and a few small dark drops. Half start at the canopy, and the rest are already on the way down, so the whole height rains.
- **Under a ceiling,** the column stops just under it and the canopy spreads there, rippling downward.
- **Limits:** at most `particles-per-tick` (100) per field, sent to players within 64 blocks. Nothing is drawn after the tick the field ends.
- **Config:** `fountain: false` brings back the old particles.

### Part 3: the normal gem bar
- **Tier 2 order:** left-click power, the ability, then right-click power (Fire: fireball, crisp, campfire). Every entry is built with its own icon and timer before it's placed, so timers, Ready! and … stay on their icon.
- **Tier 1** shows the ability only. That now includes Flux, which used to show everything at Tier 1. Tier 2 Flux keeps beam, burst, watts, overdrive.
- **Tier 2 crystals:** new `actionbar.icons.<GEM>.ability-tier2` with the pack's Tier 2 crystals. A config without it uses those glyphs.

### Part 4: the fireball
- **The model:** a fire charge sized by the charge it's fired with (`fire.fireball.model`, 0.75 at the weakest to 1.5 full). It's set once at launch and is the same size for the whole flight.
- **The vanilla fireball** is hidden under it so there aren't two, and a little smoke follows it.
- **Unchanged:** damage, speed, range, explosion and cooldown.
- **Config:** `model.enabled: false` brings back the plain fireball.

### Part 5: Auratus and Heretic aren't soulbound (Relay and the Revenant mace unchanged)
- **Dropping:** Q drops them and anyone can pick them up. They still drop on death.
- **On the ground** they never despawn, glow, and can't be destroyed. Lava, fire, cactus and the void send them back to whoever last had them (into their inventory), or to the main world's spawn if that player is offline, dead or full. Explosions just miss.
- **Hoppers and mobs** can't take them.
- **The finale pedestal drop works as before.** During the finale the two gems only go onto their pedestals.
- **The Auratus chain release moved to F:** F while a chain is out and nothing is hooked (a block, nothing yet, or flying to the hook) lets go. F with a creature hooked still hauls. Q drops the gem, and a chain that's out goes with it.
- **The Prophet:**
  - **When he acts:** one tick after a player puts Auratus or Heretic into any container, it's pulled back out to them (at their feet if they're full) with a short particle trail. This covers chests, ender chests, shulkers, barrels, hoppers, droppers, dispensers, crafters, furnaces, bundles (in a container or in your own inventory), item frames, armor stands, allays, decorated pots, and chest carts, boats and animals.
  - **Each time:** the screen dims (`dim`), the bell rings (`sounds.prophet.refuse`, only for you), and he says the next line in chat after the pack's eye glyph.
  - **The 9th line ("Fine.")** lets it stay. The 10th pulls it out anyway and makes you glow for 30 s. Then the count starts again at 1.
  - **The count is saved per player** in `prophet.yml`. If your last line was more than 7 days ago, the next try gets "We have done this before." and then the lines carry on.
  - **At most one line every 2 s.** Tries in between are still pulled out but don't count, so the lines always come in order.
  - **Only gems that are newly inside something count,** so a gem he let stay isn't pulled out by an unrelated click.
  - **Not counted:** a hopper or mob taking a gem off the ground (it isn't a player putting it in); that's just blocked.
- **Lore** updated to match the controls: Auratus "swap hands ... (or lets go)", and the Heretic's saws and Bloodlinking were the wrong way round.

### Files
- **Changed:**
  - `Finale.java`: id removal, the stray-id sweep, the join cleanup.
  - `PedestalDrop.java`: settle removes the id; waiting drops survive the finale ending.
  - `HudStatus.java`: bar order and crystal choice.
  - `GemListener.java`:
    - the bar order, the Tier 2 crystal and Flux Tier 1;
    - Auratus and Heretic out of the drop and chest rules;
    - the fireball model.
  - `MythicListener.java`: starts the Spore fountain.
  - `AuratusGem.java`: the Q release removed, F lets go, a drop puts the chain away.
  - `GemType.java`: lore.
  - `SoulboundGemsPlugin.java`: wires the new listeners.
  - `config.yml`:
    - `actionbar.icons.*.ability-tier2`;
    - `mythics.heretic.spore.visuals`;
    - `fire.fireball.model`;
    - `prophet:`;
    - `sounds.heretic.spore-pulse` and `sounds.prophet.refuse`;
    - comments.
  - Docs: AURATUS.md, SOUNDS.md.
- **New:** `LooseMythics.java` (the ground rules), `Prophet.java`, `ProphetMath.java`, `SporeFountain.java`, `FireballLook.java`.
- **Tests:**
  - new: TierTwoBarTest, ProphetTest, SporeFountainTest, FireballLookTest;
  - updated: FinaleDropTest (the id removal, droppable mythics) and GemSoundsTest (the Prophet isn't a gem family).

### Tested
- Compiles against paper-api 1.21.11, and 136 unit tests pass. They cover:
  - **Pedestal ids:** removed when the finale ends, when spammed, and when the gem is out of reach; never stamped when too far.
  - **Drops:** every listener order, with the new rules.
  - **Bloodlinking** (from before): a hit bounces at once, a miss keeps the old rule, max-slams respected.
  - **The bar:** the Tier 2 order, timers staying on their icon, and the crystal choice for all 8 gems, including a config without ability-tier2.
  - **The Prophet:** 10 lines in order, keep on 9, glow on 10, round again, the 2-second limit, the 7-day welcome-back, and the dialogue in the config.
  - **The fountain:** height kept in 15–20, the ceiling cap, about 1 pulse a second, never over the particle budget, and the ripple rolling outward.
  - **The fireball:** size from the charge, set once.

### Not tested
- Nothing was run in game. These depend on the real server and client: the particles and how the fountain looks, the Darkness dim, the hidden fireball and its model, the item frame, armor stand, allay and pot paths, and the lava, cactus and void rescues.
- **Known limit:** a gem the Prophet let stay in a container is invisible to `/capture start`'s "the reward already exists" check (it looks at players and the ground).

### In-game test plan
1. **Finale:**
   - drop Auratus and Heretic at their pedestals: each ends up only on the pedestal;
   - Q at the pedestal doesn't release a chain (a chain that was out is put away once the gem is on the pedestal, since you no longer hold it);
   - walk away and drop: you're told to bring it to its pedestal, and the gem stays with you with no id (`/data get entity @s Inventory` shows no `finale_drop`).
2. **Saws:** throw Heretic saws: no sweep particles.
3. **Bloodlinking into a group of zombies:** you bounce straight back up the moment you hit them, up to 3 slams, and take no fall damage at the end.
4. **Bloodlinking into a zombie in mid-air:** it slams on contact.
5. **Spore:**
   - an 18-block pillar pulsing with a heartbeat, a rippling top, and blood rain over the field;
   - in a cave it stops at the ceiling;
   - everything stops when the field ends.
6. **The bar:** a Tier 2 Fire gem shows fireball, the Tier 2 crystal, campfire. Upgrade a Tier 1 gem: the bar switches.
7. **Fireball:** fire a full-charge fireball: same size the whole flight, bigger than a weak one.
8. **Dropping:**
   - drop Auratus and hand it to another player;
   - leave one on the ground for 10 minutes: it's still there and glowing;
   - throw one in lava or the void: it comes back;
   - with a chain out and nothing hooked, F releases it; with a creature hooked, F hauls.
9. **The Prophet:**
   - put Auratus in a chest 10 times, 2 s or more apart: each line appears in order, the 9th lets it stay, the 10th pulls it out and makes you glow;
   - try a shulker, a hopper and an item frame too;
   - spam-click it in: it's pulled out but the lines don't skip.

# Finale: dropping a mythic on its pedestal no longer duplicates it

## What I found
- **The cause:** a cancelled drop is given back to the player when the event ends. `Finale.onDrop` (normal priority) didn't check whether the drop was cancelled. It removed the dropped item and placed the gem, and the server then gave the gem back. With the default `protection.prevent-drop: true`, `GemListener.onDrop` (also normal priority) cancels every gem drop. So **every** pedestal drop duplicated, whichever of the two ran first.
- **The Q release had its own bug:** `AuratusGem.onRelease` checked that you were holding the Auratus, but Q takes the item out of your hand before the drop event fires. Q with the Auratus in your main hand never released the chain; it only worked with the Auratus in your off hand.
- **The timeout fallback** ("The Signal" pulling the gems) was already safe: it removes the gem first and only then places it. It could still run while a drop was being handled, so it now skips that gem.
- **Gems have no unique id** (only type, tier, energy and kind), so the fix stamps a one-time id onto the dropped gem.

## What changed
- **A pedestal drop is the finale's alone.** A merge gem dropped near its pedestal before it's placed: the Auratus Q release and the "gems can't be dropped" rule both step aside (`Finale.claimsDrop`).
- **The finale handles it at HIGHEST priority, cancelled or not:**
  1. It always cancels the drop, so the server gives the gem back however the other listeners acted.
  2. It stamps that gem with a one-time id.
  3. On the next tick it removes exactly the stack carrying that id, from any inventory slot (hotbar, storage, armour, off hand), the cursor, an open inventory or the ground.
  4. Only then does it put the gem on the pedestal. If it can't find the stamped gem, it doesn't place it.
- **The one exception: a full inventory.** If you drop from the cursor or the inventory screen with no free slot, the server has nowhere to give a cancelled drop back and deletes it. In that case (and only if the stamped gem is found nowhere), it's placed, so it isn't lost.
- **Spamming Q:** while a drop is being handled, more drops of that gem are just cancelled. A gem can't be placed twice (`place` refuses a second time).
- **A chain that's out when the Auratus goes on the pedestal** is put away, as Q would.
- **The Q release works from the main hand** again: the Auratus being dropped counts as held. Outside the finale, Q with a chain out still releases it, and the gem still can't be dropped.
- **Files:** Finale.java, AuratusGem.java, GemListener.java, new PedestalDrop.java, new FinaleDropTest.java.
- **Tested:** compiles against paper-api 1.21.11. 118 unit tests pass, 12 of them new (FinaleDropTest). They run a copy of Paper's drop flow with the real PedestalDrop logic:
  - in all 24 orders of the four drop listeners, with and without another plugin cancelling first or un-cancelling afterwards;
  - Auratus and Heretic, the off hand, any slot, a full inventory, spammed Q, too far from the pedestal, outside the finale, and the finale ending before the next tick.
- **Not tested in game.**

# Bloodlinking: the dive is one strong push the way you look

This replaces the steerable dive from the previous jar.

- **One push, no steering:** when the dive starts, your velocity is set once along your yaw and pitch. After that, gravity and drag take over, so turning mid-air does nothing.
- **Stronger:** `dive-speed` 1.3 → 2.0. It's in `/mythicconfig` as "Bloodlink Dive Push".
- **It always comes down:** if you look less than about 20° down (level or up), your yaw is kept and the push tilts 20° down (`dive-min-down: 0.35`). Straight up pushes straight down.
- **Before, it pushed toward the block you were looking at** (the same direction, unless you looked at the sky). Now it always uses your look direction.
- **It lands a little short of your crosshair:** one push can't fight air drag the whole way. From a full launch (about 17 blocks up) looking 45° down, the crosshair is about 17 blocks out. You land about 10 blocks out at 2.0, and about 7.5 at the old 1.3. Raise `dive-speed` for more reach.
- **Your server's config:** a `dive-speed` still on 1.3 becomes 2.0 once, at the next start. The `dive-follows-look` key from the previous jar is removed.
- **Unchanged:** contact slams, bounces (each bounce's dive is the same push), damage, radius, max slams, the 40-tick limit and no fall damage.
- **Files:** MythicListener.java (beginBloodlinkDive; steering removed; tuner entry), SoulboundGemsPlugin.java (balance version 4), config.yml, BloodlinkBounceTest.java (theDiveIsOnePushNotSteered, the dive-speed default), and HereticMath.java (diveDirection, from the previous change).
- **Tested:** compiles, 106 unit tests pass. **Not tested in game.**

# Heretic: no saw sweep particles; Bloodlinking slams on contact and bounces at once

## What I found first
- **The sweep particles** didn't come from the throw (that's only a sound). They came from saws in flight: when a saw hit an entity, and when it cut a cobweb.
- **Bloodlinking:**
  - **The sequence:** launch (1.35), dive toward the block you look at 14 ticks later, then wait to touch the ground (up to 40 ticks) and slam there.
  - **A bounce:** set 0.95 upward and dived again 8 ticks later.
  - **Only players were hit.** Mobs took nothing, so the zombie test would have shown nothing.
  - **The rule:** a slam bounced if any player had been linked so far and slams were left.
  - **Fall damage** wasn't blocked.
- **Controls:** main-hand right-click is Bloodlinking, and left-click into the air (or off-hand right-click) throws saws. The Heretic's GemType description, and the simulator, had them the other way round. The simulator is fixed.

## What changed
- **Bloodsaws:** no more `SWEEP_ATTACK` particles, on hits or cobwebs. Every other saw visual and sound is unchanged, and so are Spore and the passives.
- **Bloodlinking:**
  - **The slam on contact:** the tick your hitbox newly overlaps a living entity's, rising or diving, the slam happens right there, centred on where you touched. The space you moved through that tick counts, so a fast dive can't skip a body.
    - Someone you're already overlapping when a flight starts doesn't count until you've parted, so a bounce doesn't slam the same body again at once.
    - Otherwise it still slams on landing (or after 40 ticks).
  - **The slam** hits every living entity in the radius, players and mobs, armour pierced (×2 on bleeding targets through Hemorrhage, as before). Players are bloodlinked up to `max-victims`, as before.
  - **Hit anyone:** you're launched straight back up that same tick (`bounce-launch-y`), then dive again after 8 ticks, as bounces did.
  - **Hit nobody:** the old rule (bounce only if someone is already linked).
  - **Slam count:** every slam counts toward `max-slams`.
  - **Fall damage:** none for the holder during Bloodlinking or for 2 s after it ends.
- **Stronger** (`mythics.heretic.bloodlinking`, with comments):
  - `launch-y` 1.35 → 1.9, `damage` 9 → 11, `max-victims` 2 → 4;
  - new `bounce-launch-y` (1.9);
  - `cooldown-seconds` 100, `radius` 4 and `max-slams` 3 are unchanged.
  - Bounce launch is also in `/mythicconfig`.
  - **Your server's config:** values still on the old defaults (1.35, 9, 2) are moved to the new ones once, at the next start. Anything you changed by hand is left alone, and the console lists what changed.

## Files changed
- `MythicListener.java`: the sweep particles removed; Bloodlinking's flight (contact check, slam at the contact point, instant bounce, end, no fall damage) and cleanup on quit; the bounce launch in the tuner.
- `HereticMath.java` (new): the bounce rule, the swept hitbox and the contact point, unit-tested.
- `SoulboundGemsPlugin.java`: the one-time balance update for the new defaults.
- `config.yml`: the new defaults and `bounce-launch-y`, with comments.
- `BloodlinkBounceTest.java` (new), `BalanceConfigTest.java` (Bloodlinking damage now 11), `CHANGELOG.md`.
- The simulator: the Heretic's buttons swapped to match the plugin, plus the new Bloodlinking.

## Tested and not tested
- **Tested:** it compiles against paper-api 1.21.11, and all 104 unit tests pass (6 new):
  - a hit bounces at once;
  - a miss keeps the old rule;
  - `max-slams` is respected;
  - a dive that passes through a body counts as a touch, centred inside it;
  - the new defaults;
  - no sweep particles left in the Heretic code.
- **Not tested:** nothing was seen in game.

### In-game test plan
1. Throw saws: no sweep particles.
2. Bloodlinking into a group of zombies: you bounce straight back up the moment you hit them, up to 3 slams.
3. Bloodlinking straight into a zombie in mid-air: it slams on contact without reaching the ground.
4. Bloodlinking onto empty ground: it works as before.
5. No fall damage at the end.

# Auratus hook drawn the right way round

- **The cause:** item displays draw their model turned 180° about Y (vanilla's item display renderer does it). The plain chain strands are symmetric, so it never showed on them. The hook (chain_end, custom model data 12349) has its claw at one end, so it was drawn backwards.
- **Why the earlier fix didn't take:** `drawChain` built its own copy of the hook's pose instead of using the shared one.
- **The fix:** one `hookPose()` now turns the hook display 180° about its own Y (`HOOK_TURN`, the transformation's right rotation), cancelling the renderer's turn. The claw sits on the target and the hook's own links trail back toward the hand.
  - `drawChain`, the flight out and the reel-in all use it. The reel-in keeps the hook's rotation as it flies back.
  - The strands aren't turned; the hook and the first strand still share a link exactly, so the chain joins in step.
- **Your pack:** this draws the model exactly as it was built in Blockbench, so the claw faces' original rotations are the right ones. Undo the texture flip: up/down back to 180, east/west back to 270.
- **Test:** `HookOrientationTest` works out positions the way the client draws an item display, its 180° turn included. It checks:
  - the claw's point is on the target and the hook's links run back toward the hand, in 5 directions;
  - without the turn the claw would point back;
  - the hook and the first strand share a link exactly;
  - the flight's travel offset doesn't change the facing.
- **Files changed:** `AuratusGem.java` (`HOOK_TURN`, `chainRotation`, `chainLift`, `hookPose`, `strandPose`, the layout and `drawChain` all on the shared poses), `HookOrientationTest.java` (new), `CHANGELOG.md`.
- **Tested:** it compiles against paper-api 1.21.11, and all 98 unit tests pass. **Not tested:** nothing was seen in game.

# New brown haze frames for the finale overlay

- **The new frames:** the five frames you sent are now the brown (`gold`) style's camera-overlay frames, `gold_0..4`, played in the order sent. Frames 0 and 2 are the same image, so the loop runs A, B, A, C, D.
- **Fades:** `gold_fade_1..4` were remade from the new first frame (20/40/60/80%).
- **Frame counts per style:** new `finale.overlay.frame-count` (`{gold: 5, red: 6}`), so a style can have any number of frames. The red frames and the Turmoil's red haze are unchanged.
- **`gold_5.png`** is now a copy of the new first frame. It's only kept so the old E105 font glyph still has a texture.
- **The pack:** `Relay-Temporal-Pack.zip` rebuilt (93 files).
- **Files changed:**
  - `Finale.java` (frame count per style), `Turmoil.java` (red frame count from the same setting);
  - `config.yml`, `CameraOverlayTest.java` (checks every frame the setting asks for exists in the pack);
  - the pack's textures and README, and `CHANGELOG.md`.
- **Tested:** it compiles against paper-api 1.21.11, and all 94 unit tests pass. **Not tested:** nothing was seen in game.

# Finale and Turmoil overlays: camera overlays instead of titles

- **Why they were invisible:** the haze was a title glyph (E100-E105 / E110-E115, font height 288). Titles are drawn at the GUI scale ×4, so the image came out 2-3× larger than the screen, and the haze, which is only at the image's edges, was off-screen. A title's size can't suit every GUI scale.
- **Now a camera overlay**, the way a carved pumpkin's blur is drawn:
  - **The fake helmet:** each player is sent a fake helmet only they see (`sendEquipmentChange` for their own head). It's paper with an equippable HEAD component, `camera_overlay` set to the pack's `blissgems:overlay/gold_0..5` (or `red_0..5`), and no `asset_id`, so no helmet model is drawn, even in third person.
  - **The real helmet is never touched.** It's sent back on stop, end, death, respawn, world change and plugin disable; logging out needs nothing.
  - **If the real helmet changes** during the overlay (put on, taken off, damaged), the overlay goes back on the next tick.
  - **Camera overlays fill the screen at any GUI scale.** They show in first person only, as vanilla does.
- **Animation:** the next frame's helmet every `overlay.frame-ticks`. Frames pause during the brown flash, as before.
- **Fades:** camera overlays have no alpha setting, so a fade steps through fainter frames. The pack now has `gold_fade_1..4` and `red_fade_1..4` (20/40/60/80% of frame 0, made by `tools/pack/overlay_fades.py`).
  - It fades in over `fade-in-ticks` and out over `fade-out-ticks` (the sky resets at once; only the overlay fades).
  - The Revenant's red pulse fades out red.
  - New `finale.overlay.fade-steps` (4) is the number of fade frames: 0 means no fade, for an older pack without them.
- **Turmoil's red haze** (`turmoil.redsky.overlay`) uses the same camera overlay with the red frames.
- **Unchanged:**
  - `overlay.enabled`, `overlay.style`, `frame-ticks`, and the per-player overlay toggle (`/turmoil overlay`), which now gives that player their real helmet back at once;
  - the brown flash, still a title, which works.

## Files changed
- `CameraOverlay.java` (new): the fake-helmet overlay for one player at a time. It handles show, clear and clear-all, the real helmet's return on death, respawn and world change, re-showing after a real helmet change, and forgetting on logout.
- `Finale.java`: the sky's overlay as camera-overlay frames, the stepped fade-in, the fade-out task after the sky stops, and cleanup on shutdown.
- `FinaleMath.java`: `fadeInLevel()` and `fadeOutLevel()`.
- `Turmoil.java`: the red haze as a camera overlay, cleared on stop and on the per-player toggle; unused title imports removed.
- `SoulboundGemsPlugin.java`: creates and registers the overlay, and gives everyone their real helmet back on disable.
- `config.yml`: `finale.overlay.fade-steps` (4), plus comments.
- `resource-pack/overlay`: 8 fade textures and a README note. `Relay-Temporal-Pack.zip` rebuilt from it (93 files).
- `tools/pack/overlay_fades.py` (new), `CameraOverlayTest.java` (new), `CHANGELOG.md`.

## Tested and not tested
- **Tested:** it compiles against paper-api 1.21.11, and all 94 unit tests pass (3 new):
  - the fade timing;
  - every overlay texture the plugin can ask for exists in the pack (a missing one would paint the screen magenta);
  - neither Finale nor Turmoil draws the overlay as a title any more.
- **Not tested:** nothing was seen in game. Things to check:
  - the haze at a few GUI scales;
  - the fades;
  - putting a helmet on and off mid-finale;
  - death and respawn during the finale;
  - `/turmoil overlay` off and on.

# Auratus: let go of the chain, the chain flies out and reels in; mythic HUD numbers

## What I found first
- **The chain:** it was instant. `aim()` picked the target, a charge was spent, and `hook()` landed the hook the same tick, with damage, sounds and the tether. A throw that found nothing already cost no charge.
- **The mythic HUD:** it already showed seconds while a single ability recharged. Abilities with charges (Auratus chains, Heretic saws, Relay Rewind) only said "Ready!" while any charge was left: no count, and no timer for the one recharging.
- **The fireball:** nothing in the plugin changes its size. It's vanilla's small (blaze) fireball, which the game always draws at one fixed size. No display entity, scale, per-tick update or resource-pack model touches it, and its charge only sets the explosion power. **Not changed:** what looks like shrinking is most likely perspective, since it leaves from your eyes and races away.

## What changed
- **Letting go (Q, the drop key, while a chain is out):**
  - **Why Q:** dropping the Auratus is already blocked (`protection.prevent-drop`), and every other button is taken: clicks, sneak-clicks and F.
  - **Before it bites anything** (still flying, or what it was flying at died or left), the charge comes back (`mythics.auratus.release.refund-before-hit`).
  - **After it bit a player, mob, block or the Echo Anchor,** the charge is spent as normal.
  - **While you're flying to the hook,** you let go and keep your momentum.
  - **Off-hand edge case:** Q only fires when the main hand holds something, so a player with the Auratus in the off hand and an empty main hand can't release.
- **The chain flies out** (`visuals.chain-travel`, `chain-travel-ticks` 5):
  - The hook leaves your hand and flies to its target, pointing at it the whole way, with the links appearing behind it as it passes.
  - The bite (damage, Angels Grasp, the clink, the hit particles) happens when it arrives; the throw sound plays when you fire.
  - **A moving target:** the hook follows it and still lands on it. The target and range are unchanged (`aim()` still chooses).
  - **Buttons pressed mid-flight:** right-click (go there) and F (haul) are queued for the landing, so they still mean what they did instead of casting the Aegis.
  - **Throwing again or slamming** while one is flying refunds the one that hit nothing.
- **The chain reels in** (`visuals.chain-reel-in`, `chain-reel-ticks` 4): when you let go, or when the hook slides out after 6 s, the hook flies back to your hand and each link disappears as it passes. Snapping on a wall is still instant.
- **How it's drawn:** by display interpolation, recorded like any other entity data, so it plays back smoothly in Replay Mod and Flashback.
  - **The hook:** its translation is set once to the landing spot, with a duration. It's set again only if the target moves.
  - **The links:** spawned once each where they'll lie, and never moved during the flight.
  - **The reel-in:** the hook's way back is one move, set once.
- **Going to the hook** now keeps the same chain on screen while you fly, instead of clearing and respawning it.
- **Mythic HUD numbers** (`mythics.hud.show-numbers`, true):
  - **Abilities with charges** show what's left and the seconds until the next one: `Ready! 1/2 6s`, or `6s 0/2` when none are left. That's the Auratus chains (also `… 1/2` while a hook is out), the Heretic's saws and Relay's Rewind.
  - **Single cooldowns** keep showing their seconds.
  - **Relay** keeps all three of its entries, each with its own timer.
  - **Off:** icons only, dimmed until ready.
  - **Style:** colours and layout unchanged.
- **Cleanup:** every flying or reeling model goes on release, logout, death, world change and plugin disable.
- **Unchanged:** damage and every cooldown length.

## Files changed
- `AuratusGem.java`:
  - the flight, landing, release (Q), reel-in and cleanup;
  - right-click and F queued in flight;
  - the shared chain layout (`layout()`);
  - fly-to-hook keeps the chain;
  - the HUD numbers.
- `Charges.java`: `refundLatest()` and `nextRecharge()`.
- `HudStatus.java`: number-aware `entry()` and `charges()`.
- `AuratusMath.java`: `hookPassed()` (when a link appears) and `passTick()` (when a link goes on reel-in).
- `MythicListener.java`, `RelayGem.java`: the Heretic and Relay HUD use the numbers setting.
- `config.yml`: `mythics.hud.show-numbers`, `mythics.auratus.release.refund-before-hit`, and four `mythics.auratus.visuals.chain-*` keys.
- `AURATUS.md`, `CHANGELOG.md`, `ChainFlightTest.java` (new).

## Tested and not tested
- **Tested:** it compiles against paper-api 1.21.11, and all 91 unit tests pass (6 new): the refund, next-recharge timing, links appearing from the hand outward, link removal timing, HUD formats with numbers on and off, and the settings.
- **Not tested:** nothing was seen in game or in a recording.
  - **To check:** the flight and reel-in look, the hand-off from the flying hook to the attached chain, and Replay Mod and Flashback playback.

# Divinity void world: clearer ownership

- **Why it was refused:** on a test server the void world folder existed, but `plugins/SoulboundGems/temporal-world-soulbound_temporal_void.marker` didn't (the plugin folder was reset or not copied). The plugin rightly refused to adopt an unmarked world, and Divinity stayed off.
- **A second marker:** the plugin now also writes one inside the world folder (`soulbound-temporal-divinity.owner`), so resetting the plugin folder no longer orphans the world. Either marker counts.
- **A clearer error:** when an unmarked folder is found, the error now says what to do. If it's the old void world, stop the server and delete the folder (it's recreated in moments); if it's a real world, set `mythics.relay.temporal.divinity.world` to another name.
- Compiles against paper-api 1.21.11. All unit tests pass. Not run on a server.

# Two crash fixes: the Divinity void world and progression checks

## Temporal Divinity froze the server (watchdog kill)
- **Cause:** the void world `soulbound_temporal_void` was created the first time anyone used Divinity, on the main thread. Its generator never said where spawn is, so the server generated chunk after empty chunk looking for somewhere to put it, then prepared the spawn area. It took 101 s, and the watchdog killed the server.
- **Fix:** the world is now created or loaded once, when the plugin starts. Divinity never creates or generates a world mid-game.
  - The world is made with `keepSpawnLoaded(TriState.FALSE)`, so no spawn area is kept loaded.
  - The void generator gives a fixed spawn point (`getFixedSpawnLocation`), so there's no search.
  - The spawn chunk radius game rule is set to 0 where the server still has it. Minecraft 1.21.9 removed spawn chunks and that rule, so on 1.21.11 there's nothing to set.
- **Arena chunks:** every arena's chunks (5 × 5 per session slot) are generated in the background at startup. A cast only loads them, holds them with plugin chunk tickets while the session runs, and releases them when it ends. Nothing else in that world is kept loaded.
- **If the world can't be prepared** (for example, a folder of that name not made by this plugin), the console says why and Divinity stays off until a restart. Before, it would have tried again mid-game.
- **Your server already has the world** from the crash; it's simply loaded at startup now. The console logs how long that took ("Temporal Divinity void world ... ready in N ms").

## Progression check crashed on empty slots
- **Cause:** `ProgressionManager.enforceProgression` built `List.of(inventory contents)`. Empty slots are null, and `List.of` throws a NullPointerException on null.
- **Fix:** it now collects only the filled slots (`present()`, which skips nulls).
- **Test:** `ProgressionInventoryTest` checks null slots are skipped. It also fails if any code builds a `List.of` from inventory contents again.

## Files changed
- `TemporalDomain.java`: `prepareWorld()` at construction (plugin enable), `VoidGenerator` with a fixed spawn, and `getSky()` no longer creates anything.
- `ProgressionManager.java`: `present()`, and the null-safe inventory walk.
- `ProgressionInventoryTest.java` (new), `CHANGELOG.md`.

## Tested and not tested
- **Tested:** it compiles against paper-api 1.21.11, and all 85 unit tests pass (2 new).
- **Not tested:** nothing was run on a server. Things to check in game:
  - the startup log line and its time;
  - the first Divinity cast (no freeze);
  - `/tps` during a cast;
  - joining with empty inventory slots while progression limits apply.

# Auratus firework bursts and the Flagpole under a ceiling

## What changed
- **One helper for every burst:** `burst(at, colour, fade)`, a large-ball firework detonated at once. It's still the plugin's only firework, and it's tagged so its damage is cancelled.
- **Gilded Slam:**
  - **The sphere:** it's now white, fading to a cold pale blue (#DDE6FF), at a random spot 1.5-3 blocks from the landing and 0.5-2.5 up. It moves to a new spot every slam, and to 1 block above the landing if the random spot is inside a block.
  - **The sparks:** 30 firework sparks (`visuals.slam-spark-count`). Each starts from its own random point within 0.8 × the slam radius, 0.2 above the ground, with its own direction. They're spread over the first 10 ticks, so they shoot up a few at a time and drift back down. Everyone nearby sees them.
- **The launch:** a gold sphere (#FFC846 to #FFF0B4) where the victim stood, chest height. Its own blast replaces the launch's blast sound; the sonic-boom layer still plays.
- **Flagpole:**
  - **The sphere:** a gold sphere on the victim as they're hoisted. It adds a firework blast to the chain and bell sound.
  - **Under a ceiling:** the hold no longer stops below a ceiling. It always aims for the full height (5), so in a 2-high tunnel the victim flies up into the ceiling and stays pinned there for the hold.
  - **Same movement as before:** gravity off and upward speed every tick, never a teleport. Fall distance resets every tick, and the normal release applies.
  - **Never stuck in a block:** a victim who is already inside a block when the hold starts is released at once, and so is one who ends up in a block mid-hold. `flagpole.ceiling-cap: true` brings back the old stop-below-the-ceiling behaviour.
- **Settings** (`mythics.auratus.visuals`, all true):
  - `slam-burst`, `slam-sparks`, `slam-spark-count` (30), `launch-burst`, `flagpole-burst`;
  - plus `flagpole.ceiling-cap` (false).
  - The old `slam.firework` switch is gone from the shipped config. If your server's config still has `slam.firework: false`, the slam sphere stays off.
  - The `/mythicconfig` Auratus page has no on/off switches (only numbers), so these aren't added there.
- **Unchanged:** damage, timing, cooldowns and controls.

## Files changed
- `AuratusGem.java`:
  - `slamFirework()` became `burst()`;
  - new `randomNear()`, `sparks()` and the stuck-in-a-block check;
  - the slam, launch and Flagpole bursts;
  - the Flagpole height change;
  - the spark task is cancelled on disable.
- `AuratusMath.java`: `randomOffset()`, the random spot's maths, unit-tested.
- `GemSounds.java`: `playLayer()`, so the launch can play only its sonic boom while the burst makes the blast.
- `config.yml`: `mythics.auratus.visuals` and `flagpole.ceiling-cap`; `slam.firework` removed.
- `AURATUS.md`, `SOUNDS.md`, `CHANGELOG.md`.
- `FireworkSafetyTest.java` (new):
  - fails if any code other than `burst()` spawns a firework, or if `burst()` stops tagging it;
  - checks the random spot stays in its ring, and the new settings.

## Tested and not tested
- **Tested:** it compiles against paper-api 1.21.11, and all 83 unit tests pass (3 new).
- **Not tested:** nothing was seen in game. Unchecked:
  - how the sparks look;
  - the bursts' placement;
  - the Flagpole in a tunnel;
  - Paper 26.2.

### In-game test plan
1. Gilded Slam on a group: a white sphere bursts near the landing, and about 30 sparks shoot up over half a second and drift down. Slam three times: they land differently each time, and the sphere is never inside a wall. Nobody takes damage.
2. The launch: the victim flies up and a gold sphere bursts where they stood.
3. Flagpole: a gold sphere bursts on the victim as they're hoisted.
4. Flagpole in a 2-high tunnel and a 3-high cave: the victim flies up and is pinned against the ceiling for the full hold, with no fall or suffocation damage when released.
5. Turn each `visuals` toggle off and reload: only that effect stops.
6. Stand near any burst with 1 heart left: no damage.

# Abilities hit harder: they pierce armour, and the weakest went up

Gem abilities barely scratched Protection IV diamond (a Bloodsaw did 0.2 hearts). Simply raising the numbers would have made them one-shot players in iron or no armour, so ability hits now **pierce armour points**, like magic. Protection and Resistance still reduce them, and shields don't block them. A hit now lands about the same on everyone, and Prot IV takes 64% off. The weakest ones also got bigger numbers.

| Ability | Before: hearts through Prot IV diamond | Now | Now: no armour or plain iron |
|---|---|---|---|
| Crisp (15 s) | 0.7 | 2.2 | 6 |
| Breezy Bash (60 s) | 1.2 | 3.2 | 9 |
| Dash (40 s), 3 hits | 1.4 | 4.9 | 13.5 |
| Kinetic Burst, full charge | 2.8 | 5.6 | 15.5 |
| Energy Beam, 60 watts | 2.5 | 5.1 | 14.2 |
| Bloodsaw (5 → **7**), bleeding ×2 | 0.2 / 0.5 | 1.3 / 2.5 | 3.5 / 7 |
| Bloodlinking slam (6 → **9**), ×3 | 0.3 each | 1.6 each | 4.5 each |
| Astra dagger (now **2.5 × 3 = 7.5**), ×5 a volley | 0.9 each | 1.35 each | 3.75 each |
| Blur clone hit (now **1 × 3 = 3**, at most once a second per clone) | 0.2 | 0.54 | 1.5 |

- **Unchanged:**
  - The Auratus and the Revenant: their hits still go through armour, because they were tuned with it.
  - The fireball's blast (still up to about 5 hearts through Prot IV diamond at full charge).
  - Melee and fall damage.
- **Settings:**
  - `ability-damage.pierce-armor` (true). Set it to false for the old behaviour.
  - `abilities.blur.clone-damage` (1.0).
  - `astra.dagger-hit-damage` (2.5). It replaces `astra.dagger-damage`, which was the arrow's base damage and is no longer used.
  - `mythics.heretic.bloodsaws.damage` (7) and `bloodlinking.damage` (9).
- **Your server's config:** on the next start, if the Heretic numbers are still the old defaults (5 and 6) they become 7 and 9, once. Numbers you changed are left alone, and the console says what changed.
- **How the hits work now:**
  - Dagger hits replace the arrow's own damage. They still disable the target's gem for 8 s and make them glow for 10 s, as the spectral arrow did.
  - Blur clones no longer deal vex damage of their own.
- **Bleeding does no damage by itself.** It only doubles the Heretic's damage (Hemorrhage).
- **Tests:** `BalanceConfigTest` checks the new keys and that the Auratus still doesn't pierce. 80 unit tests pass. Not seen in game.

# Astra Daggers fixed, and the Relay's description

- **The cooldown bug:** every left-click restarted the 90 s cooldown, so only one of the five hovering daggers could ever be fired. Now each left-click fires one (0.3 s apart), the cooldown starts after the fifth, and all five come back when it ends. Switching items doesn't refill a half-used volley. The old 3-second per-dagger respawn is gone (the volley replaces it).
- **They look like daggers now:**
  - The hovering daggers use the pack's Astra dagger model (`blissgems:custom/astra_dagger`, custom model data 12350) instead of the Spirit Dagger.
  - A fired dagger flies as that model, tip first along its path.
  - The arrow that does the flying and the hit is hidden from everyone.
  - When it hits a wall it sticks there for a second, then goes.
  - Like the chains, the hovering daggers no longer turn with the way you face.
- **The gem-disable on hit never worked:** the dagger arrow had no shooter, and the hit code only disables the target's gem (8 s) when the shooter is a player. It now has one.
- **No more free spectral arrows:** dagger arrows can't be picked up, and they're removed after landing.
- **Disabling the plugin** removes the hovering and flying dagger models.
- **`astra.dagger-damage` comment fixed:** it's the arrow's base damage. Minecraft multiplies arrow damage by speed, so 5 at speed 3 is about 15 (7.5 hearts) before armour, not 2.5 hearts. The damage itself is unchanged.
- **Relay description:** the `GemType` text said Rewind was right-click and Time Dilation left-click, and it still described the removed off-hand compass and Time Lock. It now matches the code:
  - Rewind is left-click and Time Dilate is right-click.
  - Temporal Divinity is sneak + right-click and Rift is sneak + left-click.
  - Tuned In needs a full bar.

  The Relay's item lore was already right.
- **Tests:** `AstraDaggerTest` fails if a left-click starts the dagger cooldown before the volley is spent, and checks that the flying dagger points along its flight. 78 unit tests pass. Not seen in game.

# Menu layout and capture points

## Menus
- **`/bliss menu`:**
  - The top and bottom rows are black glass, with a "Soulbound Gems" title at slot 4.
  - Tier 1 gems are on row 1 and Tier 2 gems on row 2, each split four and four by a label.
  - Mythics are at 38, 40 and 42 under a "Mythics" label.
  - The five actions are centred on the bottom row (slots 47-51, named constants the click handler uses too).
- **`/bliss config`:**
  - The hub has the same frame, with all eight gems on row 2, Heretic at 39 and Auratus at 41.
  - On each gem's page, the settings are centred on slot 22 for any count (`settingSlot()`, which the click handler uses too). Back stays at 49.
- **Labels** do nothing when clicked. `/mythicconfig` is unchanged.
- Your `MenuGUI.java` and `ConfigGUI.java` were exactly the repo's files plus `menu-layout.patch`, so they went in as sent. The only change: `settingSlot()` is package-visible, so it can be tested.

## Capture points (new, see CAPTURE.md)
- **Commands:** `/capture create|color|start|stop|list|info|remove|tp`, with `/fill`-style coordinates and tab completion everywhere. Points are saved in `capture-points.yml`. A capture running at a restart is stopped and reported, not resumed.
- **Rules:**
  - Alone on the point, you gain time. Untrusted players together contest it. Trusted players are one side and all gain.
  - Your time is kept when you leave or die.
  - Spectators, vanished players and the Revenant holder can't capture.
- **The win:** first to the hold time gets the mythic reward (refused at start if that mythic already exists, unless `force`), plus a title, a chat message and a burst.
- **HUD:**
  - A boss bar within 64 blocks, in the point's colour.
  - Your own time on the action bar, added to the end of the gem, mythic and Revenant HUDs when one is showing.
  - Sounds under `sounds.capture`.
- **Visuals:**
  - Flat coloured text displays tile the floor (at most 32) and pulse through interpolation.
  - Bands of light rise and fade from the edges (at most 24).
  - Optional coloured dust.
  - Everything is removed on stop, win, remove, chunk unload, plugin disable and server stop.
- **Rifts:** no anchoring in, travelling to, or opening from a running point.

## Files changed
- `MenuGUI.java`, `ConfigGUI.java`: the new layout (your files).
- `CaptureMath.java` (new): coordinates, the box, floor tiles, the hold timer, colours. No server needed, so it's unit-tested.
- `CaptureManager.java` (new): points, saving, the rules, HUD and visuals.
- `CaptureCommand.java` (new): `/capture` and its tab completion.
- `SoulboundGemsPlugin.java`: starts and stops capture points, and registers the command.
- `plugin.yml`: the `capture` command and the `soulbound.capture` permission (op).
- `RelayRift.java`: rifts are blocked in running capture points (in the existing blocked-spot check, plus the spot you cast from).
- `RevenantMace.java`: `isHolder()` is package-visible, so capture points can exclude the Revenant. The Revenant HUD shows your capture time.
- `GemListener.java`, `MythicListener.java`: the gem and mythic HUDs show your capture time at the end.
- `config.yml`: the `capture:` section and `sounds.capture` (step-on, contested, win).
- `GemSoundsTest.java`: `capture` is skipped like `other` in the shared-sound check (it isn't a gem).
- `SOUNDS.md`, `CAPTURE.md` (new), `CHANGELOG.md`.
- Tests (new): `MenuLayoutTest` (`settingSlot()` for 1 to 5 settings, including 3 and 4; no two buttons on one slot), `CaptureMathTest` (`/fill` coordinates absolute, `~`, `~5`, `~-3`; box normalising and the size limit; floor tiles; hold, contested and trusted timer logic; colours).

## Tested and not tested
- **Tested:** it compiles against paper-api 1.21.11, and all 76 unit tests pass (15 of them new).
- **Not tested:** nothing was run on a server or seen in game. Especially unchecked:
  - the text-display tile size and centring (the standard 1-space trick, scale 8 × 4 per block);
  - the interpolated pulse and the bands rising;
  - the boss bar;
  - tab completion with spaces;
  - Paper 26.2.

Use the test plan in CAPTURE.md.

# Trader: no mythics, and your config

- **A mythic can't be traded:** using a Trader while holding the Heretic, Auratus or Relay says "Mythic gems can't be traded." and the Trader isn't used up.
- **A Trader never makes a mythic:** the new gem comes from `GemType.tradePool`, which is every standard gem except the one you hold. Before, the pool was every gem type, mythics included.
- **TraderTest** checks the pool, and also reads GemListener's `case "trader"`. It fails if the mythic check goes, if the pool goes back to `GemType.values()`, or if the Trader would be used up before the check.
- **config.yml is your current one.** Compared with the old bundled copy:
  - Revenant `boss.max-health` is 60 (30 hearts). The code default and REVENANT.md now say 60 too.
  - The brown finale flash is on, holding 20 ticks and fading over 60.
  - Heretic `bloodsaw-hit` is the sweep sound.
  - Relay Rewind and Time Dilate fall back to one vanilla sound each, with no layer (SOUNDS.md updated).
  - Your comments are in (`blocked-areas` TODO, the overlay style note, the fade keys).
  - One exception: `chain.link-spacing` stays out, since the chain fix made it unused.
- 61 unit tests pass. Not played in game.

# Auratus chain drawn where it really is

- **It points the right way:** the chain pieces were spawned facing the way you faced, and a display model turns by its own facing before its pose. The chain was only right facing south (facing north it pointed backward). Every Auratus model now spawns facing nowhere. The same fix stands the Aegis shield square to you and keeps the Echo Anchor ring level; before, they turned with you as well.
- **The hook's point is on the real hook point:** the hook model was centred there, so its claw drew about 1.2 blocks past it. On a block hook the point now reaches the block's face.
- **It's on the line:** the chain model sits half a block below its centre; it's lifted back up.
- **It starts at your hand:** the hand holding the gem (main or off hand, left-handed players too), not your chest.
- **The pieces join end to end:** each piece is a strand of links about 3 blocks long. They were placed every block, three deep with the links out of step. Now each strand follows the last 7 links on, so the links carry on in step. The last one is pulled in whole links so the chain ends at your hand, not behind you. A short chain is just the hook, scaled to fit.
- **`chain.link-spacing` is gone** (spacing comes from the model now). A leftover line in your config is ignored. `link-scale` still sizes the links.
- **Tests:** `AuratusMathTest` checks the layout for every chain length from 0.5 to 45 blocks: the hook's point on the tip, the chain ending at the hand, no gaps, links in step, nothing on the hook's claw. 58 unit tests pass. Not seen in game.

# Relay sounds boosted to vanilla level

- `rewind.ogg` and `time_dilate.ogg` are peak-normalised to about -1 dB, where vanilla sounds sit, with a little headroom so nothing clips. It's a straight volume increase (Rewind +8 dB, Time Dilate +12.7 dB), so the sound itself is the same.
- Still mono Ogg Vorbis at 48 kHz, same length.
- Your untouched originals are in `tools/pack/source/sounds/original/`.
- Pack only; the plugin is unchanged.

# Relay: your Rewind and Time Dilate sounds

- **Your sound files are in the pack:** `rewind.ogg` and `time_dilate.ogg` are at `assets/blissgems/sounds/relay/` and registered in `sounds.json` as `relay.rewind` ("Time rewinds") and `relay.time_dilate` ("Time slows").
  - Both are mono Ogg Vorbis at 48 kHz, so they fade with distance like any other sound.
  - Rewind is 3.6 s and Time Dilate is 4.0 s. They're kept exactly as sent. Copies live in `tools/pack/source/sounds/` so the pack script rebuilds them.
- **The config now plays them:** `sounds.relay.rewind` and `sounds.relay.time-dilate` use `blissgems:relay.rewind` and `blissgems:relay.time_dilate`.
  - With `sounds.custom-enabled: false` they fall back to the spec's vanilla pairs (beacon deactivate and chorus fruit; beacon ambient and bell resonate).
  - Each pack sound plays on its own, with no extra vanilla layer.
- **Tests:** `GemSoundsTest` also checks the fallbacks, and that Relay uses its pack sounds. 57 unit tests pass. Not played in game.

# Heretic pedestal in red

- The Heretic's finale pedestal has red trim (the vanilla redstone block texture) instead of amethyst. Its floating label, guide beam and arrow text are red too. The old block pedestals (`finale.pedestal.custom-model: false`) use a redstone block.
- 56 unit tests pass. Not run in a game.

# Sound overhaul; finale pedestals on the ground, settable, and with custom models

## Sounds (your spec)

- **Every gem sound now comes from `config.yml`:** `sounds.<gem>.<ability>` with `event`, `volume`, `pitch`, `enabled`, and at most one `layer`.
  - 71 abilities, 99 sound parts in all. The full table is in SOUNDS.md.
  - `sounds.custom-enabled` and `sounds.volume` stay; `sounds.enabled-events` is gone.
  - Unknown sound names are listed in the console at startup.
- **Your table, as written:** Strength, Fire, Speed, Puff, Astra, Flux, Nullify, Wealth, Life, Heretic, Auratus, Relay and gem disable.
- **Removed everywhere:** Elder Guardian curse, Wither spawn (Astral Void and the heart pedestal), lightning thunder (Speedy Storm and Energy Beam), portal travel (Divinity) and the XP orb.
- **Speedy Storm** no longer strikes real lightning, which made world-wide thunder for every bolt. Its bolts are now jagged particle lines from a cloud puff to a spark burst, with a low storm cloud over the area, and the bolts make no thunder.
- **Gilded Slam** bursts a gold firework (large ball, #FFC846 fading to #FFF0B4). It's tagged so it never hurts anyone. It makes its own large-blast sound, so the configured layer is skipped while it's on (`mythics.auratus.slam.firework`).
- **Auratus** is down to one sound plus at most one layer for every moment. A chain hook used to play 5 sounds, the launch 4, Flagpole 3 and the parry 3.
- **Pack sounds replace instead of layering.** Put `blissgems:...` as an event (your `auratus.parry` included) and it plays instead of the vanilla one.
- **Sounds that didn't exist before:** Blur, Projection, the fireball's burn (repeating every 1.5 s while charging), Tuned In tag (on a newly tagged player) and Tuned In full.
- **My picks where your table had none:**

  | Ability | Sound |
  |---|---|
  | Bounty Hunter | ravager ambient |
  | Chad's 4th hit | mace smash |
  | Speed tier-2 click | copper bulb |
  | Astral Void cast | low amethyst hit |
  | Life Siphon | bone meal |
  | Flux ingot pickup | short conduit hum |
  | Rift menu | quiet bell |
  | Rift set anchor | respawn anchor set-spawn |
  | Heart pedestal | trial spawner ominous activate |
  | Auratus extras | chains and bells only |

- **Rewind and Time Dilate** use your fallback sounds until `rewind.ogg` and `time_dilate.ogg` arrive, because they weren't attached.
- **Left as they were:** the fireball explosion's own boom, the Revenant, and non-gem sounds (items, menus, the finale).

## Finale

- **Pedestals stand on the ground.** They were built at the spawn point's height 6 blocks either side, so they floated wherever the ground was lower. Now each one drops to the ground below its spot, or climbs out if the spot is inside a hill.
- **`/turmoil pedestal 1` and `/turmoil pedestal 2`** set where the Auratus and Heretic pedestals stand: wherever you're standing, on the ground. `/turmoil pedestal` shows both, and `/turmoil pedestal clear` goes back to automatic. The spots are saved in `turmoil.yml` with the finale center.
- **The gems orbit, merge and form the Relay between the two pedestals,** wherever they are, easing up out of their cradles.
- **Custom models:**
  - **Pedestals:** blackstone with gold (Auratus) or red (Heretic) trim and a four-prong cradle the gem floats over. They're built from vanilla block textures. `finale.pedestal.custom-model: false` brings back the old stacked blocks for players without the pack.
  - **Clock seal:** a golden clock face, 7 blocks across, on the ground under the merge. It grows in as the gems lift, spins faster as they close in, kicks outward when they collide, and bursts into dust when the Relay forms (`finale.seal`).

## Files

- **New:**
  - `GemSounds.java` and `GemSoundsTest.java`
  - `FinaleMath.java` and `FinaleMathTest.java`
  - `SOUNDS.md`
  - pack models `finale_pedestal_auratus`, `finale_pedestal_heretic`, `finale_seal` (plus the seal texture)
- **Removed:** `Sfx.java`, replaced by `GemSounds`.
- **Changed:**
  - `GemListener` (standard gems, Storm bolts)
  - `MythicListener` (Heretic)
  - `AuratusGem` (sounds, slam firework)
  - `RelayGem`, `RelayRift`, `TemporalFlow`, `TemporalDomain` (Relay)
  - `Pedestal` (heart pedestal)
  - `SoulboundGemsPlugin` (startup sound check)
  - `Finale`, `TurmoilCommand`, `plugin.yml` (pedestals, seal, command)
  - `config.yml` (the sounds section, `finale.pedestal.custom-model`, `finale.seal`)
  - `tools/pack/relay_pack_assets.py` (the models)

## Tested / not tested

- **Tested here:**
  - It compiles against Paper 1.21.11, and 56 unit tests pass (9 new).
  - **Sound rules (GemSoundsTest):** every configured sound name exists in 1.21.11, pitches are within 0.5 to 2.0, no banned sound is used, at most one layer, and nothing is shared between gems except the five pairs the spec lists.
  - **Finale placement (FinaleMathTest):** pedestals drop to the ground, climb out of hills, stay on platforms and keep their height over the void; the merge point and orbit sit between the pedestals.
  - The pack JSON parses and the new models' references resolve.
- **Not tested (nothing was run in a game):**
  - how any of the sounds actually sound or how loud they feel;
  - the particle storm bolts;
  - the slam firework, and that it never hurts anyone;
  - the pedestal models' look and size;
  - the seal;
  - the reworked merge path;
  - `/turmoil pedestal`.

# Action bars say "Ready!" again; Auratus shows just chain and Aegis

- **Every gem's action bar** (and the Revenant's) is back to "icon Ready!" when an ability is ready. Ability and gem names stay gone.
  - Recharging is still a dimmed icon with a timer; active is still "…".
  - Abilities with charges say "Ready!" while at least one is left.
  - The Rift slot by the hotbar says "Ready!" too.
- **Auratus:** the bar is just the chain and Aegis icons. The ⚑ Flagpole/launch cooldown and ▲ Echo Anchor symbols are gone.
- The simulator page shows the same.
- 47 unit tests pass. Not run in a game.

# Auratus: hooks on everything, right-click to go, the Aegis shield, Flagpole and the launch

- **Chains hook whatever they hit and stay:** enemies (who take the hit at once), other creatures, blocks and the Echo Anchor. **Right-click goes there** in either hand; sneak + right-click still parries while hooked. **F** hauls a hooked creature to you. Left alone, the hook slides out after 6 s.
- **Aegis:** the gold parry halo now stands 3 blocks ahead where you look, facing you. It hits any enemy there (15 HP, about 1 heart through Prot IV diamond) as well as parrying.
- **Flagpole:** hook → F (pull them in) → Aegis catches them → nothing else → they're hoisted. The left + right click combo is gone.
- **The launch:** same, but chain again within 0.75 s. No Flagpole: they're thrown about 30 blocks straight up with one raw 72-damage hit.
  - That's about 21.8 HP through full Prot IV diamond, a kill from full health.
  - The whole combo is 24.6 HP, enough to beat a golden apple. A unit test checks it with vanilla's armor formula; 70 turned out 0.002 HP short, so it's 72.
  - Flagpole and the launch share the 25 s cooldown.
- **New settings:** `aegis.distance`, `aegis.strike-radius`, `aegis.strike-damage`, `aegis.strike-ticks`, `flagpole.window-ms`, `flagpole.finisher-damage`, `flagpole.finisher-launch-height`.
- **Removed settings:** `flagpole.combo-ms` and `flagpole.range`.
- 47 unit tests pass. Not run in a game.

# Auratus chains: the hook stays in, walls snap it, shorter grasp

- **The hook stays in an enemy.** A chain that hits an enemy bites straight away (the 4.5-heart hit, once per hook) and stays in them. Then you choose:
  - **chain button again:** fly to them (no extra charge);
  - **swap hands (F):** haul them to you;
  - **nothing:** the hit is done, and the hook slides out after 6 s (`chain.hook-seconds`).
  - It lets go early if a wall gets between you, if they get out of range, on a slam, or when Flagpole lifts them. F never swaps your items while a hook is in.
  - Before, a chain always pulled you to them and hit on arrival.
- **Walls snap the chain.** A block between you and the hook point for 2 ticks snaps it with a clank, instead of pinning you against the wall for up to 2 s. This covers chains to blocks, anchors and enemies.
- **Angels Grasp from a chain hook is 2 s** (`passives.angels-grasp-chain-seconds`). Slam and Flagpole keep 4 s. Two charges can no longer keep someone pearl-locked.
- **Flagpole** works while the hook is in (or 5 s after). A right-then-left combo no longer wastes the Aegis: it's taken back, cooldown included.
- The new settings are in `/mythicconfig` too. 45 unit tests pass. Not run in a game.

# No words on any action bar; Auratus' Aegis on right-click

- **Every gem's action bar is now icons and timers only:** standard gems, Flux, Heretic, Auratus, the Relay (including the Rift slot by the hotbar), and the Revenant's too. There's no "Ready!", "Active...", gem name, "Slowed", "Suspended" or "x/y Ready!" any more.
  - **Ready:** the icon, bright.
  - **Recharging:** the icon dimmed, with a timer.
  - **Active:** the icon followed by "…".
  - **Abilities with charges** (Speedy Storm, Bloodsaws, chains, Rewind, Plunge): bright while one is left, with the next refill timer in darker blue; dimmed with a timer when none are.
  - **Flux Kinetic Burst** shows its charge as a dimmed icon with a %. Watts stay a number.
  - **Rift:** an orange timer while unstable in combat, dark while the finale seals it.
  - **The Revenant:** Rising goes dark inside Time Dilate, and a suspension shows an hourglass and its timer.
  - Shared in `HudStatus.java`, with 4 unit tests.
- **Auratus:**
  - The Aegis is plain right-click with the gem in your main hand. The off hand is unchanged: right-click chains, sneak + right-click Aegis (or the slam in the air). Lore version 7.
  - The action bar is the old chain and Aegis icons with no words. Flagpole and slam cooldowns and the Echo Anchor show as small gold ⚑, ▼ and ▲ symbols only while they matter.
  - Hints that used to flash text ("Hook someone first", "Slam ready in…") are now a soft click only you hear. So is the Revenant's "Suspended…" message.
- **Unchanged (not part of the HUD):** one-off messages such as the Bounty Hunter tracking lines, "GEM DISABLED", the finale's pedestal instructions and the Prismatic Edge weapon's own bar.
- 45 unit tests pass. Not run in a game.

# Auratus: the old controls and action bar are back

- **Controls:** left-click chains, sneak + right-click Aegis, left + right-click together Flagpole, as before. Off hand: right-click chains, sneak + right-click Aegis. Hidden combos stay hidden; the lore lists only the two powers.
- **Gilded Slam is sneak + chain while 4+ blocks up** (off hand: sneak + right-click in the air). It costs no chain charge and has no cooldown, like the old slam. Lower down, sneak + chain is just a chain. `slam.cooldown-seconds` can add a cooldown.
- **Flagpole's combo window** is `flagpole.combo-ms` (100, as before). It needs a chain hook in the last 5 s.
- **Plain right-click with the gem in the main hand does nothing.** The old long-reach poke is covered by Hauling Strike's +1 reach on every hit.
- **Action bar:** the old `⊵ Auratus Ready! ➜ ⊴ Ready!` with the main pack's icons. Flagpole's cooldown and the Echo Anchor are added only while they matter.
- **Pack:** the four new gold icons (U+E049-E04C) are removed from the pack and the font.
- Lore version 6. 41 unit tests pass. Not run in a game.

# Auratus, rebuilt

Same powers, rebuilt from scratch: chains, Aegis, slam, Flagpole and the passives, with one clean button each, new visuals and sounds, HUD icons and new damage numbers. Feathered Fall is unchanged. Details, damage table, test plan and decisions: AURATUS.md.

**Not tested in game.** It compiles, and 41 unit tests pass (7 new: slam falloff, reel ramp, anchor cone, Flagpole hover, Divine Purity durations, Aegis cooldown, chain charges). The pack JSON and its files were checked. Nothing was played or seen on a client.

- **Controls.** Main hand: left-click chains, right-click Aegis, sneak + right-click (in the air) Gilded Slam, sneak + left-click Flagpole. Off hand: right-click chains, sneak + right-click Aegis, and the main hand's own uses (bows, food, blocks) win. Doors and chests still open. No random procs, no hidden two-button combos.
- **Chains:** 2 independent charges (8 s each); misses are free; chain-hop by throwing again mid-reel. Reaching an enemy hits them for 4.5 hearts unarmored.
- **Aegis:** 1 s window. It blocks attacks only (it used to block falls and fire too) and reflects half (it was all). It rewards once: heal, Speed II, a cleanse and an Echo Anchor to chain to. 10 s cooldown after a parry, 15 s after a miss.
- **Slam:** one button in the air instead of the look-down/land/sneak/aim/dash sequence. 9 hearts at the centre to 4.5 at the edge, unarmored. The gold ring now lies on the ground instead of under it.
- **Flagpole:** sneak + left-click within 5 s of a chain hook. They're lifted 5 blocks for 2.5 s with their camera free; it used to be Levitation V for 5 s with the camera locked.
- **Passives:**
  - Hauling Strike: real +1 reach; full hits pull in and drop shields.
  - Angels Grasp: no pearls, wind charges, chorus or tridents for 4 s after your chain, slam or Flagpole hits.
  - Divine Purity: debuffs last half as long. It did nothing before.
  - Haste II while crouching is gone.
- **Damage:** chains and slam use the standard `ability-damage` scaling and cap.
- **Config:** a config with the old Auratus section gets the new one on first start (some keys changed meaning). Feathered Fall and the chain model settings are kept. `/mythicconfig` lists the new settings.
- **Lore and HUD:** the lore lists the controls (lore version 5, so existing gems update). The HUD shows four new gold icons, `U+E049`-`U+E04C`, with each timer.

# The Revenant: soul mace boss weapon

Full details, test plan and decisions: REVENANT.md.

**Not tested in game.** It compiles, and 34 unit tests pass (8 new: smash damage and the 14-heart cap, falloff, leap height, independent Plunge charges, behind-target spot, world-border clamp). The pack JSON and every file it points to were checked. Nothing below was played or seen on a client.

- New admin-only boss weapon: `/revenant give <player> [fresh]`, `/revenant boss start|stop`, `/revenant status` (permission `soulbound.revenant`, ops). A mace with your texture (`blissgems:revenant_mace`), teal name and lore. Not a gem, so the Trader, Upgrader, energy and disables ignore it.
- One at a time: an id plus a holder; copies are inert. It can't be dropped or stored, never drops, and vanishes on death and logout.
- Plunge (right-click, 2 charges at 12 s each), Rising (sneak + right-click, 25 s), Undertow (sneak + left-click, 30 s). Passives: Abyssal Weight (hits stop jumping for 2 s) and no fall damage. Every Revenant hit is capped at 28 HP (14 hearts) before armor.
- Boss mode: 60 hearts, knockback resistance 0.6, a boss bar within 100 blocks. Phase 2 at half health (faster Plunge, 10 s red sky). He shatters on death. `boss stop` ends it quietly.
- Logout mid-fight pauses it. The bar reads "The Revenant has vanished…", and health, phase and timers are saved. The same player rejoining gets the mace back after a 5 s warning. `give ... fresh` restarts at full health.
- Relay counters:
  - Time Dilate slows Plunge and blocks Rising.
  - Temporal Divinity never takes him to the void. It suspends him 3 blocks up for 5 s (3 s in phase 2), with no movement, no powers and no knockback resistance; then he gets a gentle drop and 30 s immunity.
  - He can't open or follow rifts.
- Pack: mace item definition and model (`handheld_mace` parent), your texture, and HUD icons `U+E046` Plunge, `U+E047` Rising, `U+E048` Undertow (33x20, iron frame, teal art).

# Tagged players get a ring; Tuned In icon is a target

- Players you've tagged with Tuned In (30 seconds after you hit them) get a slowly turning ring of Relay-brown dust at their feet while you hold the Relay, within 48 blocks. Only you see it by default; invisible players get none. `mythics.relay.passives.tag-ring`, `tag-ring-color` (`#FFFFFF` for white) and `tag-ring-everyone`.
- The Tuned In meter icon is now a target reticle around a small standing player (head, shoulders, body), matching the rings: each fifth of charge lights one quarter of the ring, and full makes the whole icon bright. Replaces the short-lived signal-wave version. Same codepoints, border and side bar.
- 26 unit tests pass. Not run in a game.

# Rewind uses half the bar; Tuned In gets a signal icon

- Rewind still needs a full Tuned In bar but now uses only half of it (`temporal.charge.rewind-share`, 0.5), so after a Rewind the next power is 5 hits away. The other powers still empty it.
- The Tuned In meter icon is now radio signal waves instead of a compass: each fifth of charge lights one more wave and full makes the whole icon bright. Same six frames and codepoints (U+E042, U+E058-E05C), so the HUD and the hotbar slot pick it up with no code change. Only the inside of each icon was redrawn; the frame and side bar are unchanged.
- Tuned In never pointed at anyone in this plugin (that compass behaviour was removed in the temporal rework); it is the charge meter plus the 30-second tag that adds 5% damage against players you hit.

# Tuned In must be full to use a Relay power

- `temporal.charge.full-to-use` (new, default true): Rewind, Time Dilate, Temporal Divinity and Rift each need a full Tuned In bar and empty it when they succeed. A power that fails (no safe spot, cancelled teleport, broken Rift channel) costs nothing. Cooldowns still apply on top. false restores the per-power costs.
- `temporal.charge.hits-to-fill` (new, default 10): hits on players needed to fill the bar from empty (10 charge each). Being hit still adds `received` (4), so mutual fights fill it a little faster. 0 restores `hit`.
- New settings, so they apply to existing configs without editing the old `hit`, `dilate-cost` and `rewind-cost` values.
- Trying a power without a full bar says "Tuned In isn't full yet (x/100)" at most every 2 seconds; for Rewind only on a click into the air, not on every punch with the gem.
- Rift checks the bar before channelling and empties it only when the jump succeeds.
- 26 unit tests pass. Not run in a game.

# Temporal Divinity in the Relay colour

- Temporal Divinity's lore line and its "needs a nearby opponent" message use the Relay's antique gold (#B89358) like Rewind, Time Dilate and Rift, instead of pink.
- Temporal Divinity's lore line gets an eye symbol, so all four Relay powers have one. It is a pack glyph, `U+E045` (`assets/blissgems/textures/font/lore_eye.png`, 11x7), drawn in white and greys so the lore colour tints it. Lore version 4. (Briefly `◬`, which rendered smaller than the other symbols.)
- Gem lore now carries a version; bumping it (now 2) makes existing gems rebuild their lore once, so lore text changes reach gems people already have.

# Lore: small caps for capital letters only

- `lore.small-caps` now picks a style: `capitals` (new default: only letters that were capitals become small caps, "RELAY GEM" -> "ʀᴇʟᴀʏ ɢᴇᴍ", "Tuned In" -> "ᴛuned ɪn"), `all` (every letter, the previous behaviour) or `off`. `true`/`false` in an existing config mean `capitals`/`off`.
- Existing gems are no longer converted text-to-text: their lore is rebuilt from the gem's own data in the configured style, keeping item-history lines, and the gem remembers the style it was written in. So changing the setting later, including back from `all`, comes out exactly right.
- 26 unit tests pass. Not run in a game; the look was checked on a tooltip mock-up drawn with vanilla's font sheets.

# Small-caps gem lore; Tuned In beside the hotbar

- Gem lore (every standard and mythic gem) is written in small caps: every letter, e.g. "ᴛᴜɴᴇᴅ ɪɴ". Colour codes, symbols and digits are kept, and so are item-history lines ("STOLEN by Name"), which bounty tracking and item history read back. Existing gems switch over when held or when their owner joins. `lore.small-caps` (true).
- The Relay migration that adds the Rift line now matches words in either lettering, so converted lore never gets the line twice.
- The Tuned In meter moved from the action bar to just after the Rift slot, right of the hotbar (`mythics.relay.hud.tuned-position`). There, the Rift's in-combat status is just its orange timer, to stay on screen.
- New `SmallCaps.java` and `SmallCapsTest`. 24 unit tests pass. Not run in a game.

# Icons-only Relay HUD, Divinity icon, Dilate mini domain

- Relay action bar: with the pack, no ability names and no Tuned In numbers, just each icon and its timer. Temporal Divinity gets its own icon (`U+E044`, an eye in a triangle) and Tuned In shows only its meter. Text labels come back when `temporal.hud.use-glyphs` is false.
- Time Dilate: the clock and the field's centre sit 3 blocks below the caster, or on the floor if closer (`dilate.clock-depth`).
- Time Dilate: the caster air-swims while airborne inside their own field, with the same controller and settings as Temporal Divinity and kept inside by a soft wall (`dilate.swim`). Flags are restored afterwards, also after a crash, and a swim ending mid-air gives no fall damage until landing.
- Compiled; 19 unit tests pass. Not run in a game.

# Rift HUD slot beside the hotbar

- The Rift icon and its timer moved from the action bar to just right of the hotbar, using a new pack font `blissgems:hud_low` and invisible spacing characters. The rest of the Relay HUD is unchanged and doesn't move.
- `mythics.relay.hud.rift-position` (`hotbar` or `inline`) and `rift-hotbar-offset` (nudge in GUI pixels). Without the pack it falls back to an inline text slot.
- New `HudText.java` (vanilla font widths, measured) and `HudTextTest`. 19 unit tests pass. Placement checked on a mock-up only, not in a real client.

# Relay Rift (quick travel) and Time Dilate restyle

- New `RelayRift.java`: a fourth Relay power on sneak + left-click. Two anchors per player (saved in `relay-rift.yml`), a 5-second channel broken by damage or moving, a 15-second combat tag, a rift that stays open 4 seconds for anyone to follow, safe landing within 5 blocks, 1 second of fall protection, a 300-second cooldown and a 10-second cooldown for a broken channel. Disabled during the finale and switchable with `mythics.relay.rift.enabled`.
- Rift visuals: the approved six-frame brown tear on a full-bright display with a brown Glowing outline, a ground light spill, drifting dust, random stutters, a half-size arrival rift and an arrival flash visible within 64 blocks. HUD slot with glyph `U+E043`.
- Time Dilate: clock lines 1.5x thicker, recoloured to glowing brown, and given a brown Glowing outline. Gameplay unchanged.
- Rewind, Time Dilate, Temporal Divinity, Tuned In, Quickened and Clean Signal unchanged.
- Compiled; 15 unit tests pass. Not run in a game. Full details, settings, files changed and the test plan: RIFT.md.

# Standard-gem ability damage scaled for armored targets

- `GemListener.java`: the flat damage of Crisp, Breezy Bash (both forms), Dash, Kinetic Burst and Energy Beam is multiplied by `ability-damage.multiplier` (default 3). One ability hit is limited to `ability-damage.cap` (default 40 HP before armor) after the holder's on-hit bonuses such as Overdrive and Ground.
- Puff Dash: anyone the caster passes is now hurt once a second, 3 HP a second for 3 seconds (`abilities.dash.damage-per-second`, `damage-seconds`), scaled by the multiplier like the others. It used to deal 5 on three consecutive ticks, of which only the first ever landed, and only checked the first three ticks of the dash; it now sweeps the whole dash.
- Not changed: Fireball (already has `fire.fireball.damage-multiplier`), Astra daggers, Blur clones, Meteor Shower, percentage bonuses (Strength, Frailer, Chad, Overdrive), and all three mythic gems.
- Compiled only; not run in a game.

# Relay attunement kit — the player's own gear, maxed

- `Finale.java`: the chosen player no longer has their inventory emptied and replaced with a netherite loaner set. They keep everything, and each piece of their own armor, weapons and tools is swapped in place for a temporary copy raised to Protection IV, Sharpness V, Efficiency V, Power V, Unbreaking III and Mending, wherever that enchantment fits the item. Protection and Sharpness replace rival enchantments (Blast Protection, Smite); other clashes are skipped. Gems and the plugin's special items are not touched.
- The originals are saved to disk as before and returned to their own slots when the finale ends, so armor goes straight back on.
- Temporary copies are removed from ender chests as well as inventories at the end, from anyone who logs back in afterwards, and from any container the first time it is opened after the finale.
- `config.yml`: `finale.kit.own-gear` (default `true`; `false` restores the old netherite loaner) and `finale.kit.food`.
- Compiled only; not run in a game.

# Gem action bar icons and separate cooldowns

- `GemListener.java`: the standard-gem action bar now shows one entry per ability, each with that ability's own icon from the Bliss Pack font (fireball, campfire, dagger, projection, heart, rose, fist, arrow, bolt, muscle, giga, clover, money, beam, domain) and the gem's crystal for its offhand ability. It previously showed the same gem crystal twice. Tier 2 gems show left-click power, right-click power and ability; Tier 1 gems show the ability only. The Flux bar no longer repeats the generic tier icon.
- `GemListener.java`: every ability now has its own cooldown. Before, all powers of all gems shared one timer per player and all abilities shared another, so using Nullify also locked Chad Strength, and using one gem's power locked every other gem's. The per-ability durations under `cooldowns:` are unchanged and are now what each ability actually waits.
- `GemListener.java`: Fireball's cooldown is now enforced. It was displayed but never checked, so the Fireball could be fired again immediately.
- `GemListener.java`: a Kinetic Burst that fails for lack of charge no longer costs its cooldown (the code cleared the wrong timer).
- Speed gem: Speedy Storm now holds 3 charges, each recharging on its own (`abilities.storm.charges`, recharge time from `cooldowns.storm`); Thunderstep has an ordinary cooldown (`cooldowns.thunderstep`). These were the other way round.
- Speed gem: Blur is now the left-click power, shown on the bar with the injection icon and its own cooldown (`cooldowns.blur`, 15s as before). It is melee only: it triggers when you hit something with the Speed gem itself in your main hand. A sword hit with the gem in the offhand no longer triggers it. Added to `/config`.
- Speed gem: Blur no longer has a fixed 12-second length. It stays active while the caster keeps hitting the target with the gem in the main hand within `abilities.blur.combo-window-seconds` (3s), and ends when the target hits the caster back or that window lapses. Its cooldown now starts when it ends. The closing 1-heart slash is removed. Blur clones can no longer target or damage anyone but the Blur target, and are not saved across restarts.
- `ChargePools.java`: reading a pool for a player who had never used the ability threw a NullPointerException; fixed.
- `config.yml`: `actionbar.glyphs` replaced by `actionbar.icons` (`left`, `right`, `ability` per gem). The old `glyphs` keys in an existing config are ignored.
- Compiled only; not run in a game.

# Fire gem Fireball — bossbar and explosion

- `GemListener.java`: while a Fireball is charging, a bossbar shows the charge (grey "too weak" below 15%, gold while charging or fading, red at full). It is removed on release, quit or death; quitting or dying now also drops the pending charge.
- `GemListener.java`: a launched Fireball now explodes where it lands. Power scales with charge from `explosion-power-min` to `explosion-power-max`. The caster takes no damage from their own blast, matching the existing no-self-damage rule. Previously the code set a blast size on a projectile type that never explodes, so nothing happened.
- `GemListener.java`: blast damage is dealt by the plugin using the vanilla explosion curve (distance falloff, reduced behind cover), not by the explosion itself, so it does not shrink on Easy or vanish on Peaceful. The explosion still handles blocks, fire and knockback, and nobody is damaged twice.
- `config.yml`: new `fire.fireball` section (`charge-bossbar`, `explode`, `explosion-power-min`, `explosion-power-max`, `damage-multiplier`, `break-blocks`, `set-fire`).
- Charge timing, cooldown, controls and the direct-hit behaviour are unchanged. Compiled only; not run in a game.

# Relay temporal rework — 1.3.0-temporal

**Temporal Divinity movement rework:** the caster now air-swims instead of using native flight; captured opponents stay suspended and cannot fly, glide or steer. Exactly what changed:

- Added `AirSwim.java`: caster-only, per-tick swimming controller driven by real key input (`Player#getCurrentInput()`), with eased acceleration, glide-to-stop, look-direction thrust, a mild stroke rhythm and a soft wall inside the domain boundary.
- `TemporalDomain.java`: caster enters with gravity off and no native flight; opponents' sideways momentum is damped each tick; flight, gravity and glide state is re-asserted each tick; flight toggling and elytra gliding are cancelled for domain members; drift has a 0.035 floor while the server disallows flight; `boundary-radius` clamp applied consistently.
- `config.yml`: `duration-seconds` default 5 → 8; `flight-speed` removed; added `swim-speed`, `swim-sprint-multiplier`, `swim-acceleration`, `swim-drag`, `swim-stroke`, `enemy-horizontal-damping`.
- Added `divinity.allow-solo` (default `false`): a testing aid that lets the caster open the domain with no opponent in range. See "Testing alone" in SWIM_UPDATE.md.
- `TemporalFlow.java`: Time Dilate clock no longer tilts. The ring displays were spawned with the caster's look direction, so looking up or down while casting slanted them; they now always spawn level.
- `pom.xml`: test-scoped JUnit 5 for the 9 new `AirSwim` unit tests. Not shaded; no new runtime dependency.
- No other Java class, no command, no item control, no cooldown/charge/HUD logic and no resource-pack asset changed.

Compiled and unit-tested only; no Minecraft server or client was run. See SWIM_UPDATE.md for controls, settings, trade-offs and the list of what is untested.

**Antique palette revision:** Time Dilate now uses dark brown #5A3A1C, bronze #92613B and restrained warm gold #C99855. Geometry, animations and gameplay are unchanged. See PALETTE_UPDATE.md for the reviewed recordings, exact changes and pack-only installation.

Built from the attached Relay-Source.zip, Relay-Flash-Pack.zip, and separate Finale.java. This is an integrated test build for Paper 1.21.11 / Java 21. It has compiled successfully with the real Paper Maven dependency. No Minecraft server/client session or multiplayer test was run. Maven reports “No tests to run”; compilation is not gameplay validation.

## Controls

| Input | Result |
|---|---|
| Main-hand Relay + right-click | Time Dilate |
| Main-hand Relay + sneak + right-click | Temporal Divinity if charge/cooldown/targets permit |
| Main-hand Relay + ordinary left-click | Rewind |
| Sword or another item + offhand Relay | Ordinary item input; Relay passives and charge still operate |
| F / offhand hold | No Relay active ability; F swaps normally |

All three powers have separate cooldown state. Rewind retains two independently recharging slots. The HUD keeps existing Rewind/Dilation/charge glyphs, cyan timers, red Active text, and uses a text Divinity label. There are no arrow/bar separators or redundant Relay name. Disable temporal.hud.use-glyphs for text labels.

## Audit and implementation

- RelayGem.java: replaced manual Tuned In and direct-hit Time Lock; retained Quickened, Clean Signal integration, tagged-target damage bonus, existing five-second Rewind health/location history, debuff cleanse, two charges, 20-second recharge, and existing rewind effects. Rewind spends only after a successful clear-space teleport, cannot cross worlds or escape a domain, and ignores sword clicks and sneaking.
- MythicListener.java: routes Relay separately from other mythics. Bloodsaw translation/spin/drag use one time-scale value from the canonical velocity; reflections retain canonical speed. Bloodsaw lifetime and drag expiry remain the original real-time semantics. Auratus grapple pull, carry momentum and dive/dash launch respect time scale; flight timeout uses accumulated scaled steps. Cross-world grapple tasks stop cleanly. This source uses a rendered tether and player pull, not an independent flying harpoon simulation; no nonexistent harpoon entity was invented.
- TemporalFlow.java (new): per-tick field/domain motion service. Overlaps take the lowest scale, never multiply scales. Per-entity keyed movement, jump, attack and gravity modifiers are removed on exit; momentum is capped rather than multiplied repeatedly. Slow field melee cadence is enforced on accepted damage. Projectile motion/gravity state is restored on exit, chunk unload, shutdown and entity load after restart.
- TemporalDomain.java (new): bounded simultaneous sessions in a plugin-owned void world, legal altitude, no arena/platform, air-swimming for the caster (originally native flight; see SWIM_UPDATE.md), downward drift for enemies, reduced attack recharge with damage cap/interval and hurt-window control. Snapshot journal is written before entry; partial failure rolls back. Session exit, disconnect, death, mode changes, respawn, startup recovery, chunk tickets and world-unload protection are handled. Domain death drops/XP are moved to the original world after existing death filters; manual item drops are blocked during the session.
- SoulboundGemsPlugin.java: independent 1-tick Relay loop; existing gem/HUD loop unchanged. Shutdown cleanup and default-config merge added. Other mythic movement loops retain their existing update frequency; this deliberately avoids changing their normal-speed balance globally.
- GemManager.java: old consumable hold component removed, controls/lore migrated without changing item PDC or custom model data (Relay remains 12365).
- Config: all new temporal settings are under mythics.relay.temporal. Existing live config is preserved and missing bundled defaults are merged/saved. Legacy tuned/time-lock/dilation keys may remain in old configs but no longer drive the replaced abilities.
- Resource pack: adds blissgems:temporal_clock and blissgems:temporal_hand item definitions/models, with broken brown/bronze rings and gold-accented hands. Two displays per field, rapid start, deceleration and accelerating exit. Existing assets/font glyph registration are untouched. Particle fallback is available. Added missing pack.mcmeta for 1.21.11 (75.0).
- Finale.java: used the separately attached revision, preserving its removed gold dome, flash-at-formation timing, no shovel, 64 golden apples and 64 golden carrots. Corrected its nonexistent BLOCK_AMETHYST_CLUSTER_CHIME constant to BLOCK_AMETHYST_BLOCK_CHIME.

## Proposed balance defaults

These are starting values, not confirmed balance: charge 100, +8 dealt / +4 received, final damage >=0.5 HP, shared 400 ms gain spacing, no mobs/self/trusted/same-scoreboard-team gains, and recent input/look activity from both PvP participants. Decay is off by default (15-second grace if enabled). Charge resets on death, persists on logout/restart by default. Cooldowns also persist in player PDC, preventing relog resets. Normal autosave determines crash durability of recent gains; a successful domain activation explicitly saves charge/cooldown.

Time Dilate: 8 seconds, radius 10, scale target 0.10, 65-second cooldown. Temporal Divinity: 8 seconds (originally 5), capture radius 10, scale target 0.15, downward drift 0.06 blocks/tick, 90-second cooldown, 5x attack-speed modifier, minimum 4 ticks between caster hits, 0.5 damage multiplier, maximum 6 HP before armor. Only successful domain entry consumes the configured required charge. Dilate/Rewind have configurable charge costs, default zero.

Charge does not increase inside a domain. AFK/repeated-hit checks reduce simple farming; they cannot prove two cooperating players are genuinely fighting. Explicit mob charging can be enabled. Returning from a domain does not heal, rewind inventories, or undo damage/death.

## Engine limits and known tradeoffs

- This is not an entity tick-rate controller. AI decisions, animation, redstone, potion timers and all vanilla simulation do not run at 10%/15%. Player movement uses attributes and velocity caps, so latency, sprinting, water, knockback, gliding, anti-cheat and other plugins can change the feel. Domain drift is deliberately constant downward motion, not a full scaled-gravity simulation.
- Vanilla projectile motion is an approximation: canonical gravity/drag is integrated, native gravity is temporarily disabled, redirects retain the new direction, and embedded arrows are never relaunched. Homing/accelerating projectiles, fluid drag, tridents/loyalty, fireworks, portals and plugins that also set velocity need targeted testing. Stored projectile position is not rewound.
- Existing Bloodsaw update cadence is retained (the original shared plugin task), so its animation is less smooth than a true 20 Hz projectile. Lifetimes remain real time, not extended tenfold. Auratus's tether appears immediately in this codebase; only pull, dive/launch movement and its pull-step budget are slowed. Slam combo windows remain their original wall-clock timers.
- A domain cancels the caster's existing Dilate field after successful entry. Participants cannot enter another domain. The domain scale has precedence; fields left in the original world continue independently for other players. Successful return is followed by ordinary field evaluation again.
- The sky uses a normal-environment empty world at midday. Chunk-loading transitions, vanilla sky/horizon/fog and client render distance remain visible; no claim of a seamless custom dimension or exact footage recreation is made. The initial rework had no reference video; the subsequent palette revision reviewed the two attached recordings without changing geometry or mechanics. No behind-target repositioning or speculative chaining was added.
- Air left-click is observed through Bukkit interact/arm-swing events, with a successful-activation deduplication guard. An arm swing is not proof of a unique physical mouse click: client animation, block mining and other plugins can affect these events. No packet library is required. Block interaction DENY is respected; pre-cancelled vanilla air events cannot always be distinguished from another plugin's cancellation. Main-hand-only active controls avoid offhand packet duplication and preserve sword use.
- Return records are atomic YAML snapshots, separate from ordinary player autosaves. If the original world/position is unavailable, the configured fallback world's spawn is used. Fall distance is captured but intentionally cleared, with configurable grace, to prevent transition fall damage. If another plugin cancels BOTH normal and fallback returns, the journal is retained and return is retried; the pending player is protected from damage. An administrator must remove that teleport restriction. Corrupt recovery journals disable new domains rather than overwriting evidence.
- Field limits, particle fallback frequency, domain/session/player limits and durations are configurable with hard safety bounds. Source does localized queries; one startup projectile recovery pass is the only whole-world entity query added.
- This release does not overhaul the existing /config GUI. New settings are editable in config.yml; existing non-Relay settings/UI remain intact.

## Installation

1. Stop the server. Keep a backup of the existing plugin/config/worlds.
2. Replace the old Soulbound Gems JAR with soulbound-gems-1.3.0-temporal.jar; keep only one Soulbound Gems JAR in plugins.
3. Keep the existing config. Startup adds missing defaults under mythics.relay.temporal; review those values before PvP testing.
4. Load Relay-Temporal-Pack.zip ABOVE your existing Bliss pack. This remains an overlay, not a complete replacement for that pack. Without it set temporal.dilate.display-models=false and temporal.hud.use-glyphs=false.
5. Start Paper 1.21.11 on Java 21. The dedicated world is created on the first valid Divinity attempt. Do not point its name at an existing unrelated world.
6. For a local rebuild: mvn clean package. Output is target/soulbound-gems-1.3.0-temporal.jar. No new runtime plugin dependency was added.

## Multiplayer acceptance checklist — NOT RUN

Use a disposable test server with the real pack and normal protection/anti-cheat plugins. Record server logs and test both low and high latency.

| Test | Expected result |
|---|---|
| Two survival players; sword + offhand Relay | Sword combat works, valid damage charges, no Rewind/Divinity from ordinary sword use |
| Main-hand Relay; click/sneak combinations; air/block/entity swings | Exactly the intended power, no offhand duplication; sneak-left does not Rewind |
| Cancelled, zero-damage, self, friendly, stationary AFK and rapid hits | No unintended charge; mobs give none by default |
| Full meter, no opponent, cooldown, cancelled entry, failed world load | No charge consumed; any already-moved participant restored |
| Rewind at full/partial history and obstructed historical position | Original health/cleanse semantics; obstructed/cancelled teleport spends nothing |
| One field; enter/leave; two overlapping fields; owner/trusted exemption | Slow begins/ends; overlap is min(scale), not 0.01; no stale modifiers |
| Arrows/snowballs/potions, embedded arrows, gravity-disabled shot | No exponential decay; gravity restored; embedded arrow stays embedded |
| Projectile crosses boundary, ricochets, chunk unloads, stop/restart | Direction/speed restoration and no duplicated entities or stuck gravity |
| Heretic Bloodsaw wall/floor ricochets and dragging | Canonical reflection retained, scaled travel, original lifetime/one-hit rules |
| Auratus entity/block tether, pull expiry, slam/dash, target changes world | Scaled pull, visual cleanup, no distance-across-world exception |
| Divinity with 2, 3 and 9 players; distinct simultaneous sessions | Open sky, caster air-swimming, enemy downward drift with no steering, spatial/damage isolation |
| Domain spam attacks, invulnerability frames and damage cap | Configured interval and scaling; no unbounded instant-hit stack |
| End midair; logout caster/opponent; death caster/opponent | Others returned; original movement/flight flags restored; no transition fall hit |
| Death drops including Relay and finale kit; respawn | Drops in original world, kit filters preserved, no duplicated inventory or lost gem |
| Stop/restart during domain; join while recovery pending | Original/fallback return, no permanent flight, journal cleared only after recovery |
| Return-world unavailable; both return teleports cancelled | Fallback or retained retry record; administrator can resolve blocking plugin |
| Reentry, portals, spectators, outside attacks, item dropping/building | No domain infiltration/escape or inventory exploitation |
| Resource pack on/off; field expiry; logout and shutdown | Clock/ring visibility, text/particle fallback, no leftover displays |
| Existing standard gems, Auratus/Heretic, Turmoil, finale | Unrelated abilities/events still operate; supplied finale edits preserved |

## Validation performed

- Real Maven clean package against io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT on Java 21: successful.
- Maven test phase: no test suite in this project; no automated gameplay tests ran.
- Resource/config/archive structure and preservation checks: see VALIDATION.txt in this bundle.
- Multiplayer, Minecraft client rendering, server startup/world generation, crash recovery, performance profiling and anti-cheat compatibility: unverified.

Official API references consulted:
- https://jd.papermc.io/paper/1.21.11/org/bukkit/WorldCreator.html
- https://jd.papermc.io/paper/1.21.11/org/bukkit/generator/ChunkGenerator.html
- https://jd.papermc.io/paper/1.21.11/org/bukkit/event/player/PlayerAnimationEvent.html
- https://jd.papermc.io/paper/1.21.11/org/bukkit/event/player/PlayerInteractEvent.html
- https://docs.papermc.io/paper/dev/scheduler/
- https://www.minecraft.net/en-us/article/minecraft-java-edition-1-21-11
