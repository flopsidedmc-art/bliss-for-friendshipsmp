package dev.soulbound;

import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * /eg (alias /energygames): start [force] | end [none] | trade | rules | rule add|end|approve|deny | give | status |
 * eliminate | revive. Players see trade and rules; everything else needs soulbound.eg.admin.
 */
final class EnergyCommand implements CommandExecutor, TabCompleter {
    static final List<String> PLAYER = List.of("trade", "rules");
    static final List<String> ADMIN = List.of("start", "end", "trade", "rules", "rule", "give", "status", "eliminate", "revive");

    private final SoulboundGemsPlugin plugin;

    EnergyCommand(SoulboundGemsPlugin plugin) { this.plugin = plugin; }

    private EnergyGames eg() { return plugin.energyGames(); }

    private static boolean admin(CommandSender s) { return s.hasPermission(EnergyGames.ADMIN); }

    private static void say(CommandSender s, String err, String ok) {
        if (err != null) s.sendMessage(ChatColor.RED + err);
        else if (ok != null) s.sendMessage(ChatColor.GOLD + ok);
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (eg() == null) { s.sendMessage(ChatColor.RED + "The Energy Games are turned off (events.energy-games.enabled)."); return true; }
        String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        if (!PLAYER.contains(sub) && !admin(s)) { usage(s); return true; }
        switch (sub) {
            case "start" -> say(s, eg().startGame(a.length >= 2 && a[1].equalsIgnoreCase("force")), "The Energy Games have begun.");
            case "end" -> say(s, eg().endGame(a.length >= 2 && a[1].equalsIgnoreCase("none")), "The Energy Games have ended.");
            case "trade" -> {
                if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
                say(s, eg().trade(p), null);
            }
            case "rules" -> { for (String l : eg().rulesList()) s.sendMessage(ChatColor.GOLD + l); }
            case "status" -> { for (String l : eg().statusLines()) s.sendMessage(ChatColor.YELLOW + l); }
            case "give" -> {
                if (a.length < 3) { s.sendMessage(ChatColor.RED + "Usage: /eg give <tracker|rule> <player>"); return true; }
                say(s, eg().giveItem(a[1], a[2]), "Given.");
            }
            case "eliminate" -> {
                if (a.length < 2) { s.sendMessage(ChatColor.RED + "Usage: /eg eliminate <player>"); return true; }
                say(s, eg().eliminateCmd(a[1]), a[1] + " is eliminated.");
            }
            case "revive" -> {
                if (a.length < 2) { s.sendMessage(ChatColor.RED + "Usage: /eg revive <player>"); return true; }
                say(s, eg().revive(a[1]), a[1] + " is a participant again.");
            }
            case "rule" -> rule(s, a);
            default -> usage(s);
        }
        return true;
    }

    private void rule(CommandSender s, String[] a) {
        String who = s.getName();
        String op = a.length >= 2 ? a[1].toLowerCase(Locale.ROOT) : "";
        switch (op) {
            case "add" -> {
                if (a.length < 3) { s.sendMessage(ChatColor.RED + "Usage: /eg rule add <" + String.join("|", EnergyMath.Preset.ids()) + "> [minutes] (ban-gem <gem> [minutes])"); return; }
                say(s, eg().addPreset(who, Arrays.copyOfRange(a, 2, a.length), true), "Rule started.");
            }
            case "end" -> {
                if (a.length < 3) { s.sendMessage(ChatColor.RED + "Usage: /eg rule end <preset> [gem]"); return; }
                say(s, eg().endPreset(Arrays.copyOfRange(a, 2, a.length)), "Rule ended.");
            }
            case "approve", "deny" -> {
                if (a.length < 3) { s.sendMessage(ChatColor.RED + "Usage: /eg rule " + op + " <id>" + (op.equals("approve") ? " [preset [minutes]]" : "")); return; }
                int id;
                try { id = Integer.parseInt(a[2].replace("#", "")); } catch (NumberFormatException e) { s.sendMessage(ChatColor.RED + "Not a request number: " + a[2]); return; }
                if (op.equals("approve")) say(s, eg().approve(who, id, a.length > 3 ? Arrays.copyOfRange(a, 3, a.length) : null), "Approved.");
                else say(s, eg().deny(who, id), "Denied: the Rule Request goes back.");
            }
            default -> s.sendMessage(ChatColor.RED + "Usage: /eg rule <add|end|approve|deny> ...");
        }
    }

    private void usage(CommandSender s) {
        s.sendMessage(ChatColor.GOLD + "/eg trade" + ChatColor.GRAY + " — the Energy Merchant (participants)");
        s.sendMessage(ChatColor.GOLD + "/eg rules" + ChatColor.GRAY + " — every rule added this game");
        if (!admin(s)) return;
        s.sendMessage(ChatColor.GOLD + "/eg start [force] | end [none] | status");
        s.sendMessage(ChatColor.GOLD + "/eg rule add <preset> [minutes] | rule end <preset> | rule approve <id> [preset] | rule deny <id>");
        s.sendMessage(ChatColor.GOLD + "/eg give <tracker|rule> <player> | eliminate <player> | revive <player>");
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] a) {
        if (eg() == null) return List.of();
        boolean admin = admin(s);
        if (a.length == 1) return filter(admin ? ADMIN : PLAYER, a[0]);
        if (!admin) return List.of();
        String sub = a[0].toLowerCase(Locale.ROOT);
        List<String> pool = switch (sub) {
            case "start" -> a.length == 2 ? List.of("force") : List.of();
            case "end" -> a.length == 2 ? List.of("none") : List.of();
            case "give" -> a.length == 2 ? List.of("tracker", "rule") : a.length == 3 ? online() : List.of();
            case "eliminate" -> a.length == 2 ? eg().names(EnergyMath.Status.PARTICIPANT) : List.of();
            case "revive" -> a.length == 2 ? eg().names(EnergyMath.Status.ELIMINATED) : List.of();
            case "rule" -> ruleTab(a);
            default -> List.of();
        };
        return filter(pool, a[a.length - 1]);
    }

    private List<String> ruleTab(String[] a) {
        if (a.length == 2) return List.of("add", "end", "approve", "deny");
        String op = a[1].toLowerCase(Locale.ROOT);
        if (op.equals("add")) {
            if (a.length == 3) return EnergyMath.Preset.ids();
            if (a.length == 4 && a[2].equalsIgnoreCase("ban-gem")) return gems();
            return List.of();
        }
        if (op.equals("end")) return a.length == 3 ? eg().runningPresets() : List.of();
        if (op.equals("approve") || op.equals("deny")) {
            if (a.length == 3) { List<String> ids = new ArrayList<>(); for (int id : eg().pendingIds()) ids.add(String.valueOf(id)); return ids; }
            if (op.equals("approve") && a.length == 4) return EnergyMath.Preset.ids();
            if (op.equals("approve") && a.length == 5 && a[3].equalsIgnoreCase("ban-gem")) return gems();
        }
        return List.of();
    }

    private static List<String> gems() {
        List<String> out = new ArrayList<>();
        for (GemType t : GemType.values()) if (!t.isMythic()) out.add(t.name().toLowerCase(Locale.ROOT));
        return out;
    }

    private static List<String> online() {
        List<String> out = new ArrayList<>();
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) out.add(p.getName());
        return out;
    }

    private static List<String> filter(List<String> pool, String typed) {
        String t = typed == null ? "" : typed.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String o : pool) if (o.toLowerCase(Locale.ROOT).startsWith(t)) out.add(o);
        return out;
    }
}
