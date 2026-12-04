package dev.soulbound;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Chapter 3's chat lines for the standard gems (decision S5): activation, "affected by", the ally and Tier 2 refusals,
 * and the cooldown line (only when you try a power on cooldown, at most once a second). Each line is
 * {@code <gem>.messages.<key>} in config.yml with Chapter 3's text as the default; "&#RRGGBB" and "&" codes work.
 * Also the per-power death messages ("%s couldn't keep up with %s"), set at HIGH so CombatRules can still hide names.
 */
final class GemChat implements Listener {
    private final SoulboundGemsPlugin plugin;
    private final Map<UUID, Long> cdTold = new HashMap<>();
    private record DeathTag(String killer, String format, long until, boolean noAttackerOnly) {}
    private final Map<UUID, DeathTag> deathTags = new HashMap<>();

    GemChat(SoulboundGemsPlugin plugin) { this.plugin = plugin; }

    /** The line for {@code gem.messages.key} (default {@code def}), coloured, with {name} replacements in pairs. */
    String line(String gem, String key, String def, String... pairs) {
        String s = plugin.getConfig().getString(gem + ".messages." + key, def);
        for (int i = 0; i + 1 < pairs.length; i += 2) s = s.replace("{" + pairs[i] + "}", pairs[i + 1]);
        return GemNames.tx(FluxMath.colour(s));
    }

    void say(Player p, String gem, String key, String def, String... pairs) {
        if (p != null) p.sendMessage(line(gem, key, def, pairs));
    }

    /** The cooldown line: "{time}" is Chapter 3's "1m 5s"; at most one a second. */
    void cooldown(Player p, String gem, String key, String def, long ms) {
        long now = System.currentTimeMillis();
        Long last = cdTold.get(p.getUniqueId());
        if (last != null && now - last < 1000) return;
        cdTold.put(p.getUniqueId(), now);
        say(p, gem, key, def, "time", HudStatus.time(ms));
    }

    /** "🔮 You cannot cast negative skills on allies!" */
    void ally(Player p, String gem) { say(p, gem, "ally", "&#FFD773🔮 &#FFE4ABYou cannot cast negative skills on allies!"); }

    /** "🔺 You need tier 2 gem to cast this skill!" */
    void needTier2(Player p, String gem, String colour) {
        long now = System.currentTimeMillis(); // at most one a second: a Tier 1 gem in the hand while mining
        Long last = cdTold.get(p.getUniqueId());
        if (last != null && now - last < 1000) return;
        cdTold.put(p.getUniqueId(), now);
        say(p, gem, "tier-2", colour + "🔺 &#FD8988You need tier 2 gem to cast this skill!");
    }

    /** A name as Chapter 3 shows it: "§k???" for anyone invisible. */
    String name(Entity e) {
        if (e == null) return "";
        if (e instanceof LivingEntity le && le.isInvisible()) return "§k???";
        return e instanceof Player o ? plugin.shownName(o) : e.getName();
    }

    /** If {@code victim} dies within {@code ms}, the death message is {@code format} (victim, killer). */
    void tagDeath(Entity victim, Player killer, String format, long ms) { tagDeath(victim, killer, format, ms, false); }

    /** As above; with {@code noAttackerOnly}, only a death nobody dealt (fire, lava, a fall): Chapter 3's "attacker is not set". */
    void tagDeath(Entity victim, Player killer, String format, long ms, boolean noAttackerOnly) {
        if (!(victim instanceof Player) || format == null || format.isEmpty()) return;
        deathTags.put(victim.getUniqueId(), new DeathTag(name(killer), format, System.currentTimeMillis() + ms, noAttackerOnly));
    }

    void forget(UUID id) { cdTold.remove(id); deathTags.remove(id); }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeathMessage(PlayerDeathEvent e) {
        DeathTag t = deathTags.remove(e.getEntity().getUniqueId());
        if (t == null || t.until < System.currentTimeMillis()) return;
        if (t.noAttackerOnly && e.getDamageSource().getCausingEntity() != null) return;
        // the format is the key: CombatRules can still hide an invisible name in it
        e.deathMessage(Component.translatable(t.format, Component.text(e.getEntity().getName()), Component.text(t.killer)));
    }
}
