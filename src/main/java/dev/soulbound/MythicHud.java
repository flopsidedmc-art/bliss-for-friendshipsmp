package dev.soulbound;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * The mythic action bars as the original skript (Rar's mythics.sk) drew them:
 * {@code 🤟²  Ready | 5s  🤌 Ready} — the power's icon with its charges left written on it, each charge's timer split
 * by a white bar, then the next power's icon and timer. The number sits on the icon through the pack's shift glyphs
 * (blissgems:hud_low), as Rar's negative space did; mythics.hud.count-overlap sets how far back it goes (0: beside it).
 */
final class MythicHud {
    private MythicHud() {}

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Key SHIFT_FONT = Key.key("blissgems", "hud_low");

    /** The charged power: icon, the count on it, then the timers. */
    static Component charges(SoulboundGemsPlugin plugin, String icon, long[] remainMs, boolean active) {
        return charges(plugin, icon, remainMs, active, true);
    }

    /** {@code onIcon} false: the count goes beside it (a word instead of a pack icon). */
    static Component charges(SoulboundGemsPlugin plugin, String icon, long[] remainMs, boolean active, boolean onIcon) {
        boolean numbers = plugin.getConfig().getBoolean("mythics.hud.show-numbers", true);
        int overlap = onIcon ? overlap(plugin) : 0;
        Component out = Component.text(icon, NamedTextColor.WHITE);
        if (overlap > 0) out = out.append(Component.text(HudText.shift(-overlap)).font(SHIFT_FONT));
        out = out.append(Component.text(String.valueOf(HudStatus.ready(remainMs)), NamedTextColor.WHITE));
        if (numbers) out = out.append(LEGACY.deserialize(" " + HudStatus.mythicSlots(remainMs, active)));
        return out;
    }

    /** Pixels the count is pulled back over its icon. */
    static int overlap(SoulboundGemsPlugin plugin) { return Math.max(0, plugin.getConfig().getInt("mythics.hud.count-overlap", 5)); }

    /** The same bar as plain legacy text (the count beside the icon), for measuring its width. */
    static String chargesText(SoulboundGemsPlugin plugin, String icon, long[] remainMs, boolean active) {
        boolean numbers = plugin.getConfig().getBoolean("mythics.hud.show-numbers", true);
        return "§f" + icon + HudStatus.ready(remainMs) + (numbers ? " " + HudStatus.mythicSlots(remainMs, active) : "");
    }

    /** A plain power after it ("  🤌 Ready"); without numbers, just the icon, dimmed while it recharges. */
    static Component entry(SoulboundGemsPlugin plugin, String icon, long remainMs, boolean active) {
        boolean numbers = plugin.getConfig().getBoolean("mythics.hud.show-numbers", true);
        String s = numbers || active || remainMs <= 0 ? HudStatus.mythicEntry(icon, remainMs, active) : "§7" + icon;
        return LEGACY.deserialize("  " + s);
    }
}
