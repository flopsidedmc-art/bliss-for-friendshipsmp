# Gem parity report (Phase 1: read and report, no code changes)

This compares each standard gem in three sources:

- **C3** is `bliss-chapter3-remake-skripts.zip`, the source of truth. Its `options.sk` accuracy values are used.
- **Rar** is `bliss-original-skripts.zip`. It is listed only where it differs from C3, fills a gap, or carries lore.
- **Mine** is this plugin as of this commit.

The Java reference (`BlissGems-5.2.5`) was read only for how things are coded. It is not a source of behaviour.

Nothing in the plugin changed in this phase. Every item under **Decisions** at the end needs an answer before Phase 2.
Phase 2 runs one gem at a time: Flux, Speed, Strength, Fire, Wealth, Puff, Astra, Life.

---

## 0. How to read this

- **Energy (all sources).** The scale runs 0–10.
  - 10 is "Pristine +5", 6–9 are "Pristine +1..+4", 5 is "Pristine", 4 is "Scratched", 3 is "Cracked", 2 is "Damaged" (mine says "Shattered"), 1 is "Ruined" and 0 is "Broken".
  - "e>4" means Pristine or better.
- **Cooldowns.** C3 cooldowns are listed as `full-energy value (e4 / e3 / e2 / e1)`.
  - Per the KEEP rule, the full-energy value becomes the config base. My multiplier stays on top of it (×1.5 at energy 3–4, otherwise ×1).
  - The dragon egg's cooldown halving is ignored, as asked.
- **Damage.**
  - "true" means C3 sets health directly: it ignores armour, Protection and Resistance.
  - "vanilla" means a normal damage event, so armour counts.
  - Every damage number is Chapter 3's (the old KEEP rule on damage was lifted in the damage-heretic batch), with **no ×3 ability multiplier** on ported powers.
- **Hearts vs HP.** 1 heart = 2 HP. C3 writes "damage by 1.5 hearts" (3 HP) in some places and raw HP in others. Every figure below is converted to HP.
- **Triggers.**
  - Off-hand abilities: C3 uses a double right-click with the gem in the off hand, mostly with a sword, an axe or an empty main hand. Mine keeps the **hold** (`abilities.hold-ticks`, 0.75 s), as instructed.
  - Main-hand triggers follow C3.
- **Particles.** C3 lets each player choose a particle level (`default` / `less` / `none`), which mostly changes ring spacing. Mine will use one particle budget instead (see §9).

---

## 1. Shared differences (affect every gem)

| Topic | C3 | Mine | Note |
|---|---|---|---|
| Energy 1 (Ruined) | Passives mostly off (most need e>1); powers ON (need e≠0) | No passives, powers on | Same |
| Energy 2 | "Damaged": passives on, powers ON | "Shattered": passives on, **powers off** | Differs: decision S1 |
| Passive thresholds | Per passive: e>1, e>2, e>3 or e>4 (listed per gem) | Every passive on at e≥2 | Decision S2 |
| Cooldown scaling | A table per power (usually +5 s or +10 s per energy step below 5) | Base × 1.5 at energy 3–4 | KEEP mine (base = C3 full-energy value) |
| Hit powers (Frailer, Meteor, Unfortunate, Heartlock, Breezy hit, Ground) | Each has a cooldown, usually **shared with the left-click group power** | Frailer, Meteor, Unfortunate and Heartlock fire on **every hit with no cooldown**. Breezy hit has its own 8 s. | Decision S3 (port the shared cooldowns) |
| "Group" powers (🤼) | Most 🤼 versions target **the entity you look at** (right-click an entity) and work around it | Mostly centred on you | Listed per gem |
| Base max health | **10 HP (5 hearts)**; 20 with the dragon egg; Life effects "restore" to a fixed 10 | 20 HP; Life restores the previous max | Server-specific. Decision S4 |
| Trust message | "🔮 You cannot cast negative powers/skills on allies!" | Silent | Port the message |
| T1 using a T2 power | "🔺 You need tier 2 gem to cast this skill!" | Silent | Port |
| Cooldown message | "🔮 Your <power> is on cooldown for <time>" | Silent (HUD only) | Decision S5 |
| Death messages | Custom per power (listed per gem). Invisible players show as `&k???` | Vanilla | Port |
| HUD | `left icon + cd 🔮 ability 🔮 right icon + cd`; disabled: "🔒ᴅɪsᴀʙʟᴇᴅ: N"; broken: "BROKEN" | Same layout (pack glyphs) | KEEP mine; swap in original names |
| Gem disable | `{-Disabled}` seconds (Astra) | `disableGem` | Same idea |
| Lore | "(Pristine + 5)", tagline, "🔮 ᴘᴀssɪᴠᴇs", "🔮 ᴀʙɪʟɪᴛʏ", "🔮 ᴘᴏᴡᴇʀs"; T1 uses 🔺 and shows powers as "Unknown" | Close, with my own icons and hints | Phase 2: original names and taglines |
| Model data | T1 odd / T2 even: Fire 1/2, Life 3/4, Puff 5/6, Speed 7/8, Strength 9/10, Wealth 11/12, Astra 13/14, Flux 15/16 | Pack models | KEEP mine |

---

## 2. FLUX: "ᴇᴠᴇʀʏᴛʜɪɴɢ ɪs ᴀ ғʟᴜᴄᴛᴜᴀᴛɪᴏɴ"

Lore lists (C3 = Rar):
- Passives: Flow State, Shocking Chance, Tireless, Conduction, Charged (Charged is T2 only).
- Ability: **Kinetic Burst** (Rar: "Static Burst").
- Powers: ☄ Energy Beam 🧑🏻 / ☄ Ground 🤼, 🌀 Kinetic Overdrive 🤼.

Mine has the same names, plus an "OVERCHARGE" line.

### Passives

| | C3 | Mine |
|---|---|---|
| **Flow State: movement** | **Off hand**, e>1. Each move event adds 0.5. Walk speed is 0.2 + 0.02 per 100 (+10% steps) up to 0.6 (+200%), with chat "Now moving at +N% speed!". Resets after 1.5 s standing still **or on any hit taken** | Either hand. Speed I–III from momentum (Speed effect, not walk speed) |
| **Flow State: mining** | Off hand. Blocks broken in a row (1.5 s gap max): Haste I…X at >5, >10 … >50 blocks | Haste I–III (T2 adds 3 per block) |
| **Flow State: combat** | Off hand. Hits in a row (1.5 s gap): +0.8 (hits 0–3), +0.9, +1.0, +1.1, +1.2, +1.5 (15+) damage | — (missing) |
| **Shocking Chance** | **Off hand**, e>3, arrows only. **10% T1 / 20% T2**. Cyan dust trail rgb(94,215,255). On hit: a lightning *effect*, beacon.activate sound, **0.5 HP true**, Stun 2 s (frozen in place) | Both tiers 10%, arrows and bolts, +2 HP, stun 1 s, 3 s per-target cooldown, never trusted players |
| **Tireless** | Held or off hand, **e>4**, every 2 s: removes Slowness, Hunger, Weakness | Removed every tick and new ones blocked, e≥2 |
| **Conduction** | Lore only: no code in C3 or Rar | Used as the name of the ingot-feeding message |
| **Charged** | T2, e>4, held or off hand: **immune to charged-creeper damage** | Lore only (missing) |

### Ability: Kinetic Burst

| | C3 | Mine |
|---|---|---|
| Charge | Damage **taken** with Flux in the off hand: final damage ÷ 3 is banked, each part **expiring after 15 s**. The HUD shows the bank | +8 per hit taken (either hand), capped at 100, no expiry |
| Effect | Every entity within **5** (not trusted): **true** damage = (bank × 5)% of its current health ÷ 2, then pushed away at speed 2. Bank resets | Radius 6 + charge/20; damage (2 + charge/12) × 3, armour-piercing; push 1.2+; needs charge ≥10 |
| Cooldown | 35 s flat | 10 s |
| Look | 10 expanding FluxCircles (r1 → 5.5), the last lingering 7 × 0.3 s | Electric sparks |
| Message | "🔮 You have activated Kinetic Burst" | Generic |

### Powers

| | C3 | Mine |
|---|---|---|
| **Charge model** | Two numbers: a **watt bank** (0–2,000,000 = 0–100%) and the **kinetic charge** 0–200%. Q (drop the gem) toggles charging: "Charging started!" / "Charging paused!" / "You don't have enough energy to charge!". Each second **+0.667%** charge, taken from the bank (0→100 in 150 s). Pauses when the gem isn't held. Out of watts: "🔮 You ran out of watts, your gem is charged at N%". Charge resets on death. Both are **persisted** | Watts 0–100 = charge. Q charges +12 W/s on top (≈8 s to 100). Feeding ingots: copper 3, gold 8, iron 5, netherite 10. **Not persisted** |
| **Feeding watts** | C3: drop-one on the T2 gem in the inventory opens a "Watt Deposit" GUI (diamond block only), or right-click a **diamond block** in the main hand with Flux in the off hand: **+17,352 watts** per block (0.87%) | Ingots by right-click with Flux in the off hand |
| Rar deposit table | diamond 1,928; diamond block 17,352; netherite ingot 46,819; netherite block 421,378; emerald 723; emerald block 6,507; iron ingot 106; iron block 1,067; wither skeleton skull 112,047 (two typos, see bugs) | — |
| **Overcharge** | Above 100%: warning, title "Overcharging begins in... 5..1", chat "ᴡᴀʀɴɪɴɢ: ᴅᴏ ɴᴏᴛ ʀᴇʟᴇᴀsᴇ ʙᴇᴀᴍ ᴜɴᴛɪʟ 200%". Then +0.667 every 1.5 s, hurting you 1–5 hearts per step by band. **At ≥115% it jumps to 200%** (5 hearts) | Q again at 100 W: rises toward 200 W, 2 HP/s self-damage; Q once more drops back to 100 |
| **Energy Beam** 🧑🏻 | T2, **left-click**, main hand. Cooldown **30 s** (35/40/45/50). Damage = **charge % of the victim's current health** (vanilla, armour counts), every entity within 3–5 of the line, once each, not trusted. Armour loses (charge + 44) durability; trusted players' armour is **repaired** by that amount. Reach about 1.1 blocks per tick up to ~130. Charge bands 0/≤5/5–11/11–20/20–41/41–56/56–65/65–76/76–85/85–100 change the look. **100.1–199.99%: you lose 1 energy** and get rings (no 100–200 beam in beams.sk). **Exactly 200%: your health goes to 0.1 (½ heart)** and you're launched up 2 and back 4 | Damage 3 → 24 HP at 100 W → 90 at 200 W; range 12 → 30 → 48; spends every watt; cooldown 8 s |
| Beam sounds | zombie_villager.converted, beacon.power_select, beacon.activate p2, respawn_anchor.deplete, respawn_anchor.set_spawn, lightning thunder p0.8 | guardian.attack (+ others) |
| **Ground** 🤼 | T2, **hit a player** with Flux in the main hand. **Shares the beam cooldown (30 s)**. After 5 ticks: if charge ≥100, the victim's **hotbar** is shuffled. Stun **4 s**. **True** damage = charge% of their current health ÷ 2, plus a tickless hit. Entities within 3: Stun 3 s plus a tickless hit. Charge resets to 0. Players only (accuracy `FluxGroundForNonPlayers: false`, `FluxGroundDamage: true`) | Left-click a player at exactly 100 W: stun 1.5 s, hotbar **and inventory** shuffled, 100 W spent, no damage, no area |
| **Kinetic Overdrive** 🤼 | T2, **right-click an entity**. Cooldown **2:00** (2:10/2:20/2:30/2:40). Marks the target and untrusted players within 1.5 (rings to 4) for **30 s**. Every hit a marked player deals gives the caster an ATTACK point: at 3/6/9/12/15 points the next hit is ×1.1/1.2/1.3/1.4/1.5 with knockback 0.7. Every block they break is a MINING point: 5/10/15/20/25 → Haste I–V for 20/40/60/80/100 s | A 0–100 meter fills from activity within 12; right-click when full; 30 s: every 3rd hit you take arms a ×2 next hit |
| Messages | "🔮 You have activated Kinetic Overdrive!", target "You have been affected with X's Kinetic Overdrive! Radius N", "You have N ATTACK points. Your next hit will do 1.1x damage.", "You have N MINING point, giving you Haste level N for Ns." | Generic |
| Death messages | Beam: "%victim% was obliterated by %killer%". Ground: "%victim% experienced high voltage from %killer%" | Vanilla |
| HUD | "☄ beamCD 🔮 burst bank/CD 🔮 charge% 🌀 overdriveCD" | Similar with watts |
| Colour | #5ED7FF / #03EAFF, cyan dust | Gem colour (names.yml) |
| Admin | /watts, /maxwatts, /resetwatts, /startcharging, /stopcharging, /reset-charge | — → become `/bliss flux …` subcommands |

**Lore-only: Conduction. MY PROPOSAL.** Name C3's damage bank "Conduction": with Flux in the off hand, a third of the damage you take is stored for 15 s and feeds Kinetic Burst. That turns the passive into the real, unnamed mechanic, and Burst's lore stays honest. (The Java reference's "teleport to copper" is that author's own invention, not original.)

**Skip:** "copy another gem's power" (fluxCopyingGem), as instructed.

---

## 3. SPEED: C3 "ʙᴇᴄᴏᴍᴇ ᴀ ʙʟᴜʀ"; Rar "ᴡᴀᴛᴄʜ ᴛʜᴇ ᴡᴏʀʟᴅ ᴀʀᴏᴜɴᴅ ʏᴏᴜ ᴛᴜʀɴ ɪɴᴛᴏ ᴀ ʙʟᴜʀ"

Mine uses the Rar tagline. Lore lists:
- Passives: Speed, Dolphins Grace, Enchants Efficiency, Enchants Soul Speed.
- Ability: **Thunder Step** (Rar: Terminal Velocity at T1, "Thunderstep" at T2).
- Powers: 🎯 Blur; 🌩 Speedy Storm 🧑🏻/🤼.

| | C3 | Rar (diff) | Mine |
|---|---|---|---|
| Speed | **T1 Speed I, T2 Speed II**, e>1, either hand | | Speed I at both tiers (`passives.speed-level`) |
| Dolphin's Grace | T1 I / **T2 II**, e>3, only when the **boots slot is empty** (suspect) | | I, only in water and with no boots |
| Efficiency | Whole inventory. T1: 2 (e>2) or 1 (e=2). T2: 5/4/3/2 at e>4/4/3/2. T1 held-branch missing (bug) | | 2 (T1) / 5 (T2), always |
| Soul Speed (boots) | T1 1 (e>2). T2 3/2/1 at e>4/4/3 | | 3 always |
| Swim trail | Off hand, swimming without Depth Strider: yellow dust every 2 s | | — |
| **Thunder Step** (ability) | Looking at an entity: after 2 ticks you **swap places** (no trust check, any entity). Otherwise **pushed forward at speed 1.5**. Vertical cloud ring, electric-spark line start → end. Sounds breeze.death p1.2 + warden.attack_impact p1.4. **33 s** flat. "🔮 You activated Thunder Step" | T1 "Terminal Velocity", same effect. **A hit within 2 s of using it cuts 8 s off the cooldown** | Swap with an aimed player within 10, or a 5-block teleport-dash + Speed IV 5 s; 15 s |
| **Blur** | T2, **left-click arms it**: "Your next hit will inflict Blur!" (5 s, else "Blur Unredied, You took too long", no cooldown). The next hit on an untrusted target: **4 clone strikes** 5 ticks apart from Citizens NPCs with your skin, around the victim (left, right, front-right, behind-left): **2, 2, 3, 2 HP** (vanilla, i-frames reset), knockback 0.4 (+0.6 up first, +0.3 third). Spark lines between clone spots. Each strike: trident.thunder v0.5 p1.5 + amethyst_cluster.break v1.5 p1.2. Cooldown **1:30** (1:35/1:40/1:45/1:50) | 3 s window, the **attacker** blinks around; cooldown 1:15 at e>5 | **Every melee hit** with the T2 gem in the main hand summons 1 clone (7 HP diamond-sword hit, max 3, 10-tick gap). No arming, no cooldown |
| Blur messages | "🔮 You have used Blur on X" / "You have been affected by Blur by X". Death: "%victim% couldn't keep up with %attacker%" | | Generic |
| **Speedy Storm** 🧑🏻 | T2, right-click air. **2:30** (2:35/2:40/2:45/2:50). At your spot for **20 s**: 1 **real lightning** per second at random ±5, cosy-smoke cloud 10 up. **You**, struck within 12: damage cancelled plus **Speed VI 12 s**. **Anyone else struck (no trust check): Stun 3 s** plus vanilla lightning damage. Fire from it near the storm is cancelled. Yellow + happy_villager rings. "🔮 You summoned a 🌩speed storm" | | 3 charges, 120 s each; each cast strikes once where you aim (range 30, radius 3): stacking Slowness I–III 6 s; particle bolts, no real lightning |
| **Speedy Storm** 🤼 | Right-click **an entity**: you and trusted players within 4 of it get **attack speed 6** (vanilla 4) for **30 s**. "(radius 4)". Same cooldown | | — (missing) |

**Blur is clearly different** (always-on per-hit clones vs C3's armed one-shot 4-clone combo with a 1:30 cooldown). Per your rule I'm reporting it and waiting: decision SP1.

---

## 4. STRENGTH: "ʜᴀᴠᴇ ᴛʜᴇ sᴛʀᴇɴɢᴛʜ ᴏғ ᴀ ᴀʀᴍʏ"

Lore lists:
- Passives: Strength, Enchants Sharpness (Rar adds Bloodthorns).
- Ability: Bounty Hunter.
- Powers: 🤺 Frailer 🧑🏻 / 🤺 Nullify 🤼; ⚔ Chad Strength 🧑🏻/🤼.

Mine lists Bloodthorns.

| | C3 | Mine |
|---|---|---|
| Strength | **Strength I at both tiers**, e>1, either hand | Strength I (same) |
| Sharpness | Whole inventory, swords and axes. T1: 2 (e>3) or 1. T2: 5/4/3 at e>4/4/3 | 3 (T1) / 5 (T2), main and off hand only |
| **Bloodthorns** | **Disabled** ("Disabled Cuz Bliss Disabled", commented out). It was: T2, e>3, vs players: +0.5 dmg at 6–7 HP, +1 at 5–6, +1.5 at 4–5, +2 at 3–4, +2.5 below 3 | **Active**: damage × (1 + missing-HP share × 0.6), both tiers, any target |
| **Bounty Hunter** (ability) | **Sneak** + double right-click, off hand. A "Select Target" GUI of heads, then a hopper "Place Items Belonging To Target": each item whose lore names the target (made-by / by / from / Return to) = 60. Close: "🔮 Activated Bounty Hunter" (or "Insufficient amount of items."). Target: warden.heartbeat, bell.use p0.8, ambient.cave, and action bar "You feel like you're being watched..." for ~14 s. You: one red dust line toward them (3.2 blocks long, only you see it) every 0.3 s, one per counter point. Cooldown **3:00** at e>6 (4:00 e5–6, 5:00 e3–4, 7:00 e1–2). Items placed are **lost** on close (bug?) | Hold, board, item provenance, 60 s per item (max 300), 14-block two-strand thread, 35 s cooldown when a hunt starts, target not told |
| **Frailer** 🧑🏻 | T2, **hit**, main hand, untrusted. **Clears ALL the victim's potion effects** + Weakness I **20 s**. Red line 60 ticks; victim boss bar "Frailer" ~20 s. Cooldown **1:30** (1:35/1:40/1:45/1:50), **shared with Nullify** | Every hit, no cooldown: Weakness I 5 s, +20% damage taken 8 s (players) / ×1.15 (mobs), red line. No effect clearing |
| **Nullify** 🤼 | T2, **left-click**. Radius **5** (4.5/3.5/2.5/1.5). Cooldown **2:00** (2:05/2:10/2:15/2:20), **shared "Frailer" cooldown**. Untrusted in radius: **all effects cleared**, and for **30 s they can't drink, splash or linger potions** (boss bar "Nullify"). Red dust + smoke rings. "🔮 You have used Nullify (radius 5)" | Radius 12, all effects cleared, 120 s; **no potion block** (handler is empty) |
| **Chad Strength** 🧑🏻 | T2, right-click air. **2:30** (2:35/2:40/2:45/2:50). **60 s**: hits 1–3 are **critical** (×1.5), the **4th does double**, repeat. 3 dots in front fill from smoke to red | Right-click: you + trusted within 15, 30 s, every 4th hit ×2, no crits; 120 s |
| **Chad Strength** 🤼 | Right-click **an entity**: you + trusted within 4 of it, 60 s: hits 1–8 critical, the **9th double**; a dot above the head (smoke, dark red at 8). "(radius 2)" | (merged into the one above) |
| Messages | Frailer: "🔮 You have been affected with 🤺Frailer by X" / "You have activated 🤺Frailer skill on X"; Chad: "🔮 You have activated ⚔Chad Strength" | Generic |
| Colour | rgb(241,3,3) | Red |

**Rar Chapter alternative** (`strengthProfile = "new"`): Weaving, Kinetic Impact, Power Consumption, Iron Grip, Bloodlust; ability Rage Shield; powers Colossus Awakening, Bull Rush, Earth Shove, Seismic Shatter. Decision ST3.

---

## 5. FIRE: "ᴍᴀɴɪᴘᴜʟᴀᴛᴇ ғɪʀᴇ"

Lore lists:
- Passives: Fire Resistance, Autosmelt, Flamestrike, Fireshot.
- Ability: Crisp.
- Powers: 🧨 Fireball 🧑🏻 / 🧨 Meteor Shower 🤼; 🥾 Cozy Campfire.

| | C3 | Mine |
|---|---|---|
| Fire Resistance | e>1, either hand | Yes |
| Auto-enchants | — (none) | Flame on bows (both tiers), Fire Aspect II on swords (T2): **mine only** |
| **Autosmelt** | Every **15 s**, held or off hand, **e>4**: the **inventory** converts raw iron/gold/copper, mutton/beef/pork, sand → glass, ancient debris → scrap | Block **drops** come out smelted (Fortune counts), both tiers, configurable list |
| **Flamestrike** | **Off hand**, e>2: your melee hits have **15%** to set the victim on fire | Reversed: when **you are hit**, 30% the attacker burns 3 s |
| **Fireshot** | **Off hand**, e>3: your arrows have **15%** to be flaming | Lore only (T2 line) |
| **Crisp** (ability) | Radius **5**, **18 s**. Ground (grass/stone/dirt/sand/sandstone/gravel) → netherrack/magma/basalt; logs → crimson/warped stems; leaves → wart blocks; short grass → roots; tall grass → vines; water evaporates; all restored after. Every 4 ticks, untrusted non-item entities in radius take **3 HP vanilla** (i-frames limit it). Orange dust + flame ring r5. Cooldown 45 s at cast, **30 s after it ends** (~48 s total). "🔮 You used 🥾Crisp Ability". Death: "%victim% was set ablaze by %crisper%" | Radius 8 (T2) / 6 (T1); one hit 4 × 3 = 12 HP armour-piercing + fire 5 s; smelts dropped items; land 30 s (patches, fire, lava pits, underground sphere); 15 s |
| **Fireball** 🧑🏻 | T2, left-click starts charging ("🔮 Charging 🧨fireball"; boss bar "Fireball Power"; a fire charge rides behind you). **+2.77/s (36 s to full), +4.66/s on obsidian/fire/lava/netherrack/magma (21.5 s)**. Left-click again: vanilla large fireball, speed 4. Explosion power by charge: **3, 3.5, 4, 4.5, 5, 5.5, 6, 7.5, 8** (breaks blocks). For 5 s explosion damage is replaced: untrusted take **true 1.5/2/2.5/3/3.5/4/4/4.5/5/5.5 HP** by band; you're immune. Cooldown **2:30** at e>8 (3:30 e7–8, 4:30 e5–6, 5:30 e3–4, 6:30 e1–2). Death: "%victim% ate a fireball from %player%" | 20 s charge (10 s on fire blocks, wider list); power 1.0–3.0; vanilla blast damage ×1.0; breaks blocks + fire; caster immune; scaled model; 120 s |
| **Meteor Shower** 🤼 | T2, **hit** a player, untrusted, **shares the Fireball cooldown**: **1:45** at e10 (2:30 e8–9, 3:45 e6–7, 4:25 e3–5, 5:30 e1–2). **60 fireballs, one per 0.5 s (30 s)**, dropping straight down from 10 above the victim (±2), non-incendiary; impact = **safe explosion 1.85** (no block damage, vanilla entity damage). Stops if the victim dies. Players can't break blocks within 13 of it meanwhile. Messages "🔮 X is raining a Meteor Shower on you!" / "You have summoned a Meteor Shower on X!". Death: "%victim% was caught in %caster%'s meteor shower" | **Every hit** on a player (no cooldown): 30 s of meteors |
| **Cozy Campfire** | T2, **right-click a block**: a **soul** campfire on top. Cooldown **1:00** (1:05/1:10/1:15/1:20). Radius **5.5** (5/4/3/2). **Up to 4 at once**, each **7.5 min** or until broken; a floating countdown. Every 0.25 s: owner + trusted in radius heal **4 HP** and get +4 food when below 10 | Right-click a block: normal campfire, 60 s, radius 6, Regen II owner/trusted, **burns untrusted**; 180 s |
| Colour | rgb(254,129,32) orange | Orange |

---

## 6. WEALTH: "ғᴜᴇʟ ᴀ ᴇᴍᴘɪʀᴇ"

Lore lists:
- Passives: Hero of the Village, Luck, Enchants Mending/Fortune/Looting, Bonus Ores, Extra EXP, Durability Chip, Double Debris.
- Ability: Pockets.
- Powers: 🍀 Unfortune 🧑🏻 / 🍀 Item Lock 🤼; 💸 Rich Rush 🧑🏻 / 💸 Amplification 🤼.

| | C3 | Mine |
|---|---|---|
| Luck / Hero of the Village | Luck I both tiers; HotV **I (T1) / II (T2)**; no energy check | Luck I/II and HotV I/II by tier |
| Mending / Looting / Fortune | e>2, **whole inventory**: Mending on tools, weapons and armour (T1 also shield and elytra); Looting **3** on swords; Fortune **3** on pickaxes and axes (not Silk Touch) | Main-hand tool only, gem in the off hand: Looting/Fortune 1 (T1) / 3 (T2), Mending T2 |
| **Bonus Ores** | Off hand, e≠0: any ore (not debris) **25%** chance of a second set of drops | Every 3rd ore doubled (T2) |
| **Extra EXP** | Off hand: **all XP gained doubled** | 15% chance of 3–7 bonus XP on ore |
| **Durability Chip** | Off hand: a **critical or sprinting** hit takes **2** durability from each of the victim's armour pieces | T2: every hit repairs your armour 5 and damages theirs 15 |
| **Double Debris** | T2 off hand: breaking ancient debris drops **2 scrap** directly | Smelting debris near a T2 holder gives 2 scrap |
| **Pockets** (ability) | **Sneak** + double right-click. A 9-slot "Pockets" dropper, saved. **No cooldown** | Hold, 9 slots, 10 s |
| **Unfortune** 🧑🏻 | T2, **hit**, main hand (no trust check). Cooldown **1:10** (1:15/1:20/1:25/1:30), shared with Item Lock. **40 s**: each melee hit, right-click, left-click and bow shot has **33%** to fail (block.anvil.land). Green line, boss bar "Unfortunate" | Every hit, no cooldown: 15 s, 50% (hits, eating, use, place, break) |
| **Item Lock** 🤼 | T2, left-click, **shared Unfortune cooldown**. Every other player within **2**: their **held item** gets a **30 s** cooldown; with it they can't click, eat, break or attack. Boss bar "Item Lock". Green + happy_villager rings | Radius 10, untrusted, 10 s, consumables only; 120 s |
| **Rich Rush** 🧑🏻 | T2, right-click air. **5 min**: ore drops doubled; mobs you kill drop **twice** (not players or chest mobs); **Haste II 150 s**. Cooldown **10:00** (10:10/10:20/10:30/10:40). "🔮 You have used 💸Rich Rush for 5 minutes" | 8 min, Haste I, double ores; 300 s |
| **Amplification** 🤼 | T2, right-click **an entity**, **shared Rich Rush cooldown**: **3:00** at e>8 (3:10 e8, 3:20 e5–7, 3:30 e3–4, 3:40 e1–2). You + trusted within **2.5 of it**: every max-level enchant +1 (full list in notes; e.g. Sharp 6, Prot 5, Eff 6, Fortune 4, Looting 4, Power 6) for **50 s** | Sneak + right-click (or on someone), radius 8, trusted, 30 s, 240 s, reverts reliably |
| Colour | rgb(0,166,44) / rgb(14,201,18) | Green |

---

## 7. PUFF: "ʙᴇ ᴛʜᴇ ʙɪɢɢᴇsᴛ ʙɪʀᴅ"

Lore lists:
- Passives: Fall Damage immunity, Enchants Power, Enchants Punch, Sculk Silence, Crop Tramp-Less.
- Ability: Double Jump.
- Powers: ☁ Breezy Bash 🧑🏻/🤼; ⏫ Dash.

| | C3 | Mine |
|---|---|---|
| Fall immunity, Sculk Silence, Crop Tramp-Less | Held or off hand, e>1 | Same |
| Power / Punch | Whole inventory, bows. T1: Power 3 (e>4) / 2 (e>3), Punch 1 (e>2). T2: Power 5 (e>4) / 4 (e>3), Punch 2 (e>3) / 1 (e>2) | 3/1 (T1), 5/2 (T2), held bows only |
| Combo float | — | **Mine only**: 5 quick hits → Levitation 1 s |
| **Double Jump** (ability) | **Survival, either hand**, e≠0: the 2nd jump press in the air sets velocity = look direction with **Y 1.8**; cloud trail. Cooldown **5 s after landing**. "🔮 You have used Double Jump! Now on cooldown for 5 seconds" | Double-tap space or off-hand hold; white dust; 5 s |
| **Breezy Bash** 🧑🏻 | T2, **hit**, untrusted. **1:15** (1:20/1:25/1:30/1:35), **shared with the 🤼 version**. After 1 tick pushed **up at speed 6**, after 0.95 s **down at speed 9**; the fall does the damage. Messages "🔮 You have activated ☁Breazy bash skill on X" (original typo) | Up 1.8, down −2.5 after 15 ticks, fall damage only; own 8 s cooldown |
| **Breezy Bash** 🤼 | T2, left-click, shared cooldown. Radius **4** (3.5/2.5/2.5/1.5). Untrusted in radius pushed **up 1 and away at speed 3**, **no damage**. White rgb(239,239,239) + smoke rings | Radius 6, push 1.8 + up 0.35, **2 × 3 HP damage**, 60 s |
| **Dash** | T2, right-click. Velocity = look × **3.5**; looking up (pitch ≤ −15) Y = 2.85; else on the ground Y = 0.35. Cooldown **45 s** (50/55/1:00/1:05). Contact for 40 ticks within 2.5, untrusted: **players 2 HP true, mobs 2.5** (intended once each; see bugs) | 16 blocks in 8 ticks, max rise 16, contact 3.7 × 3 armour-piercing once per 10 ticks; 40 s |

---

## 8. ASTRA: "ᴍᴀɴᴀɢᴇ ᴛʜᴇ ᴛɪᴅᴇs ᴏғ ᴛʜᴇ ᴄᴏsᴍᴏs"

Lore lists:
- Passives: Phasing, Soul Healing, Soul Capture.
- Ability: Dimensional Drift.
- Powers: 🔪 Daggers 🧑🏻 / 🔪 Unbounded 🤼; 👻 Astral Projection 🧑🏻 / 👻 Astral Void 🤼.

| | C3 | Mine |
|---|---|---|
| **Phasing** | Astra **anywhere in the inventory**, no energy check: **5% (T1) / 10% (T2)** of incoming damage cancelled; you're hidden from everyone 10 ticks (T1 also Invisibility) | 10% / 15%, either hand or inventory, vanish 8 ticks with a purple ring |
| **Soul Healing** | Off hand, e>2: stand within 1 of a kill spot within 30 s → mob kill heals **4 HP + 4 saturation**; player kill **8 HP + 10 saturation** | Lore only |
| **Soul Capture** | Off hand, e>2: mob kills leave a purple soul 30 s; walking into it stores the mob type (last 2) and heals 4 HP + 3 saturation. **Sneak + right-click a block within 5** releases the stored mob (newest first) | Lore only |
| **Dimensional Drift** (ability) | **Both tiers**, off hand, not sneaking. An invisible, invincible, tamed horse (speed 0.243, jump 1.2) for **5 s**, re-mounted when grounded; **one horse jump** throws you up 1.5 + forward 2.5. You're invisible. Sneak ends it. Fall immunity 11 s. Purple dust. Cooldown **40 s** (35 s if ended early). "🔮 You used Dimensional Drift" | Horse with Speed IV + Jump IV, 7 s; you invisible 5 s; 45 s flat |
| **Daggers** 🧑🏻 | T2, left-click: "🔮 You have used Phantom Daggers"; boss bar; **5 daggers fanned in FRONT** (nautilus CMD 230). Each click (7-tick gap) fires one at ~3 b/t, purple trail. Hit: **2.5 HP true**, knockback 0.4, **+10 s gem disable (stacks)**, i-frames reset. Unused for 50 s → cooldown 4:35. After the 5th: **1:30** (1:35/1:40/1:45/1:50). Death: "%victim% was pierced by %player%" | 5 behind you, 2.5 × 3 armour-piercing, 8 s disable (not stacking), Glowing 10 s, 8 s linger, 90 s |
| **Unbounded** 🤼 | T2, **hit a player**, **shared Daggers cooldown**. The hit is cancelled; you go spectator locked on them up to **15 s**. Leaving (sneak): cooldown **4:30**, you appear on them, and **every other player within 1 has their gem disabled 25 s** ("…for 30s"). Not a player: "🔮 You can only unbound on players" | Right-click a player: 4 s, leaving disables **your own** gem 30 s |
| **Astral Projection** 🧑🏻 | T2, right-click air. Cooldown at cast **3:45** at e>7 (4:00 e7, 4:45 e5–6, 5:45 e3–4, 7:45 e1–2). Spectator; a Citizens body at the start; a personal **world border 100 wide**; Blindness inside stone/dirt/grass/cobble. Right-click an entity: "Tagged X" → **Glowing 20 s**. **Spectate a player = Spook**: Darkness 10 s, warden.nearby_closer, their gem disabled 10 s, you return (cooldown 2:30). Left-click = return (cooldown 2:00, 2:10/2:20/2:30/2:40). Body hit → pulled back (2:30). No time limit | Sneak + right-click: 10 s, 48 blocks, tag up to 3 (6 s gem lock, spooked), body takes hits, 60 s |
| **Astral Void** 🤼 | T2, right-click **an entity**, **shared cooldown**: **2:30** (2:35/2:40/2:50/3:00). At that spot for **~2 min**: every untrusted player within **7** keeps having their gem disabled (2 s refresh). Purple dome r7 | Right-click anywhere else: radius 10 around you, 20 s disable once, 120 s |
| Colour | rgb(160,31,255) / rgb(156,16,255) | Purple |

---

## 9. LIFE: "ᴄᴏɴᴛʀᴏʟ ᴛʜᴇ ʙᴀʟᴀɴᴄᴇ ᴏғ ʟɪғᴇ"

Lore lists:
- Passives: Green Thumb, Radiant Fist, Bonus Saturation, Bonus Absorption, Wither Immune.
- Ability: Vitality Vortex.
- Powers: 💘 Heart Drainer 🧑🏻 / 💘 Heartlock 🤼; 💖 Circle of Life 🧑🏻/🤼.

C3 assumes a **10 HP base** (decision S4).

| | C3 | Mine |
|---|---|---|
| Regeneration | **None** (bliss.sk `LifeBlocks` is dead code) | Regeneration I passive: **mine only** |
| **Bonus Saturation** | Off hand, e>2, non-golden food: **T1 saturation +50% of current, T2 ×2** | +4 (max 20), either hand |
| **Bonus Absorption** | Off hand, e>2: golden apple → **Absorption III 1 min + saturation 20**; enchanted → **Absorption VI 1 min + saturation 20** | One level above the food's own; golden carrot Absorption I 120 s |
| **Green Thumb** | Off hand, e>1: **sneak + right-click a block** (not grass block, sand, gravel or moss) = free bonemeal | Lore only |
| **Radiant Fist** | Off hand, e>4: damage vs undead (wither skeleton, wither, zombie, stray, husk, drowned, phantom, skeleton, zoglin, zombie villager, zombified piglin) **×2 (T2) / ×1.5 (T1)**, pink dust | Lore only |
| Wither Immune | Held or off hand, e>3 | Yes (e≥2) |
| Armour Unbreaking | Whole inventory: 3 (T2, e>2) / 1 (T1) | — |
| **Vitality Vortex** (ability) | On cast: food 20, saturation full, **Absorption II 1 min, Resistance I 15 s**. Radius 5 for **12 s**: flowers → dead coral (+1 s Regeneration II each), leaves → tuff / dead coral blocks (Absorption II 90 s), ground → tuff / dead coral, logs → acacia (+1 s Resistance each); water evaporates; restored after. Pink ring. 45 s at cast, **35 s after** (~47 s) | Drains land 30 s (patches, sphere underground), Resistance + Regen II + Absorption II scaled by the drain; 60 s |
| **Heart Drainer** 🧑🏻 | T2, left-click. Radius **3** (2.5/2.5/1.5/1.5). Cooldown **2:00** (2:10/2:20/2:30/2:35), **shared with Heartlock**. Untrusted: **max health −2 HP for 60 s** ("reduced by 15%"). Pink rgb(255,20,147) + smoke rings | Radius 10: max capped at max − 8 HP for 20 s; 120 s |
| **Heartlock** 🤼 | T2, **hit**, shared cooldown, victim max >3 HP, untrusted: **max health = current health for 20 s** | Every hit, no cooldown: 15 s |
| **Circle of Life** 🧑🏻 ("Life Circle") | T2, right-click air. Radius **3.5** (3.5/2.5/2.5/1.5). Cooldown **3:00** (3:10/3:20/3:30/3:35). **30 s around you, moving with you**: trusted inside **+4 max HP**, untrusted inside **−4 max HP**, reset on leaving; your armour repaired 12 | Right-click an untrusted player in front: steal 5 hearts from all untrusted within 12, 30 s |
| **Circle of Life** 🤼 ("Privilege Precinct") | Right-click **an entity**: **you +5 max HP**, trusted within ~4 of it **+4 max HP**, **90 s**. Same cooldown | Right-click anything else: blessing r6, you + trusted +4 hearts 30 s, Regen II 10 s, full hunger; 120 s |
| T1 / sneak extras | — | Dead code: `usePower` LIFE "Siphon" and `useTier2` LIFE heal can't be reached |
| Colour | rgb(254,4,180) / rgb(255,20,147) pink | Pink |

---

## 10. Skript bugs NOT to copy (with the intended value)

| # | Where | Bug | Intended (what I'd port) |
|---|---|---|---|
| B1 | Rar Flux Watt Deposit | Diamond block adds `{_wattdiablod}` (typo for `_wattdiablodd`) → 0 | **17,352** watts per diamond block |
| B2 | Rar Flux Watt Deposit | Iron ingot adds `{_wattinroniadd}` (typo for `_wattironiadd`) → 0 | **106** watts per iron ingot |
| B3 | beams.sk | Chestplate, leggings and boots durability are set from the **helmet's** durability | Each piece loses (charge + 44) of its own |
| B4 | C3 `realDamage` / `absoluteDamage` | The totem check compares to an unset `{_num}` → never runs | A lethal true hit with a totem pops the totem |
| B5 | Puff Dash | The `{_dontdmgagain}` list is never filled → contact damage **every tick for 40 ticks** (up to 100 HP true); player/mob branches nested wrongly | One hit per entity per dash: players 2 HP true, mobs 2.5 |
| B6 | Strength Nullify, Wealth Item Lock, Life Heart Drainer / Privilege Precinct | The 30–90 s wait sits **inside** the per-target loop → targets are handled one after another | All targets at once |
| B7 | Wealth Amplification | The revert only runs in server progression modes Prog3/4, and `{-amp}` is one global flag → enchants stay **permanent** | +1 for 50 s, then back (mine already does this) |
| B8 | Wealth Double Debris furnace | Clicking netherite scrap in a furnace with Wealth in the off hand runs `/give` of the same amount → **duplication** | Don't port; breaking debris for 2 scrap is the feature |
| B9 | Wealth Rich Rush | With Silk Touch the ore drops are **cleared** (the block is lost) | Silk Touch: normal single drop |
| B10 | Speed auto-enchant | T1's held-gem branch missing (only the off hand enchants) | Either hand |
| B11 | Speed Dolphin's Grace | Only applies with **empty boots** | Suspect; decision SP2 |
| B12 | Fire Crisp | `{-CrispLoc}` is never set → the hunger drain and drop-smelting in the area are dead | Port as intended (decision F4) or leave out |
| B13 | Fire Cozy Campfire | Heals **4 HP every 0.25 s** (16 HP/s) | Probably 4 HP per second (or 2 HP per 0.25 s); decision F3 |
| B14 | Fire Fireball | Any block explosion within 5 s of a launch (Meteor Shower too) is converted to fireball true damage | Only the fireball's own explosion |
| B15 | Speedy Storm | Any lightning anywhere stuns while a storm is active | Only bolts from that storm |
| B16 | Strength / Wealth / Puff / Life left-click | Left-click also fires on a hit, so the 🤼 power and the hit power race for the shared cooldown | The hit power on a hit; the 🤼 power on a click at air or a block |
| B17 | Strength Bounty Hunter | Items put in the hopper are destroyed when it closes | Return the items (decision ST2) |
| B18 | Astra Unbounded | The message says "30s", the code disables for 25 s | One value (decision A3) |
| B19 | Messages | Typos: "Breazy bash", "cannout", "Unredied", "recieved", "ockSpooked" | Correct spelling, same wording |
| B20 | Life Circle | Resets every player's max health every 5 ticks (flicker) | Hold +4/−4 steadily while inside |
| B21 | Life (all) | Restores max health to a fixed 10 | Restore the previous max |
| B22 | Rar/C3 Flux charge | The GUI computes percent as watts/20,000; the right-click path uses watts/2,000,000 × 100 | Same value, use one formula |

---

## 11. Original features I lack (summary)

- **Flux:** Flow State walk-speed and hit bonus, Charged, the damage-bank Burst, %-of-health damage, the watt bank, Overcharge's jump to 200 and its −1 energy, Ground's damage and area stun, Overdrive's marking and points, persistence, admin commands.
- **Speed:** Speed II / Dolphin II at T2, energy-scaled enchants, Thunder Step's push, Blur's armed 4-clone combo, the 20 s real-lightning storm with self Speed VI, group attack-speed storm.
- **Strength:** Frailer's clear-all + 20 s Weakness, Nullify's 30 s potion block, Chad's crits and 60 s, group Chad (9th hit).
- **Fire:** Flamestrike (outgoing), Fireshot, inventory Autosmelt, Fireball true damage and power 3–8, Meteor's cooldown and safe explosions, Cozy's 4 campfires / 7.5 min / soul campfire / food.
- **Wealth:** whole-inventory enchants, 25% Bonus Ores, double XP, crit/sprint Durability Chip, debris → 2 scrap on break, Unfortune 40 s / 33%, held-item lock, mob loot ×2 and Haste II, Amplification on a target.
- **Puff:** Dash speed model, contact true damage, Breezy cooldown sharing, no-damage group push.
- **Astra:** Soul Healing, Soul Capture and release, front fan and stacking disable, Unbounded's nearby disable, unlimited projection with border, Spook, Glowing tag, Void zone.
- **Life:** Green Thumb, Radiant Fist, ×2 saturation, Absorption III/VI, Unbreaking armour, max-health ±4 circle and +5/+4 precinct.
- **Everywhere:** messages, death messages, "need tier 2" and ally messages.

## 12. Features I have that the original doesn't

- **Shared:** energy 2 blocks powers; ability ×3 multiplier and cap; armour-piercing; Broken ×2; the hold; event blocks.
- **Fire:** auto Flame / Fire Aspect; Crisp lava pits and the underground sphere.
- **Puff:** combo float.
- **Speed:** Speedy Storm charges and stacking Slowness; Thunderstep Speed IV.
- **Strength:** Bloodthorns (disabled in the original); the Bounty board with provenance.
- **Wealth:** durability repair on hit.
- **Life:** passive Regeneration; golden carrot absorption; heart-steal Circle.
- **Flux:** the overdrive meter; ingot feeding.
- **Dead code:** Life Siphon / Tier 2 heal.

## 13. Chapter 1–2 only (Rar), for you to decide

| Item | What it is |
|---|---|
| Speed **Terminal Velocity** (T1 ability name) | Same swap/push as Thunder Step, plus **a hit within 2 s cuts 8 s off the cooldown** (C3 dropped this). Rar's T2 calls it "Thunderstep". |
| Flux **Static Burst** | Rar's lore name for Kinetic Burst (Rar's code still says Kinetic Burst). |
| Strength **Bloodthorns** in lore | Listed in Rar lore; the code is disabled in C3 (see §14). |
| Rar Blur | 3 s window, the attacker blinks to 7 spots, cooldown 1:15 at e>5; interrupted by taking a hit. |
| Rar alternate Strength (`strengthProfile = new`) | Weaving, Kinetic Impact, Power Consumption, Iron Grip, Bloodlust; Rage Shield; Colossus Awakening, Bull Rush, Earth Shove, Seismic Shatter. A whole different gem. |
| Rar server-only commands | Become admin subcommands where useful (Flux watts/charge first). |

## 14. Disabled features and accuracy settings

| Feature | Status | Accuracy setting says |
|---|---|---|
| Strength **Blood Thorns** | Commented out: "Disabled Cuz Bliss Disabled" | Original = off. Mine has it **on** (as Bloodthorns) |
| Flux Ground on non-players | `FluxGroundForNonPlayers: true` on the server | Accuracy **false** → players only |
| Flux Ground damage | `FluxGroundDamage: true` | Accuracy **true** → it deals damage |
| Multiple gems | `MultipleGems: true` | Accuracy true (mine: `single-gem-only`; KEEP soulbound rules) |
| Update gem name on upgrade | true | Accuracy true |
| Dragon egg halves cooldowns | On | Ignored, as asked |
| Server progression modes (Prog1–4) | Enchant caps, Strength attribute, unbreakable land | Server-specific, not ported |

## 15. Particle budget (quality)

C3 draws heavy effects:
- Soul Capture: 180 dust every 0.5 s per soul.
- Rings at 0.1-block spacing (a radius-5 ring is ~314 particles per frame).
- The Astral dome: 7 rings each 2 s.

Proposal:
- One budget per effect: at most ~120 particles per tick per effect, rings at ≥0.25 spacing, souls 12 per 0.5 s.
- A config `particles.budget` scale (1.0 = default, 0.5 = "less", 0 = minimal), replacing C3's per-player particle level.
- Colours exactly as listed per gem.

---

## Decisions needed (answer by number; "go" with defaults = my recommendation in **bold**)

**Shared**
- **S1** Energy 2: C3 lets powers work at Damaged. **Keep mine (no powers at 2)** / follow C3?
- **S2** Passive thresholds: **use C3's per-passive e>N** / keep mine (all at e≥2)?
- **S3** Hit powers: **port C3 cooldowns, shared with the group power** (Frailer/Nullify, Unfortune/Item Lock, Heartlock/Heart Drainer, Meteor/Fireball, Breezy hit/group, Ground/Beam)?
- **S4** Max health: C3 numbers assume a 10 HP base. **Port the HP amounts as written (−2, ±4, +5, lock) on top of the player's current max** / scale ×2 for 20 HP?
- **S5** Chat messages: **port C3's activation / affected / cooldown / ally / tier-2 messages** / HUD only?

**Flux** (Phase 2 first)
- **FX1** Charge model: **C3 (watt bank 2,000,000 = 100%, Q converts 0.667%/s, 150 s to 100)** / keep my fast 12 W/s?
- **FX2** Feeding: **C3 (diamond block 17,352 + Rar table with the typos fixed) in a Watt Deposit GUI and right-click** / keep my ingots / both?
- **FX3** Beam damage: **C3 %-of-current-health (vanilla)** / keep my flat 3–24–90?
- **FX4** Overcharge: **C3 (jump to 200 at 115%, −1 energy if fired between 100 and 200, ½ heart at 200)**?
- **FX5** Conduction: **my proposal (the damage bank for Kinetic Burst)** / another meaning?
- **FX6** Overdrive: **C3 marking + ATTACK/MINING points** / keep my meter?
- **FX7** Ground: **C3 (hit with the gem, 4 s stun, damage, area stun, hotbar shuffle at ≥100)**?

**Speed**
- **SP1** Blur is clearly different: **port C3 (left-click arms, 4 clone strikes 2/2/3/2 HP, 1:30)** / keep mine?
- **SP2** Dolphin's Grace with boots: **any boots** / empty boots only (as written)?
- **SP3** Thunder Step: **C3 (push 1.5, swap any entity, 33 s)**, plus Rar's "hit cuts 8 s"? yes / **no**
- **SP4** Speedy Storm: **C3 (20 s real lightning, stun others 3 s, you Speed VI) + group attack-speed** / keep my charges?

**Strength**
- **ST1** Bloodthorns: **off (as in Bliss)** / keep mine / C3's disabled numbers?
- **ST2** Bounty Hunter: **keep my board + provenance with the C3 cooldown (3:00)**; return items (no loss)?
- **ST3** Rar alternate Strength: **skip** / port as a separate gem later?

**Fire**
- **F1** Flamestrike direction: **C3 (your hits ignite 15%)** / keep mine (attackers burn)?
- **F2** Autosmelt: **keep my drop-smelting** / C3 inventory conversion?
- **F3** Cozy heal rate: 4 HP every 0.25 s as written / **4 HP per second**?
- **F4** Crisp: **C3 radius 5, 18 s, 3 HP per hit with i-frames, C3 block palette** while keeping my land engine?
- **F5** Fireball: **C3 charge times, power 3–8, true 1.5–5.5 HP, 2:30**?
- **F6** Keep my auto Flame / Fire Aspect? **remove (not original)** / keep

**Wealth**
- **W1** Whole-inventory enchants as C3? **yes**
- **W2** Item Lock: **C3 (held item, 30 s, radius 2, all players)** / keep trust check?
- **W3** Unfortune / Item Lock trust: C3 has no trust check. **Add trust (my rules)** / C3?

**Puff**
- **P1** Dash: **C3 velocity model (look × 3.5) with one hit per target** / keep my 16-block dash?
- **P2** Group Breezy Bash: **no damage (C3)** / keep 2 HP?
- **P3** Keep my combo float? **yes (marked extra)** / remove

**Astra**
- **A1** Soul Healing + Soul Capture: **port C3**; released mobs are plain vanilla mobs (not pets)?
- **A2** Daggers: **front fan as C3** / keep behind?
- **A3** Unbounded: **C3 (hit, 15 s, disables nearby players 25 s, 4:30)**; message says 25 s?
- **A4** Projection: **C3 (no time limit, 50-block border, Spook, Glowing tag)**?
- **A5** Void: **C3 (right-click an entity, a 7-block zone for 2 min)**?

**Life**
- **L1** Passive Regeneration (mine only): **remove** / keep?
- **L2** Green Thumb and Radiant Fist: **port C3**?
- **L3** Absorption III / VI for golden apples (C3) vs mine (+1 level)? **C3**
- **L4** Circle of Life: **C3 (aura ±4 max HP 30 s; group +5/+4 90 s)** / keep my steal + blessing?

**Quality**
- **Q1** Particle budget as §15? **yes**
- **Q2** Persist Flux watts and charge (and Astra stored souls)? **yes**
