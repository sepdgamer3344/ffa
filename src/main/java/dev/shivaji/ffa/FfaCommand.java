package dev.shivaji.ffa;

import org.bukkit.Material;
import org.bukkit.command.*;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.stream.Collectors;

public final class FfaCommand implements CommandExecutor, TabCompleter {
    private final FFAPlugin plugin;
    public FfaCommand(FFAPlugin plugin) { this.plugin=plugin; }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String commandName=command.getName().toLowerCase(Locale.ROOT);
        if(Set.of("ffa","totempractice","settings","stats").contains(commandName)){
            if(!(sender instanceof Player player)){sender.sendMessage("Players only.");return true;}
            if(commandName.equals("totempractice")){plugin.getListener().openTotemPractice(player);return true;}
            if(commandName.equals("settings")){plugin.getListener().openSettings(player);return true;}
            if(commandName.equals("stats")){plugin.getListener().openStats(player);return true;}
            if(args.length==0){plugin.getListener().openArenaMenu(player);return true;}
        }
        if(args.length==0){help(sender);return true;}
        String sub=args[0].toLowerCase(Locale.ROOT);
        if(!sender.hasPermission("ffa.admin")){sender.sendMessage("§cYou need ffa.admin permission.");return true;}
        Player p=sender instanceof Player pl?pl:null;
        switch(sub){
            case "spawnmanager" -> {if(p==null){sender.sendMessage("Players only.");break;}plugin.getListener().openSpawnManager(p);}
            case "setspawn" -> {if(p==null){sender.sendMessage("Players only.");break;}plugin.setSpawn(p.getLocation());sender.sendMessage("§aFFA spawn set.");}
            case "setarena" -> {if(p==null){sender.sendMessage("Players only.");break;}if(args.length<2){usage(sender,"/ffa setarena <name>");break;}if(!validName(sender,args[1]))break;plugin.setArena(args[1],p.getLocation());sender.sendMessage("§aArena §f"+args[1]+" §asaved at your location.");}
            case "setkit" -> {if(args.length<3){usage(sender,"/ffa setkit <kit> <arena>");break;}if(!plugin.hasKit(args[1])){sender.sendMessage("§cKit not found: "+args[1]);break;}if(!plugin.hasArena(args[2])){sender.sendMessage("§cArena not found: "+args[2]);break;}plugin.setArenaKit(args[2],args[1]);sender.sendMessage("§aArena §f"+args[2]+" §awill use kit §f"+args[1]+"§a.");}
            case "delarena" -> {if(args.length<2){usage(sender,"/ffa delarena <name>");break;}if(!plugin.hasArena(args[1])){sender.sendMessage("§cArena not found.");break;}plugin.deleteArena(args[1]);sender.sendMessage("§aArena deleted.");}
            case "iconarena" -> {if(args.length<3){usage(sender,"/ffa iconarena <arena> <item>");break;}if(!plugin.hasArena(args[1])){sender.sendMessage("§cArena not found.");break;}Material m=Material.matchMaterial(args[2],true);if(m==null||!m.isItem()){sender.sendMessage("§cUnknown item material: "+args[2]);break;}plugin.setArenaIcon(args[1],m);sender.sendMessage("§aArena icon updated.");}
            case "wand" -> {if(p==null){sender.sendMessage("Players only.");break;}var wand=plugin.createWandItem();var leftovers=p.getInventory().addItem(wand);leftovers.values().forEach(item->p.getWorld().dropItemNaturally(p.getLocation(),item));sender.sendMessage("§aFFA gold axe wand received. Left-click a block for pos1; right-click a block for pos2.");}
            case "regencreate" -> {if(p==null){sender.sendMessage("Players only.");break;}if(args.length<2){usage(sender,"/ffa regencreate <arena>");break;}if(!plugin.hasArena(args[1])){sender.sendMessage("§cCreate the arena first with /ffa setarena.");break;}var sel=plugin.getWandSelection(p);if(sel==null||sel[0]==null||sel[1]==null){sender.sendMessage("§cSelect both positions with /ffa wand first.");break;}try{plugin.createRegen(args[1],sel[0],sel[1],p);sender.sendMessage("§eSnapshot started for §f"+args[1]+"§e; capture is streamed in small batches to reduce lag.");}catch(Exception e){sender.sendMessage("§cCould not start snapshot: "+e.getMessage());}}
            case "regenarena" -> {if(args.length>=3&&args[1].equalsIgnoreCase("reset")){try{plugin.regenerate(args[2],p);sender.sendMessage("§eRegeneration started for §f"+args[2]+"§e and will run in small batches.");}catch(Exception e){sender.sendMessage("§cCould not start regeneration: "+e.getMessage());}break;}
                if(args.length<3){usage(sender,"/ffa regenarena <arena> <time|reset>  (5 = 5 minutes; use 5s for 5 seconds)");break;}
                if(!plugin.hasArena(args[1])){sender.sendMessage("§cArena not found.");break;}try{long seconds=parseDuration(args[2]);if(seconds<1)throw new IllegalArgumentException("Time must be greater than zero.");if(!plugin.hasRegenSnapshot(args[1]))throw new IllegalArgumentException("Run /ffa regencreate "+args[1]+" first.");plugin.scheduleRegeneration(args[1],seconds);sender.sendMessage("§aArena will regenerate every §f"+plugin.formatTime(seconds)+"§a.");}catch(IllegalArgumentException e){sender.sendMessage("§c"+e.getMessage());}}
            case "delregen" -> {if(args.length<2){usage(sender,"/ffa delregen <arena>");break;}plugin.deleteRegen(args[1]);sender.sendMessage("§aRegeneration data and timer removed for §f"+args[1]+"§a.");}
            case "kitcreate" -> {if(p==null){sender.sendMessage("Players only.");break;}if(args.length<2){usage(sender,"/ffa kitcreate <kitname>");break;}if(!validName(sender,args[1]))break;plugin.saveKit(args[1],p);sender.sendMessage("§aKit §f"+args[1]+" §asaved from your inventory, armor, and offhand.");}
            case "kitedit" -> {if(p==null){sender.sendMessage("Players only.");break;}if(plugin.inDuel(p)){p.sendMessage("§cLeave your duel before editing FFA kits.");break;}if(args.length<2){usage(sender,"/ffa kitedit <kitname>");break;}if(!plugin.hasKit(args[1])){sender.sendMessage("§cKit not found.");break;}plugin.getListener().openKitEditor(p,args[1]);}
            case "kitdelete" -> {if(args.length<2){usage(sender,"/ffa kitdelete <kitname>");break;}if(!plugin.hasKit(args[1])){sender.sendMessage("§cKit not found.");break;}plugin.deleteKit(args[1]);sender.sendMessage("§aKit deleted.");}
            default -> help(sender);
        }
        return true;
    }
    private boolean validName(CommandSender sender,String value){if(!value.matches("[A-Za-z0-9_-]{1,32}")){sender.sendMessage("§cNames may contain only letters, numbers, _ and - (up to 32 characters).");return false;}return true;}
    private long parseDuration(String raw){String s=raw.toLowerCase(Locale.ROOT);long multiplier=60;if(s.endsWith("s")){s=s.substring(0,s.length()-1);multiplier=1;}else if(s.endsWith("m")){s=s.substring(0,s.length()-1);multiplier=60;}else if(s.endsWith("h")){s=s.substring(0,s.length()-1);multiplier=3600;}else if(s.endsWith("d")){s=s.substring(0,s.length()-1);multiplier=86400;}long n=Long.parseLong(s);if(n>604800/multiplier)throw new IllegalArgumentException("Maximum regeneration interval is 7 days.");return n*multiplier;}
    private void usage(CommandSender s,String usage){s.sendMessage("§eUsage: §f"+usage);}
    private void help(CommandSender s){s.sendMessage("§6FFA commands:");s.sendMessage("§e/ffa spawnmanager | setspawn | setarena <name> | setkit <kit> <arena>");s.sendMessage("§e/ffa delarena <name> | iconarena <arena> <item>");s.sendMessage("§e/ffa wand | regencreate <arena> | regenarena <arena> <time|reset>");s.sendMessage("§e/dueladmin wand|create|spawn|delete|kitcreate|kitdelete|list §7— configure duels separately");s.sendMessage("§e/ffa delregen <arena>");s.sendMessage("§e/ffa kitcreate <name> | kitedit <name> | kitdelete <name>");s.sendMessage("§e/duel menu | /party invite <player> §7— duels and parties");s.sendMessage("§e/spawn §7— return to spawn; §e/kiteditor §7— edit kits at spawn");}
    @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] args){
        if(args.length==1)return starts(List.of("spawnmanager","setspawn","setarena","setkit","delarena","iconarena","wand","regencreate","regenarena","delregen","kitcreate","kitedit","kitdelete"),args[0]);
        String sub=args[0].toLowerCase(Locale.ROOT);
        if(sub.equals("setkit"))return args.length==2?starts(plugin.getKitNames(),args[1]):args.length==3?starts(plugin.getArenaNames(),args[2]):List.of();
        if(Set.of("delarena","iconarena","regencreate","regenarena","delregen").contains(sub))return args.length==2?starts(sub.equals("regenarena")?append(List.of("reset"),plugin.getArenaNames()):plugin.getArenaNames(),args[1]):List.of();
        if(Set.of("kitedit","kitdelete").contains(sub))return args.length==2?starts(plugin.getKitNames(),args[1]):List.of();
        return List.of();
    }
    private List<String> starts(Collection<String> values,String prefix){return values.stream().filter(v->v.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))).sorted().collect(Collectors.toList());}
    private List<String> append(List<String> a,List<String> b){List<String> all=new ArrayList<>(a);all.addAll(b);return all;}
}
