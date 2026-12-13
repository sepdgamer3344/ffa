package dev.shivaji.ffa;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/** Administration for duel-owned templates, spawns, and kits. */
public final class DuelAdminCommand implements CommandExecutor, TabCompleter {
    private final FFAPlugin plugin;
    public DuelAdminCommand(FFAPlugin plugin) { this.plugin = plugin; }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("duel.admin")) { sender.sendMessage("§cYou need duel.admin permission."); return true; }
        if (args.length == 0) { help(sender); return true; }
        if(args[0].equalsIgnoreCase("reload")){if(!sender.hasPermission("shivajiffa.reload")){sender.sendMessage("§cYou need shivajiffa.reload permission.");return true;}plugin.requestPluginReload(sender);return true;}
        if(args[0].equalsIgnoreCase("managearena")){if(!(sender instanceof Player player)){sender.sendMessage("Players only.");return true;}plugin.listener().openDuelArenaManager(player);return true;}
        if(args[0].equalsIgnoreCase("kitbinder")){if(!(sender instanceof Player player)){sender.sendMessage("Players only.");return true;}plugin.listener().openDuelKitBinder(player);return true;}
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "wand" -> {
                if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); break; }
                var items = p.getInventory().addItem(plugin.duels().createWand());
                items.values().forEach(item -> p.getWorld().dropItemNaturally(p.getLocation(), item));
                p.sendMessage("§dDuel region wand given. Left-click pos1 and right-click pos2.");
            }
            case "create" -> {
                if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); break; }
                if (args.length < 2 || !validName(args[1])) { sender.sendMessage("§cUsage: /dueladmin create <name>"); break; }
                try { plugin.duels().createArena(args[1], p); p.sendMessage("§eCapturing duel template §f" + args[1] + "§e in small tick batches."); }
                catch (IOException | IllegalArgumentException ex) { p.sendMessage("§cCould not start duel template capture: " + ex.getMessage()); }
            }
            case "delete" -> {
                if (args.length < 2) { sender.sendMessage("§cUsage: /dueladmin delete <name>"); break; }
                plugin.duels().deleteArena(args[1]); sender.sendMessage("§aDuel template and configuration deleted: §f" + args[1]);
            }
            case "spawn" -> {
                if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); break; }
                if (args.length < 3) { sender.sendMessage("§cUsage: /dueladmin spawn <name> <1|2>"); break; }
                try { int side = Integer.parseInt(args[2]); plugin.duels().setSpawn(args[1], side, p.getLocation()); p.sendMessage("§aDuel side " + side + " spawn saved for §f" + args[1]); }
                catch (IllegalArgumentException ex) { p.sendMessage("§cCould not save duel spawn: " + ex.getMessage()); }
            }
            case "waitspawn" -> {
                if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); break; }
                plugin.duels().setWaitingSpawn(p.getLocation());
                p.sendMessage("§aDuel waiting spawn saved. Players will stay there while arenas generate.");
            }
            case "clearwaitspawn" -> {
                plugin.duels().clearWaitingSpawn();
                sender.sendMessage("§eDuel waiting spawn cleared; the main spawn will be used instead.");
            }
            case "kitcreate" -> {
                if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); break; }
                if (args.length < 2 || !validName(args[1])) { sender.sendMessage("§cUsage: /dueladmin kitcreate <name>"); break; }
                plugin.duels().saveKit(args[1], p);
            }
            case "kitdelete" -> {
                if (args.length < 2) { sender.sendMessage("§cUsage: /dueladmin kitdelete <name>"); break; }
                if (!plugin.duels().hasKit(args[1])) { sender.sendMessage("§cDuel kit not found."); break; }
                plugin.duels().deleteKit(args[1]); sender.sendMessage("§aDuel kit deleted: §f" + args[1]);
            }
            case "list" -> {
                sender.sendMessage("§6Duel templates: §f" + String.join(", ", plugin.duels().getArenaNames()));
                sender.sendMessage("§6Duel kits: §f" + String.join(", ", plugin.duels().getKitNames()));
            }
            default -> help(sender);
        }
        return true;
    }
    private boolean validName(String name) { return name.matches("[A-Za-z0-9_-]{1,32}"); }
    private void help(CommandSender sender) {
        sender.sendMessage("§6Duel administration:");
        sender.sendMessage("§e/dueladmin wand §7— get duel-only region wand");
        sender.sendMessage("§e/dueladmin create <name> §7— capture selected template into duel-templates/");
        sender.sendMessage("§e/dueladmin spawn <name> <1|2> §7— set team spawn inside that template");
        sender.sendMessage("§e/dueladmin waitspawn §7— set the waiting location during arena generation");
        sender.sendMessage("§e/dueladmin clearwaitspawn §7— fall back to the main spawn");
        sender.sendMessage("§e/dueladmin delete <name> §7— delete duel template and spawns");
        sender.sendMessage("§e/dueladmin kitcreate <name> | kitdelete <name> §7— manage duelkits.yml kits");
        sender.sendMessage("§e/dueladmin list §7— list duel templates and kits");
        sender.sendMessage("§e/duelsadmin kitbinder §7— bind duel kits to arenas through menus");
        sender.sendMessage("§e/duelsadmin managearena §7— configure duel arena rules and title/lore");
        sender.sendMessage("§e/dueladmin reload §7— reload the ShivajiFFA plugin");
    }
    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("wand", "create", "spawn", "waitspawn", "clearwaitspawn", "delete", "kitcreate", "kitdelete", "kitbinder", "managearena", "reload", "list").stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        if (args.length == 2 && List.of("delete", "spawn").contains(args[0].toLowerCase(Locale.ROOT))) return plugin.duels().getArenaNames().stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        if (args.length == 3 && args[0].equalsIgnoreCase("spawn")) return List.of("1", "2").stream().filter(s -> s.startsWith(args[2])).toList();
        if (args.length == 2 && args[0].equalsIgnoreCase("kitdelete")) return plugin.duels().getKitNames().stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        return List.of();
    }
}
