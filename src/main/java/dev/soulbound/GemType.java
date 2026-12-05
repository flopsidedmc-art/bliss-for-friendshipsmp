package dev.soulbound;

import org.bukkit.Material;

/**
 * Original Bliss-inspired gem definitions.
 * Gem definitions. All display text is original wording.
 */
public enum GemType {
    STRENGTH("Strength", "§c", Material.REDSTONE, "⚔", "❖",
            "Strength I while held. Every sword and axe in your inventory gets Sharpness.",
            "Bounty Hunter [Hold right-click (off hand)]: track a player using an item they owned.",
            "Powers T2: Frailer [Hit] clears their effects + Weakness 20 s, Nullify [Left-click] clears effects round you + no potions 30 s, Chad Strength [Right-click] after 3 crits your next hit is double (right-click an entity: you and your trusted players, after 8)."),
    FIRE("Fire", "§6", Material.BLAZE_POWDER, "✹", "♨",
            "Fire Resistance while held. Autosmelt: every 15 s your raw ores, meat and sand smelt. Off hand: Flamestrike (15% of your hits set them alight), Fireshot (15% of your arrows burn).",
            "Crisp [Hold right-click (off hand)]: 18 s of burning ground round you (Nether patches, fire, lava pits, water steamed away): mobs inside burn, players inside are crisped, drops come out smelted; then it cools back.",
            "Powers T2: Fireball [Left-click to charge, again to fire]: power and true damage by charge, Meteor Shower [Hit]: 60 meteors rain on them, Cozy Campfire [Right-click a block]: heals you and your trusted players 4 HP a second (up to 4, 7.5 min)."),
    SPEED("Speed", "§b", Material.FEATHER, "➶", "☁",
            "Speed (II at Tier 2) + Dolphin's Grace while held. Every tool in your inventory gets Efficiency, every pair of boots Soul Speed.",
            "Thunder Step [Hold right-click (off hand)]: swap places with whatever you look at (20 blocks), or a push forward.",
            "Powers T2: Blur [Left-click, then hit within 5 s]: four clone strikes (2/2/3/2 HP), Speedy Storm [Right-click] 20 s of lightning round you (stuns others, Speed VI for you), group Speedy Storm [Right-click an entity] attack speed for you and your trusted players (30 s)."),
    WEALTH("Wealth", "§a", Material.EMERALD, "☘", "$",
            "Luck + Hero of the Village while held; Mending, Looting III, Fortune III on your whole inventory. Off hand: Bonus Ores (25% double), Extra EXP (x2), Durability Chip (crit or sprint hits wear their armour), Double Debris (T2).",
            "Pockets [Hold right-click (off hand)]: a 9-slot extra inventory, kept.",
            "Powers T2: Unfortune [Hit] 40 s of a 33% chance their actions fail, Item Lock [Left-click] the held item of everyone within 2 locked 30 s, Rich Rush [Right-click] 5 min of double ores and mob loot + Haste II, Amplification [Right-click an entity] +1 to top enchants for you and your trusted players by it (50 s)."),
    FLUX("Flux", "§e", Material.COPPER_INGOT, "⚡", "◉",
            "Off hand: Flow State (speed as you move, Haste as you mine, harder hits in a row), Shocking Chance (10% T1 / 20% T2 of your arrows: lightning, a sting, a 2s stun), Conduction (a third of the damage you take is banked for 15s). Either hand: Tireless (no Slowness, Hunger, Weakness), Charged (T2: charged creepers can't hurt you).",
            "Kinetic Burst [Hold right-click (off hand)]: everyone within 5 takes the banked damage as a share of their health and flies off.",
            "Powers T2: Q charges from your watt bank (Watt Deposit: Q on the gem in your inventory; or right-click diamonds, emeralds, iron, netherite with the gem in your off hand). Energy Beam [Left-click]: the charge as a % of their health; 100-200%: an energy lost; 200%: a huge beam that leaves you at half a heart. Ground [Hit a player]: stun and true damage from the charge. Kinetic Overdrive [Right-click an entity]: what the marked do powers your hits and mining."),
    ASTRA("Astra", "§d", Material.AMETHYST_SHARD, "✦", "❂",
            "Phasing: dodge hits (5% T1 / 10% T2), hidden for a moment. Off hand: Soul Healing and Soul Capture (kills leave souls; sneak + right-click a block lets one out).",
            "Dimensional Drift [Hold right-click (off hand)]: a ghost horse for 5s, one jump each landing (both tiers).",
            "Powers T2: Phantom Daggers [Left-click] five in front of you, one per click, 5 HP true and +10s gem disable; Unbounded [Hit a player] ride inside them, then haunt who's there; Astral Projection [Right-click] leave your body: tag, spook; Astral Void [Right-click an entity] a zone of disabled gems for 2 min."),
    LIFE("Life", "§c", Material.GHAST_TEAR, "♥", "✚",
            "Off hand: Bonus Saturation, Bonus Absorption (golden apples), Green Thumb (sneak + right-click a block), Radiant Fist (x2 on the undead). Wither immune; Unbreaking on your armour.",
            "Vitality Vortex [Hold right-click (off hand)]: works anywhere; drains the life out of the land around you (it grows back in 30s) into Resistance + Regen + Absorption.",
            "Powers T2: Heart Drainer [Left-click] -2 hearts for 60s to everyone round you; Heart Lock [Hit] their max held at what they have for 20s; Life Circle [Right-click] 30s round you: friends +4 hearts, foes -4; Privilege Precinct [Right-click an entity] you +5 hearts, friends there +4, 90s."),
    PUFF("Puff", "§f", Material.WIND_CHARGE, "☘", "≋",
            "No fall damage, Sculk Silence and no trampling crops while held. Every bow you carry gets Power and Punch.",
            "Double Jump [double-tap space, or hold right-click (off hand)]: jump again where you look; 5 s once you land.",
            "Powers T2: Breezy Bash [Hit]: thrown up, then slammed down (the fall does the damage); group Breezy Bash [Left-click]: everyone not trusted round you thrown up and away, no damage. Dash [Right-click]: a burst where you look; everyone you touch for 2 s takes 4 HP (mobs 5), true damage, once each."),
    HERETIC("Heretic", "§d", Material.REPEATING_COMMAND_BLOCK, "☠", "✹",
            "Mythic: ignores the energy system. Hemorrhage doubles damage to bleeding targets; Strength lasts longer; hits auto-crit; incoming hits are capped.",
            "Bloodsaws [Left-click; off hand: right-click]: fire two fast, piercing saws that reflect off terrain. Fire both within 0.15 s: no saws fly, and the Spore's blood fountain rises at your feet.",
            "Bloodlinking [Right-click]: launch upward and chain repeated ground slams that can bloodlink players."),
    AURATUS("Auratus", "§6", Material.REPEATING_COMMAND_BLOCK, "⛓", "✧",
            "Mythic: 90% less fall damage, +1 reach and full-strength hits that pull the target in, chain and slam victims can't pearl or wind-charge away, and debuffs last half as long.",
            "Venerated Perforators [Left-click; off hand: right-click]: a chain hooks what it hits and stays; right-click goes there, swap hands hauls a creature in (or lets go). Sneak + chain in the air: Gilded Slam.",
            "Echoing Aegis [Right-click; off hand: sneak + right-click]: a 1s parry and a shield 3 blocks ahead that hits whoever's there. Pull someone in and catch them: Flagpole, or chain again to launch them. Hits ignore Protection (armour counts): through full diamond the chain deals 2.5 hearts, the shield 4, the launch the three together."),
    RELAY("Relay", "§x§B§8§9§3§5§8", Material.REPEATING_COMMAND_BLOCK, "⌛", "⟲",
            "Mythic: ignores the energy system. Tuned In: your hits tag players for 30s (+5% damage from you) and fill the Tuned In bar; every Relay power needs it full. Quickened: swings 1.2x faster. Clean Signal: immune to gem disables.",
            "Rewind [Left-click]: snap back to where you were ~5s ago, restoring lost health and clearing debuffs. Two charges. Time Dilate [Right-click]: an 8s bubble where everything else moves at a tenth of the speed and gems are disabled.",
            "Temporal Divinity [Sneak + right-click]: take nearby opponents into the void for 8s. Rift [Sneak + left-click]: travel between your two anchors.");

    public final String display;
    public final String color;
    public final Material material;
    public final String powerIcon;
    public final String abilityIcon;
    public final String passiveBlurb;
    public final String powerBlurb;
    public final String tier2Blurb;

    GemType(String display, String color, Material material,
            String powerIcon, String abilityIcon,
            String passiveBlurb, String powerBlurb, String tier2Blurb) {
        this.display = display;
        this.color = color;
        this.material = material;
        this.powerIcon = powerIcon;
        this.abilityIcon = abilityIcon;
        this.passiveBlurb = passiveBlurb;
        this.powerBlurb = powerBlurb;
        this.tier2Blurb = tier2Blurb;
    }

    /** The name players see (names.yml; the default is {@link #display}). */
    public String shown() { return GemNames.current().gem(this); }

    /** The colour players see (names.yml; the default is {@link #color}). */
    public String tint() { return GemNames.current().color(this); }

    public String coloredName() {
        return tint() + shown() + " Gem";
    }

    public boolean isMythic() {
        return this == HERETIC || this == AURATUS || this == RELAY;
    }

    /**
     * What a Trader can turn {@code current} into: every standard gem except the current one. Never a mythic (they are
     * one of a kind), and a mythic can't be traded at all, so it gets an empty pool.
     */
    public static java.util.List<GemType> tradePool(GemType current) {
        java.util.List<GemType> pool = new java.util.ArrayList<>();
        if (current == null || current.isMythic()) return pool;
        for (GemType g : values()) if (!g.isMythic() && g != current) pool.add(g);
        return pool;
    }

    public static GemType match(String s) {
        if (s == null) return null;
        for (GemType g : values()) {
            if (g.name().equalsIgnoreCase(s) || g.display.equalsIgnoreCase(s)) return g;
        }
        return null;
    }
}
