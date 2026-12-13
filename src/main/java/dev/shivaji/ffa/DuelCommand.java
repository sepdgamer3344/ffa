package dev.shivaji.ffa;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public final class DuelCommand implements CommandExecutor, TabCompleter {
    private final FFAPlugin plugin;
    public DuelCommand(FFAPlugin plugin){this.plugin=plugin;}

    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(!(sender instanceof Player p)){sender.sendMessage("Players only.");return true;}
        if(command.getName().equalsIgnoreCase("party"))return party(p,args);
        if(args.length==0||args[0].equalsIgnoreCase("menu")){plugin.getListener().openDuelMenu(p);return true;}
        String sub=args[0].toLowerCase(Locale.ROOT);
        switch(sub){
            case "queue"->{plugin.duels().toggleSoloQueue(p,args.length>1?args[1]:null);}
            case "leave","quit"->{plugin.duels().leaveQueue(p);}
            case "help"->{p.sendMessage("§6Duel commands:");p.sendMessage("§e/duel menu §7— choose a duel kit and queue");p.sendMessage("§e/duel queue [kit] §7— join the 1v1 queue");p.sendMessage("§e/duel leave §7— leave your queue or party FFA");p.sendMessage("§e/party menu|create|invite <player>|accept|leave|queue [kit]");p.sendMessage("§7Party queue starts a free-for-all with 2–20 party members.");}
            default->p.sendMessage("§cUsage: /duel [menu|queue [kit]|leave]");
        }
        return true;
    }
    private boolean party(Player p,String[] args){
        if(args.length==0||args[0].equalsIgnoreCase("menu")){plugin.getListener().openPartyMenu(p);return true;}
        switch(args[0].toLowerCase(Locale.ROOT)){
            case "create"->plugin.parties().create(p);
            case "menu"->plugin.getListener().openPartyMenu(p);
            case "invite"->{if(args.length<2){p.sendMessage("§cUsage: /party invite <player>");break;}Player target=Bukkit.getPlayerExact(args[1]);if(target==null){p.sendMessage("§cPlayer is not online.");break;}plugin.parties().invite(p,target);}
            case "accept"->plugin.parties().accept(p);
            case "leave","disband"->{if(plugin.duels().isQueued(p))plugin.duels().leaveQueue(p);plugin.parties().leave(p);}
            case "queue"->{Set<UUID> members=plugin.parties().members(p.getUniqueId());if(members.size()<2){p.sendMessage("§cCreate a party and invite at least one player first.");break;}plugin.duels().togglePartyQueue(p,new ArrayList<>(members),args.length>1?args[1]:null);}
            default->p.sendMessage("§cUsage: /party [menu|create|invite <player>|accept|leave|queue [kit]]");
        }
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] args){
        if(args.length==1){List<String> options=command.getName().equalsIgnoreCase("party")?List.of("menu","create","invite","accept","leave","queue"):List.of("menu","queue","leave","help");return options.stream().filter(s->s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();}
        if(command.getName().equalsIgnoreCase("party")&&args.length==2&&args[0].equalsIgnoreCase("invite"))return Bukkit.getOnlinePlayers().stream().map(Player::getName).filter(s->s.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).collect(Collectors.toList());
        if(args.length==2&&(args[0].equalsIgnoreCase("queue")))return plugin.duels().getKitNames().stream().filter(s->s.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        return List.of();
    }
}
