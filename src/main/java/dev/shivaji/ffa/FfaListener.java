package dev.shivaji.ffa;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.projectiles.ProjectileSource;

import java.util.*;

public final class FfaListener implements Listener {
    private final FFAPlugin plugin;
    public FfaListener(FFAPlugin plugin){this.plugin=plugin;}

    public enum MenuType { ARENAS, TOTEM_PRACTICE, SETTINGS, PLAYER_STATS, KIT_SELECT, PUBLIC_KIT_SELECT, PERSONAL_KIT_EDITOR, KIT_EDITOR, SPAWN_MANAGER, DUELS, PARTIES, PARTY_QUEUE, PARTY_INVITES, PARTY_INVITE_PLAYERS, PARTY_SETTINGS, PARTY_KICK, DUEL_BIND_KITS, DUEL_BIND_ARENAS, DUEL_ARENA_LIST, DUEL_ARENA_SETTINGS }
    public static final class MenuHolder implements InventoryHolder {
        final MenuType type; String data; Inventory inventory; final Map<Integer,UUID> inviteLeaders=new HashMap<>(); final Map<Integer,UUID> inviteTargets=new HashMap<>();
        int targetSlot=-1,score=0,page=0; boolean personalSaved=false;
        MenuHolder(MenuType type,String data){this.type=type;this.data=data;}
        @Override public Inventory getInventory(){return inventory;}
    }
    private final Random random=new Random();
    private final Map<UUID,String[]> arenaTextEdits=new java.util.concurrent.ConcurrentHashMap<>();
    private Inventory menu(MenuType type,String data,int size,String title){MenuHolder h=new MenuHolder(type,data);h.inventory=Bukkit.createInventory(h,size,title);return h.inventory;}

    public void openArenaMenu(Player p){
        if(plugin.parties().leader(p.getUniqueId())!=null){p.sendMessage("§cLeave or disband your party before using FFA.");return;}
        Inventory inv=menu(MenuType.ARENAS,"",27,"§8⚒ FFA | Select Arena");
        ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<27;i++)inv.setItem(i,filler);
        List<String> names=plugin.getArenaNames();Collections.sort(names,String.CASE_INSENSITIVE_ORDER);
        int[] positions={10,12,14,16,19,21,23,25,1,3,5,7,9,11,13,15,17,18,20,22,24,26,0,2,4,6,8};
        int index=0;
        for(String name:names){if(index>=positions.length)break;Material material=plugin.arenaIcon(name);if(material==null||!material.isItem())material=Material.IRON_SWORD;
            String kit=plugin.arenaKit(name);long interval=plugin.regenInterval(name);int count=plugin.arenaPlayerCount(name);
            ItemStack icon=FFAPlugin.named(material,"§c"+plugin.arenaDisplayName(name),"§8[INFORMATION]","§7","§bDescription:","§fFight every player","§fin this arena at once.","§7","§bKit: §f"+(kit.isBlank()?"Default":kit),"§bPlayers: §a"+count,"§bReset: §e"+plugin.formatTime(interval),"§7","§e» CLICK to Join");
            inv.setItem(positions[index++],icon);
        }
        if(names.isEmpty())inv.setItem(13,FFAPlugin.named(Material.BARRIER,"§cNo arenas available","§7Ask an administrator to create one."));
        p.openInventory(inv);
    }
    public void openTotemPractice(Player p){
        Inventory inv=menu(MenuType.TOTEM_PRACTICE,"",27,"§5Totem Practice");
        ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<27;i++)inv.setItem(i,filler);
        MenuHolder holder=(MenuHolder)inv.getHolder();holder.targetSlot=random.nextInt(27);
        inv.setItem(holder.targetSlot,totemTarget(0));p.openInventory(inv);
    }
    private ItemStack totemTarget(int score){return FFAPlugin.named(Material.TOTEM_OF_UNDYING,"§dClick the Totem!","§7Hits: §e"+score,"§7Click it to make it move.");}
    public void openSettings(Player p){
        Inventory inv=menu(MenuType.SETTINGS,"",27,"§8FFA | Settings");
        boolean scoreboard=plugin.preference(p,"scoreboard"),show=plugin.preference(p,"showPlayers");
        inv.setItem(11,FFAPlugin.named(scoreboard?Material.LIME_DYE:Material.GRAY_DYE,"§eScoreboard: "+(scoreboard?"§aON":"§cOFF"),"§7Click to toggle your sidebar."));
        inv.setItem(15,FFAPlugin.named(show?Material.PLAYER_HEAD:Material.GRAY_STAINED_GLASS_PANE,"§ePlayers: "+(show?"§aVISIBLE":"§cHIDDEN"),"§7Click to toggle player visibility."));
        inv.setItem(22,FFAPlugin.named(Material.ARROW,"§7Close"));p.openInventory(inv);
    }
    public void openStats(Player p){
        Inventory inv=menu(MenuType.PLAYER_STATS,"",27,"§8Player Stats");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<27;i++)inv.setItem(i,filler);
        ItemStack head=new ItemStack(Material.PLAYER_HEAD);var meta=(org.bukkit.inventory.meta.SkullMeta)head.getItemMeta();meta.setOwningPlayer(p);meta.setDisplayName("§b"+p.getName()+"'s Stats");meta.setLore(List.of("§7Your personal FFA profile"));head.setItemMeta(meta);inv.setItem(13,head);
        inv.setItem(10,FFAPlugin.named(Material.DIAMOND_SWORD,"§cKills: §f"+plugin.getPlayerStat(p,"kills")));
        inv.setItem(11,FFAPlugin.named(Material.SKELETON_SKULL,"§cDeaths: §f"+plugin.getPlayerStat(p,"deaths")));
        inv.setItem(12,FFAPlugin.named(Material.GOLD_INGOT,"§6Elo: §f"+plugin.getPlayerStat(p,"elo")));
        inv.setItem(14,FFAPlugin.named(Material.PAPER,"§bK/D: §f"+plugin.getPlayerKd(p)));
        inv.setItem(15,FFAPlugin.named(Material.BLAZE_POWDER,"§eKill streak: §f"+plugin.getPlayerStat(p,"streak")));
        inv.setItem(16,FFAPlugin.named(Material.FIREWORK_STAR,"§6Best streak: §f"+plugin.getPlayerStat(p,"best_streak")));
        inv.setItem(20,FFAPlugin.named(Material.NAME_TAG,"§6Rank: §f"+plugin.getPlayerRank(p)));
        inv.setItem(22,FFAPlugin.named(Material.ARROW,"§7Close"));p.openInventory(inv);
    }
    public void openKitMenu(Player p){
        if(plugin.parties().leader(p.getUniqueId())!=null){p.sendMessage("§cLeave or disband your party before claiming FFA kits.");return;}
        Inventory inv=menu(MenuType.KIT_SELECT,"",54,"§8FFA | Claim Kit");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<27;i++)inv.setItem(i,filler);
        int[] slots={10,12,14,16,19,21,23,25};int i=0;
        for(String k:plugin.getKitNames()){if(i>=slots.length)break;inv.setItem(slots[i++],FFAPlugin.named(Material.CHEST,"§a"+plugin.kitDescriptions().getOrDefault(k,k),"§7Click to claim this kit."));}
        if(i==0)inv.setItem(13,FFAPlugin.named(Material.BARRIER,"§cNo kits available"));p.openInventory(inv);
    }
    public void openDuelMenu(Player p){openQueueMenu(p,MenuType.DUELS,false);}
    public void openDuelArenaManager(Player p){Inventory inv=menu(MenuType.DUEL_ARENA_LIST,"",54,"§8Duels | Manage Arenas");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<54;i++)inv.setItem(i,filler);int[] slots={10,12,14,16,19,21,23,25,28,30,32,34,37,39,41,43};int i=0;for(String arena:plugin.duels().getArenaNames()){if(i>=slots.length)break;inv.setItem(slots[i++],FFAPlugin.named(Material.IRON_SWORD,"§e"+arena,"§7"+plugin.duels().arenaLore(arena),"§7Break: "+state(plugin.duels().arenaRule(arena,"block-break")),"§7Place: "+state(plugin.duels().arenaRule(arena,"block-place")),"§eClick to manage"));}if(i==0)inv.setItem(22,FFAPlugin.named(Material.BARRIER,"§cNo configured duel arenas"));p.openInventory(inv);}
    private String state(boolean enabled){return enabled?"§aEnabled":"§cDisabled";}
    private void openDuelArenaSettings(Player p,String arena){Inventory inv=menu(MenuType.DUEL_ARENA_SETTINGS,FFAPlugin.key(arena),54,"§8Arena: §e"+arena);ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<54;i++)inv.setItem(i,filler);
        inv.setItem(10,FFAPlugin.named(plugin.duels().arenaRule(arena,"block-break")?Material.IRON_PICKAXE:Material.BARRIER,"§eBlock Break","§7Status: "+state(plugin.duels().arenaRule(arena,"block-break")),"§7Click to "+(plugin.duels().arenaRule(arena,"block-break")?"disable":"enable")+" block breaking."));
        inv.setItem(12,FFAPlugin.named(plugin.duels().arenaRule(arena,"block-place")?Material.BRICKS:Material.BARRIER,"§eBlock Place","§7Status: "+state(plugin.duels().arenaRule(arena,"block-place")),"§7Click to "+(plugin.duels().arenaRule(arena,"block-place")?"disable":"enable")+" block placement."));
        inv.setItem(14,FFAPlugin.named(plugin.duels().arenaRule(arena,"block-drops")?Material.COBBLESTONE:Material.DIAMOND,"§eBlock Drops","§7Status: "+state(plugin.duels().arenaRule(arena,"block-drops")),"§7Click to "+(plugin.duels().arenaRule(arena,"block-drops")?"disable":"enable")+" block drops."));
        inv.setItem(16,FFAPlugin.named(plugin.duels().arenaRule(arena,"pvp")?Material.DIAMOND_SWORD:Material.SHIELD,"§ePvP","§7Status: "+state(plugin.duels().arenaRule(arena,"pvp")),"§7Click to "+(plugin.duels().arenaRule(arena,"pvp")?"disable":"enable")+" PvP damage."));
        inv.setItem(20,FFAPlugin.named(plugin.duels().arenaRule(arena,"item-drop")?Material.HOPPER:Material.BARRIER,"§ePlayer Item Drops","§7Status: "+state(plugin.duels().arenaRule(arena,"item-drop")),"§7Controls whether players may drop items.","§7Click to "+(plugin.duels().arenaRule(arena,"item-drop")?"disable":"enable")+" item dropping."));
        inv.setItem(24,FFAPlugin.named(plugin.duels().arenaRule(arena,"explosions")?Material.END_CRYSTAL:Material.BARRIER,"§cExplosions","§7Status: "+state(plugin.duels().arenaRule(arena,"explosions")),"§7Allows crystal and other arena explosions.","§7Explosion blocks are limited to this copy.","§7Click to "+(plugin.duels().arenaRule(arena,"explosions")?"disable":"enable")+" explosions."));
        inv.setItem(28,FFAPlugin.named(plugin.duels().arenaRule(arena,"hunger")?Material.COOKED_BEEF:Material.GOLDEN_CARROT,"§eHunger Drain","§7Status: "+state(plugin.duels().arenaRule(arena,"hunger")),"§7Click to "+(plugin.duels().arenaRule(arena,"hunger")?"disable":"enable")+" hunger drain."));
        inv.setItem(30,FFAPlugin.named(Material.NAME_TAG,"§bTitle","§7Current: §f"+plugin.duels().arenaTitle(arena),"§eClick, then type new title in chat."));
        inv.setItem(32,FFAPlugin.named(Material.WRITABLE_BOOK,"§bSubtitle","§7Current: §f"+plugin.duels().arenaSubtitle(arena),"§7Use %kit% to insert selected kit.","§eClick, then type in chat."));
        inv.setItem(34,FFAPlugin.named(Material.PAPER,"§bArena lore","§7Current: §f"+plugin.duels().arenaLore(arena),"§eClick, then type new lore in chat."));inv.setItem(49,FFAPlugin.named(Material.ARROW,"§7Back to arenas"));p.openInventory(inv);}
    public void openDuelKitBinder(Player p){Inventory inv=menu(MenuType.DUEL_BIND_KITS,"",54,"§8Duel | Bind Kits");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int slot=0;slot<54;slot++)inv.setItem(slot,filler);int[] slots={10,12,14,16,19,21,23,25,28,30,32,34,37,39,41,43};int i=0;for(String kit:plugin.duels().getKitNames().stream().sorted(String.CASE_INSENSITIVE_ORDER).toList()){if(i>=slots.length)break;String arena=plugin.duels().boundArena(kit);inv.setItem(slots[i++],FFAPlugin.named(Material.CHEST,"§b"+kit,"§7Bound arena: §f"+(arena.isBlank()?"None":arena),"§eClick to choose an arena"));}if(i==0)inv.setItem(22,FFAPlugin.named(Material.BARRIER,"§cNo duel kits available"));p.openInventory(inv);}
    private void openDuelArenaBinder(Player p,String kit){Inventory inv=menu(MenuType.DUEL_BIND_ARENAS,FFAPlugin.key(kit),54,"§8Bind §b"+kit+" §8to Arena");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int slot=0;slot<54;slot++)inv.setItem(slot,filler);int[] slots={10,12,14,16,19,21,23,25,28,30,32,34,37,39,41,43};int i=0;for(String arena:plugin.duels().getArenaNames()){if(i>=slots.length)break;inv.setItem(slots[i++],FFAPlugin.named(Material.IRON_SWORD,"§e"+arena,"§7Click to bind this arena to §f"+kit));}if(i==0)inv.setItem(22,FFAPlugin.named(Material.BARRIER,"§cNo configured duel arenas"));p.openInventory(inv);}
    public void openPartyQueueMenu(Player p){if(plugin.parties().members(p.getUniqueId()).size()<2){p.sendMessage("§cCreate a party and invite members before joining the party queue.");return;}openQueueMenu(p,MenuType.PARTY_QUEUE,true);}
    private void openQueueMenu(Player p,MenuType type,boolean partyMode){
        Inventory inv=menu(type,"",54,partyMode?"§8Party FFA | Kit Selector":"§8Queue | 1v1 Kit Selector");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int slot=0;slot<54;slot++)inv.setItem(slot,filler);
        inv.setItem(49,partyMode?FFAPlugin.named(Material.BARRIER,"§cClose"):FFAPlugin.named(Material.BARRIER,"§cLeave queue","§7Cancel your current queue entry."));
        int[] slots={10,12,14,16,19,21,23,25,28,30,32,34,37,39,41,43};int i=0;
        for(String kit:plugin.duels().getKitNames().stream().sorted(String.CASE_INSENSITIVE_ORDER).toList()){
            if(i==slots.length)break;
            String display=plugin.duels().kitDescriptions().getOrDefault(kit,kit);int queued=plugin.duels().queuedPlayersForKit(kit,partyMode),playing=plugin.duels().playingPlayersForKit(kit,partyMode);
            inv.setItem(slots[i++],FFAPlugin.named(Material.DIAMOND_SWORD,"§b"+display,"§7"+(partyMode?"Party FFA":"1v1")+" Queue","§7Queued: §b"+queued,"§7Playing: §e"+playing,partyMode?"§e» Start a free-for-all with your party":"§e» Click to queue",partyMode?"§7Every party member fights every other member.":"§7Click the same kit again to leave."));
        }
        if(i==0)inv.setItem(22,FFAPlugin.named(Material.BARRIER,"§cNo duel kits available","§7Ask an admin to create one."));p.openInventory(inv);
    }
    public void openPartyMenu(Player p){
        Inventory inv=menu(MenuType.PARTIES,"",27,"§8Party | Manage");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<27;i++)inv.setItem(i,filler);
        Set<UUID> members=plugin.parties().members(p.getUniqueId());
        if(members.isEmpty())inv.setItem(13,FFAPlugin.named(Material.NAME_TAG,"§aCreate Party","§7Click to create your party."));
        else{inv.setItem(10,FFAPlugin.named(Material.DIAMOND_SWORD,"§bParty FFA","§7Start a free-for-all duel with your party."));inv.setItem(13,FFAPlugin.named(Material.PLAYER_HEAD,"§bParty Information","§7Members: §f"+members.size(),"§7Party leader: §f"+partyLeaderName(p)));inv.setItem(15,FFAPlugin.named(Material.NAME_TAG,"§eInvite Players","§7Choose an online player to invite."));}
        inv.setItem(22,FFAPlugin.named(Material.BARRIER,"§7Close"));p.openInventory(inv);
    }
    public void openPartyInvitesMenu(Player p){openPartyInvitesMenu(p,0);}
    private void openPartyInvitesMenu(Player p,int page){Inventory inv=menu(MenuType.PARTY_INVITES,"",27,"§8Party | Invitations");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<27;i++)inv.setItem(i,filler);MenuHolder holder=(MenuHolder)inv.getHolder();holder.page=page;List<PartyManager.InviteInfo> all=plugin.parties().pendingInvites(p.getUniqueId());int[] slots={10,11,12,13,14,15,16,19,20,21,22,23,24,25};int start=page*slots.length,end=Math.min(all.size(),start+slots.length);int i=0;for(PartyManager.InviteInfo invite:all.subList(Math.min(start,all.size()),end)){Player leader=Bukkit.getPlayer(invite.leader());String name=leader==null?invite.leader().toString():leader.getName();int slot=slots[i++];inv.setItem(slot,FFAPlugin.named(Material.PLAYER_HEAD,"§eInvite from §f"+name,"§7Click to join their party.","§7Expires in §f"+Math.max(0,(invite.expiresAt()-System.currentTimeMillis())/1000)+"s"));holder.inviteLeaders.put(slot,invite.leader());}if(all.isEmpty())inv.setItem(13,FFAPlugin.named(Material.BARRIER,"§cNo active party invites"));if(page>0)inv.setItem(18,FFAPlugin.named(Material.ARROW,"§ePrevious page"));if(end<all.size())inv.setItem(26,FFAPlugin.named(Material.ARROW,"§eNext page"));p.openInventory(inv);}
    public void openPartyInvitePlayersMenu(Player p){openPartyInvitePlayersMenu(p,0);}
    private void openPartyInvitePlayersMenu(Player p,int page){Inventory inv=menu(MenuType.PARTY_INVITE_PLAYERS,"",27,"§8Party | Invite Player");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<27;i++)inv.setItem(i,filler);MenuHolder holder=(MenuHolder)inv.getHolder();holder.page=page;List<? extends Player> candidates=Bukkit.getOnlinePlayers().stream().filter(target->!target.equals(p)&&plugin.parties().leader(target.getUniqueId())==null&&!plugin.inArena(target)&&!plugin.inDuel(target)&&!plugin.duels().isQueued(target)).toList();int[] slots={10,11,12,13,14,15,16,19,20,21,22,23,24,25};int start=page*slots.length,end=Math.min(candidates.size(),start+slots.length),i=0;for(Player target:candidates.subList(Math.min(start,candidates.size()),end)){int slot=slots[i++];ItemStack head=new ItemStack(Material.PLAYER_HEAD);var meta=(org.bukkit.inventory.meta.SkullMeta)head.getItemMeta();meta.setOwningPlayer(target);meta.setDisplayName("§aInvite §f"+target.getName());meta.setLore(List.of("§7Click to invite to your party."));head.setItemMeta(meta);inv.setItem(slot,head);holder.inviteTargets.put(slot,target.getUniqueId());}if(candidates.isEmpty())inv.setItem(13,FFAPlugin.named(Material.BARRIER,"§cNo available players"));if(page>0)inv.setItem(18,FFAPlugin.named(Material.ARROW,"§ePrevious page"));if(end<candidates.size())inv.setItem(26,FFAPlugin.named(Material.ARROW,"§eNext page"));p.openInventory(inv);}
    public void openPartySettingsMenu(Player p){Inventory inv=menu(MenuType.PARTY_SETTINGS,"",27,"§8Party | Settings");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<27;i++)inv.setItem(i,filler);Set<UUID> members=plugin.parties().members(p.getUniqueId());String names=members.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).map(Player::getName).reduce((a,b)->a+", "+b).orElse("None");inv.setItem(11,FFAPlugin.named(Material.BOOK,"§eParty Info","§7Members: §f"+names));inv.setItem(15,FFAPlugin.named(Material.BARRIER,"§cDisband Party","§7Disband and remove all members."));inv.setItem(22,FFAPlugin.named(Material.ARROW,"§7Close"));p.openInventory(inv);}
    public void openPartyKickMenu(Player p){openPartyKickMenu(p,0);}
    private void openPartyKickMenu(Player p,int page){Inventory inv=menu(MenuType.PARTY_KICK,"",27,"§8Party | Kick Member");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<27;i++)inv.setItem(i,filler);MenuHolder holder=(MenuHolder)inv.getHolder();holder.page=page;if(!Objects.equals(plugin.parties().leader(p.getUniqueId()),p.getUniqueId())){inv.setItem(13,FFAPlugin.named(Material.BARRIER,"§cOnly the party leader can kick."));p.openInventory(inv);return;}List<UUID> targets=plugin.parties().members(p.getUniqueId()).stream().filter(id->!id.equals(p.getUniqueId())).toList();int[] slots={10,11,12,13,14,15,16,19,20,21,22,23,24,25};int start=page*slots.length,end=Math.min(targets.size(),start+slots.length),i=0;for(UUID id:targets.subList(Math.min(start,targets.size()),end)){Player target=Bukkit.getPlayer(id);int slot=slots[i++];ItemStack head=new ItemStack(Material.PLAYER_HEAD);var meta=(org.bukkit.inventory.meta.SkullMeta)head.getItemMeta();if(target!=null)meta.setOwningPlayer(target);meta.setDisplayName("§cKick §f"+(target==null?id.toString():target.getName()));meta.setLore(List.of("§7Click to remove this member."));head.setItemMeta(meta);inv.setItem(slot,head);holder.inviteTargets.put(slot,id);}if(targets.isEmpty())inv.setItem(13,FFAPlugin.named(Material.BARRIER,"§cNo members to kick"));if(page>0)inv.setItem(18,FFAPlugin.named(Material.ARROW,"§ePrevious page"));if(end<targets.size())inv.setItem(26,FFAPlugin.named(Material.ARROW,"§eNext page"));p.openInventory(inv);}
    private String partyLeaderName(Player p){UUID id=plugin.parties().leader(p.getUniqueId());Player leader=id==null?null:Bukkit.getPlayer(id);return leader==null?"Unknown":leader.getName();}
    public void openPublicKitMenu(Player p){
        if(!plugin.isAtSpawn(p)){p.sendMessage("§cYou can only use the kit editor at spawn.");return;}
        Inventory inv=menu(MenuType.PUBLIC_KIT_SELECT,"",54,"§8Kit Editor | Select Kit");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<54;i++)inv.setItem(i,filler);
        List<String> names=new ArrayList<>();names.addAll(plugin.getKitNames());for(String name:plugin.duels().getKitNames())if(!names.stream().anyMatch(name::equalsIgnoreCase))names.add(name);names.sort(String.CASE_INSENSITIVE_ORDER);
        int[] slots={10,12,14,16,19,21,23,25,28,30,32,34,37,39,41,43};int i=0;for(String name:names){if(i>=slots.length)break;inv.setItem(slots[i++],FFAPlugin.named(Material.CHEST,"§b"+name,"§7Edit your personal version of this kit.","§eClick to open."));}
        if(i==0)inv.setItem(22,FFAPlugin.named(Material.BARRIER,"§cNo kits available"));inv.setItem(49,FFAPlugin.named(Material.RED_WOOL,"§cClose"));p.openInventory(inv);
    }
    public void openPersonalKitEditor(Player p,String kit){
        Inventory inv=menu(MenuType.PERSONAL_KIT_EDITOR,FFAPlugin.key(kit),54,"§8Personal Kit: "+kit);MenuHolder holder=(MenuHolder)inv.getHolder();
        ItemStack[] content=plugin.hasPersonalKit(p,kit)?plugin.personalKitContents(p,kit):plugin.globalKitContents(kit),armor=plugin.hasPersonalKit(p,kit)?plugin.personalKitArmor(p,kit):plugin.globalKitArmor(kit);for(int i=0;i<36;i++)inv.setItem(i,content[i]);for(int i=0;i<4;i++)inv.setItem(36+i,armor[i]);inv.setItem(40,plugin.hasPersonalKit(p,kit)?plugin.personalKitOffhand(p,kit):plugin.globalKitOffhand(kit));
        for(int i=41;i<54;i++)inv.setItem(i,FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE,"§7"));inv.setItem(45,FFAPlugin.named(Material.GREEN_WOOL,"§aSave","§7Save this personal kit for FFA and duels."));inv.setItem(49,FFAPlugin.named(Material.RED_WOOL,"§cClose","§7Close without saving."));inv.setItem(53,FFAPlugin.named(Material.YELLOW_WOOL,"§eReset Kit","§7Restore the global kit."));p.openInventory(inv);p.sendMessage("§eMove items inside the editor, then use the wool buttons.");
    }
    private ItemStack[] editorContents(Inventory inv){ItemStack[] out=new ItemStack[41];for(int i=0;i<41;i++){ItemStack item=inv.getItem(i);out[i]=item==null?null:item.clone();}return out;}
    public void openSpawnManager(Player p){Inventory inv=menu(MenuType.SPAWN_MANAGER,"",27,"§8Spawn Protection Manager");ItemStack filler=FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," ");for(int i=0;i<27;i++)inv.setItem(i,filler);boolean enabled=plugin.spawnProtectionEnabled();inv.setItem(11,FFAPlugin.named(enabled?Material.LIME_WOOL:Material.RED_WOOL,"§eSpawn Protection: "+(enabled?"§aON":"§cOFF"),"§7Click to toggle block/PvP protection."));inv.setItem(13,FFAPlugin.named(Material.COMPASS,"§bRadius: §f"+plugin.spawnProtectionRadius(),"§7Left-click: +4 blocks","§7Right-click: -4 blocks"));inv.setItem(15,FFAPlugin.named(Material.BARRIER,"§cClose"));p.openInventory(inv);}
    public void openKitEditor(Player p,String kit){
        Inventory inv=menu(MenuType.KIT_EDITOR,FFAPlugin.key(kit),54,"§8Edit kit: "+kit);
        ItemStack[] content=plugin.kitContents(kit),armor=plugin.kitArmor(kit);
        for(int i=0;i<36;i++)inv.setItem(i,content[i]);for(int i=0;i<4;i++)inv.setItem(36+i,armor[i]);inv.setItem(40,plugin.kitOffhand(kit));
        for(int i=41;i<54;i++)inv.setItem(i,FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE,"§7Reserved"));
        p.openInventory(inv);p.sendMessage("§eEdit the first 41 slots. Changes are saved when you close the menu.");
    }
    private boolean isNamed(ItemStack item,String name){if(item==null||!item.hasItemMeta())return false;return ChatColor.stripColor(Objects.toString(item.getItemMeta().getDisplayName(),"")).equalsIgnoreCase(name);}

    @EventHandler public void onArenaTextEdit(org.bukkit.event.player.AsyncPlayerChatEvent e){String[] edit=arenaTextEdits.remove(e.getPlayer().getUniqueId());if(edit==null)return;e.setCancelled(true);String value=e.getMessage();if(value.equalsIgnoreCase("cancel")){e.getPlayer().sendMessage("§7Arena text edit cancelled.");return;}Bukkit.getScheduler().runTask(plugin,()->{try{plugin.duels().setArenaText(edit[0],edit[1],value);e.getPlayer().sendMessage("§aUpdated arena "+edit[1]+".");openDuelArenaSettings(e.getPlayer(),edit[0]);}catch(Exception ex){e.getPlayer().sendMessage("§cCould not save arena text: "+ex.getMessage());}});}
    @EventHandler public void onJoin(PlayerJoinEvent e){Player p=e.getPlayer();plugin.duels().handleJoin(p);plugin.leaveArena(p);var spawn=plugin.getSpawn();if(spawn!=null)p.teleport(spawn);plugin.giveLobbyItems(p);plugin.applyPreferences(p);plugin.refreshScoreboards();}
    @EventHandler public void onQuit(PlayerQuitEvent e){plugin.duels().handleQuit(e.getPlayer());plugin.parties().handleQuit(e.getPlayer());plugin.leaveArena(e.getPlayer());plugin.refreshScoreboards();}
    @EventHandler public void onRespawn(PlayerRespawnEvent e){if(plugin.duels().handleRespawn(e))return;var spawn=plugin.getSpawn();if(spawn!=null)e.setRespawnLocation(spawn);Bukkit.getScheduler().runTask(plugin,()->{Player p=e.getPlayer();plugin.duels().handleSpawn(p);plugin.leaveArena(p);plugin.giveLobbyItems(p);plugin.applyPreferences(p);});}
    @EventHandler public void onDeath(PlayerDeathEvent e){Player p=e.getEntity();if(plugin.inDuel(p)){e.getDrops().clear();e.setDroppedExp(0);plugin.duels().markDirectSpawnDeath(p);plugin.duels().handleDeath(p);}else if(plugin.inArena(p)){plugin.recordArenaDeath(p,p.getKiller());e.getDrops().clear();e.setDroppedExp(0);plugin.leaveArena(p);}Bukkit.getScheduler().runTask(plugin,()->{if(p.isOnline()&&p.isDead())p.spigot().respawn();});}

    @EventHandler public void onLobbyItem(PlayerInteractEvent e){Player p=e.getPlayer();if(plugin.inArena(p)||plugin.inDuel(p))return;ItemStack item=e.getItem();if(item==null)return;if(plugin.parties().leader(p.getUniqueId())!=null&&!(isNamed(item,"Party Queue")||isNamed(item,"Invite Player")||isNamed(item,"Kick Player")||isNamed(item,"Leave Party")||isNamed(item,"Party Info"))){e.setCancelled(true);p.sendMessage("§cOnly party lobby items can be used while you are in a party.");return;}
        if(isNamed(item,"FreeForAll")){e.setCancelled(true);openArenaMenu(p);}
        else if(isNamed(item,"Duels")){e.setCancelled(true);openDuelMenu(p);}
        else if(isNamed(item,"Party")){e.setCancelled(true);openPartyMenu(p);}
        else if(isNamed(item,"Party Queue")){e.setCancelled(true);openPartyQueueMenu(p);}
        else if(isNamed(item,"Party Invites")){e.setCancelled(true);openPartyInvitesMenu(p);}
        else if(isNamed(item,"Invite Player")){e.setCancelled(true);openPartyInvitePlayersMenu(p);}
        else if(isNamed(item,"Party Info")){e.setCancelled(true);openPartySettingsMenu(p);}
        else if(isNamed(item,"Leave Party")){e.setCancelled(true);plugin.parties().leave(p);plugin.giveLobbyItems(p);}
        else if(isNamed(item,"Kick Player")){e.setCancelled(true);openPartyKickMenu(p);}
        else if(isNamed(item,"Totem Practice")){e.setCancelled(true);openTotemPractice(p);}
        else if(isNamed(item,"Player Stats")){e.setCancelled(true);openStats(p);}
        else if(isNamed(item,"Kit Editor")){e.setCancelled(true);openPublicKitMenu(p);}
        else if(isNamed(item,"Settings")){e.setCancelled(true);openSettings(p);}
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=false)
    public void onWandRightClick(PlayerInteractEvent e){
        if(e.getHand()!=EquipmentSlot.HAND||e.getAction()!=Action.RIGHT_CLICK_BLOCK||e.getClickedBlock()==null)return;
        if(plugin.duels().isWand(e.getPlayer().getInventory().getItemInMainHand())){
            if(plugin.duels().setSelection(e.getPlayer(),2,e.getClickedBlock().getLocation())){e.setCancelled(true);e.getPlayer().sendMessage("§dDuel wand pos2 set.");}
            return;
        }
        if(!plugin.isWand(e.getPlayer().getInventory().getItemInMainHand()))return;
        if(plugin.setWandPos(e.getPlayer(),2,e.getClickedBlock().getLocation())){
            e.setCancelled(true);e.getPlayer().sendMessage("wand pos2 set");
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=false)
    public void onWandLeftClick(BlockDamageEvent e){
        if(plugin.duels().isWand(e.getPlayer().getInventory().getItemInMainHand())){
            if(plugin.duels().setSelection(e.getPlayer(),1,e.getBlock().getLocation())){e.setCancelled(true);e.getPlayer().sendMessage("§dDuel wand pos1 set.");}
            return;
        }
        if(!plugin.isWand(e.getPlayer().getInventory().getItemInMainHand()))return;
        if(plugin.setWandPos(e.getPlayer(),1,e.getBlock().getLocation())){
            e.setCancelled(true);e.getPlayer().sendMessage("wand pos1 set");
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=false)
    public void onWandBreakFallback(BlockBreakEvent e){
        if(plugin.duels().isWand(e.getPlayer().getInventory().getItemInMainHand())){
            if(plugin.duels().setSelection(e.getPlayer(),1,e.getBlock().getLocation())){e.setCancelled(true);e.getPlayer().sendMessage("§dDuel wand pos1 set.");}
            return;
        }
        if(!plugin.isWand(e.getPlayer().getInventory().getItemInMainHand()))return;
        if(plugin.setWandPos(e.getPlayer(),1,e.getBlock().getLocation())){
            e.setCancelled(true);e.getPlayer().sendMessage("wand pos1 set");
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void onDuelWaitingFallDamage(EntityDamageEvent e){if(e.getEntity() instanceof Player p&&e.getCause()==EntityDamageEvent.DamageCause.FALL&&plugin.duels().isInWaitingSpawnProtection(p.getLocation()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=false) public void onSpawnBlockBreak(BlockBreakEvent e){if((!plugin.inArena(e.getPlayer())&&!plugin.inDuel(e.getPlayer())&&plugin.isInSpawnProtection(e.getBlock().getLocation()))||plugin.duels().isInWaitingSpawnProtection(e.getBlock().getLocation()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=false) public void onSpawnBlockPlace(org.bukkit.event.block.BlockPlaceEvent e){if((!plugin.inArena(e.getPlayer())&&!plugin.inDuel(e.getPlayer())&&plugin.isInSpawnProtection(e.getBlockPlaced().getLocation()))||plugin.duels().isInWaitingSpawnProtection(e.getBlockPlaced().getLocation()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=false) public void onSpawnBucketEmpty(org.bukkit.event.player.PlayerBucketEmptyEvent e){if((!plugin.inArena(e.getPlayer())&&!plugin.inDuel(e.getPlayer())&&plugin.isInSpawnProtection(e.getBlock().getLocation()))||plugin.duels().isInWaitingSpawnProtection(e.getBlock().getLocation()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=false) public void onSpawnBucketFill(org.bukkit.event.player.PlayerBucketFillEvent e){if((!plugin.inArena(e.getPlayer())&&!plugin.inDuel(e.getPlayer())&&plugin.isInSpawnProtection(e.getBlock().getLocation()))||plugin.duels().isInWaitingSpawnProtection(e.getBlock().getLocation()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=false) public void onSpawnEntityExplode(org.bukkit.event.entity.EntityExplodeEvent e){if((plugin.isInSpawnProtection(e.getLocation())||plugin.duels().isInWaitingSpawnProtection(e.getLocation())))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=false) public void onSpawnBlockExplode(org.bukkit.event.block.BlockExplodeEvent e){if((plugin.isInSpawnProtection(e.getBlock().getLocation())||plugin.duels().isInWaitingSpawnProtection(e.getBlock().getLocation())))e.setCancelled(true);}

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void onDuelBlockBreak(BlockBreakEvent e){if(plugin.duels().isArenaBlock(e.getPlayer(),e.getBlock())){String arena=plugin.duels().matchArena(e.getPlayer());if(!plugin.duels().arenaRule(arena,"block-break"))e.setCancelled(true);else e.setDropItems(plugin.duels().arenaRule(arena,"block-drops"));}else if(plugin.inDuel(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void onDuelBlockPlace(org.bukkit.event.block.BlockPlaceEvent e){if(plugin.inDuel(e.getPlayer())){String arena=plugin.duels().matchArena(e.getPlayer());if(!plugin.duels().isArenaBlock(e.getPlayer(),e.getBlockPlaced())||!plugin.duels().arenaRule(arena,"block-place"))e.setCancelled(true);}}
    @EventHandler public void onInventoryClick(InventoryClickEvent e){if(!(e.getWhoClicked() instanceof Player p))return;if(!plugin.inArena(p)&&!plugin.inDuel(p)){ItemStack current=e.getCurrentItem(),cursor=e.getCursor();int hotbar=e.getHotbarButton();ItemStack hotbarItem=hotbar>=0&&hotbar<9?p.getInventory().getItem(hotbar):null;if(isLobbyItem(current)||isLobbyItem(cursor)||isLobbyItem(hotbarItem)){e.setCancelled(true);return;}}Inventory top=e.getView().getTopInventory();if(!(top.getHolder() instanceof MenuHolder holder))return;
        if(holder.type==MenuType.PERSONAL_KIT_EDITOR){
            if(e.getRawSlot()>=41&&e.getRawSlot()<54){e.setCancelled(true);if(e.getRawSlot()==45){plugin.savePersonalKit(p,holder.data,editorContents(top));holder.personalSaved=true;p.sendMessage("§aPersonal kit saved for FFA and duels.");p.closeInventory();}else if(e.getRawSlot()==49){p.closeInventory();}else if(e.getRawSlot()==53){ItemStack[] content=plugin.globalKitContents(holder.data),armor=plugin.globalKitArmor(holder.data);for(int i=0;i<36;i++)top.setItem(i,content[i]);for(int i=0;i<4;i++)top.setItem(36+i,armor[i]);top.setItem(40,plugin.globalKitOffhand(holder.data));p.sendMessage("§ePersonal kit reset to the global kit. Save to keep it.");}return;}
            if(e.getRawSlot()>=top.getSize()||e.isShiftClick()||e.getClick()==ClickType.NUMBER_KEY||e.getClick()==ClickType.SWAP_OFFHAND||e.getClick()==ClickType.DROP||e.getClick()==ClickType.CONTROL_DROP)e.setCancelled(true);return;
        }
        if(holder.type==MenuType.KIT_EDITOR){if(e.isShiftClick()||e.getRawSlot()>=41&&e.getRawSlot()<54){e.setCancelled(true);}return;}
        e.setCancelled(true);if(e.getRawSlot()<0||e.getRawSlot()>=top.getSize())return;ItemStack clicked=e.getCurrentItem();if(clicked==null||clicked.getType()==Material.AIR)return;
        switch(holder.type){
            case DUELS->{if(e.getRawSlot()==49){if(plugin.duels().isQueued(p,false))plugin.duels().leaveQueue(p);else p.sendMessage("§7You are not in the 1v1 queue.");p.closeInventory();}else{String kit=ChatColor.stripColor(Objects.toString(clicked.getItemMeta()==null?"":clicked.getItemMeta().getDisplayName(),""));if(plugin.duels().hasKit(kit)){plugin.duels().toggleSoloQueue(p,kit);p.closeInventory();if(plugin.duels().isQueued(p,false))p.sendTitle("§eQueued","§7Waiting for an opponent",0,40,10);}}}
            case DUEL_ARENA_LIST->{String arena=ChatColor.stripColor(Objects.toString(clicked.getItemMeta()==null?"":clicked.getItemMeta().getDisplayName(),""));if(plugin.duels().getArenaNames().stream().anyMatch(arena::equalsIgnoreCase))openDuelArenaSettings(p,arena);}
            case DUEL_ARENA_SETTINGS->{String arena=holder.data;String field=switch(e.getRawSlot()){case 10->"block-break";case 12->"block-place";case 14->"block-drops";case 16->"pvp";case 20->"item-drop";case 24->"explosions";case 28->"hunger";case 30->"title";case 32->"subtitle";case 34->"lore";default->null;};if(e.getRawSlot()==49){openDuelArenaManager(p);}else if(field!=null){if(Set.of("block-break","block-place","block-drops","pvp","item-drop","explosions","hunger").contains(field)){plugin.duels().toggleArenaRule(arena,field);openDuelArenaSettings(p,arena);}else{arenaTextEdits.put(p.getUniqueId(),new String[]{arena,field});p.closeInventory();p.sendMessage("§eType the new "+field+" in chat. Use %kit% in the subtitle. Type cancel to abort.");}}}
            case DUEL_BIND_KITS->{String kit=ChatColor.stripColor(Objects.toString(clicked.getItemMeta()==null?"":clicked.getItemMeta().getDisplayName(),""));if(plugin.duels().hasKit(kit))openDuelArenaBinder(p,kit);}
            case DUEL_BIND_ARENAS->{String arena=ChatColor.stripColor(Objects.toString(clicked.getItemMeta()==null?"":clicked.getItemMeta().getDisplayName(),""));try{plugin.duels().bindKitArena(holder.data,arena);p.sendMessage("§aBound duel kit §f"+holder.data+" §ato arena §f"+arena+"§a.");openDuelKitBinder(p);}catch(IllegalArgumentException ex){p.sendMessage("§cCould not bind kit: "+ex.getMessage());}}
            case PARTY_QUEUE->{if(e.getRawSlot()==49)p.closeInventory();else{String kit=ChatColor.stripColor(Objects.toString(clicked.getItemMeta()==null?"":clicked.getItemMeta().getDisplayName(),""));if(plugin.duels().hasKit(kit)){p.closeInventory();plugin.duels().togglePartyQueue(p,new ArrayList<>(plugin.parties().members(p.getUniqueId())),kit);}}}
            case PARTIES->{Set<UUID> members=plugin.parties().members(p.getUniqueId());if(e.getRawSlot()==13&&members.isEmpty()){plugin.parties().create(p);openPartyMenu(p);}else if(e.getRawSlot()==13&&!members.isEmpty()){p.sendMessage("§eParty members: §f"+members.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).map(Player::getName).reduce((a,b)->a+", "+b).orElse("None"));}else if(e.getRawSlot()==10&&!members.isEmpty())openPartyQueueMenu(p);else if(e.getRawSlot()==15&&!members.isEmpty())openPartyInvitePlayersMenu(p);else if(e.getRawSlot()==22)p.closeInventory();}
            case PARTY_INVITES->{if(e.getRawSlot()==18&&holder.page>0)openPartyInvitesMenu(p,holder.page-1);else if(e.getRawSlot()==26)openPartyInvitesMenu(p,holder.page+1);else{UUID leader=holder.inviteLeaders.get(e.getRawSlot());if(leader!=null){if(plugin.parties().accept(p,leader)){p.closeInventory();openPartyMenu(p);}else openPartyInvitesMenu(p,holder.page);}}}
            case PARTY_INVITE_PLAYERS->{if(e.getRawSlot()==18&&holder.page>0)openPartyInvitePlayersMenu(p,holder.page-1);else if(e.getRawSlot()==26)openPartyInvitePlayersMenu(p,holder.page+1);else{UUID targetId=holder.inviteTargets.get(e.getRawSlot());if(targetId!=null){Player target=Bukkit.getPlayer(targetId);if(target!=null)plugin.parties().invite(p,target);p.closeInventory();}}}
            case PARTY_SETTINGS->{if(e.getRawSlot()==11){Set<UUID> members=plugin.parties().members(p.getUniqueId());p.sendMessage("§eParty members: §f"+members.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).map(Player::getName).reduce((a,b)->a+", "+b).orElse("None"));}else if(e.getRawSlot()==15){if(Objects.equals(plugin.parties().leader(p.getUniqueId()),p.getUniqueId())){if(plugin.duels().isQueued(p))plugin.duels().leaveQueue(p);plugin.parties().leave(p);}else p.sendMessage("§cOnly the party leader can disband the party.");p.closeInventory();}}
            case PARTY_KICK->{if(e.getRawSlot()==18&&holder.page>0)openPartyKickMenu(p,holder.page-1);else if(e.getRawSlot()==26)openPartyKickMenu(p,holder.page+1);else{UUID target=holder.inviteTargets.get(e.getRawSlot());if(target!=null){plugin.parties().kick(p,target);openPartyKickMenu(p,holder.page);}}}
            case ARENAS->{String name=ChatColor.stripColor(clicked.getItemMeta()==null?"":Objects.toString(clicked.getItemMeta().getDisplayName(),""));if(plugin.hasArena(name))plugin.joinArena(p,name);}
            case TOTEM_PRACTICE->{if(e.getRawSlot()==holder.targetSlot&&clicked.getType()==Material.TOTEM_OF_UNDYING){int previous=holder.targetSlot;int next;do{next=random.nextInt(27);}while(next==previous);holder.score++;top.setItem(previous,FFAPlugin.named(Material.GRAY_STAINED_GLASS_PANE," "));holder.targetSlot=next;top.setItem(next,totemTarget(holder.score));p.playSound(p.getLocation(),org.bukkit.Sound.UI_BUTTON_CLICK,0.7f,1.6f);}}
            case SETTINGS->{if(e.getRawSlot()==11){plugin.setPreference(p,"scoreboard",!plugin.preference(p,"scoreboard"));openSettings(p);}else if(e.getRawSlot()==15){plugin.setPreference(p,"showPlayers",!plugin.preference(p,"showPlayers"));openSettings(p);}else if(e.getRawSlot()==22)p.closeInventory();}
            case PLAYER_STATS->{if(e.getRawSlot()==22)p.closeInventory();}
            case PUBLIC_KIT_SELECT->{if(e.getRawSlot()==49){p.closeInventory();}else{String kit=ChatColor.stripColor(Objects.toString(clicked.getItemMeta()==null?"":clicked.getItemMeta().getDisplayName(),""));if(plugin.hasKit(kit)||plugin.duels().hasKit(kit))openPersonalKitEditor(p,kit);}}
            case SPAWN_MANAGER->{if(e.getRawSlot()==11){plugin.setSpawnProtectionEnabled(!plugin.spawnProtectionEnabled());openSpawnManager(p);}else if(e.getRawSlot()==13){int delta=e.isLeftClick()?4:-4;plugin.setSpawnProtectionRadius(plugin.spawnProtectionRadius()+delta);openSpawnManager(p);}else if(e.getRawSlot()==15)p.closeInventory();}
            case KIT_SELECT->{if(plugin.parties().leader(p.getUniqueId())!=null){p.closeInventory();p.sendMessage("§cLeave your party before using FFA kits.");break;}String name=ChatColor.stripColor(Objects.toString(clicked.getItemMeta().getDisplayName(),""));if(plugin.hasKit(name)){plugin.giveKit(p,name);p.closeInventory();p.sendMessage("§aClaimed kit §f"+name+"§a.");}}
            default -> { }
        }
    }
    @EventHandler public void onInventoryDrag(InventoryDragEvent e){if(e.getWhoClicked() instanceof Player p&&!plugin.inArena(p)&&!plugin.inDuel(p)&&isLobbyItem(e.getOldCursor())){e.setCancelled(true);return;}if(e.getView().getTopInventory().getHolder() instanceof MenuHolder h&&h.type==MenuType.PERSONAL_KIT_EDITOR){if(e.getRawSlots().stream().anyMatch(slot->slot>=41||slot>=e.getView().getTopInventory().getSize()))e.setCancelled(true);}else if(e.getView().getTopInventory().getHolder() instanceof MenuHolder h&&h.type!=MenuType.KIT_EDITOR)e.setCancelled(true);else if(e.getView().getTopInventory().getHolder() instanceof MenuHolder h&&h.type==MenuType.KIT_EDITOR&&e.getRawSlots().stream().anyMatch(s->s>=41&&s<54))e.setCancelled(true);}
    @EventHandler public void onInventoryClose(InventoryCloseEvent e){if(!(e.getInventory().getHolder() instanceof MenuHolder h))return;if(h.type==MenuType.PERSONAL_KIT_EDITOR)return;if(h.type!=MenuType.KIT_EDITOR)return;ItemStack[] contents=new ItemStack[41];for(int i=0;i<41;i++){ItemStack it=e.getInventory().getItem(i);contents[i]=it==null?null:it.clone();}plugin.saveEditedKit(h.data,contents);e.getPlayer().sendMessage("§aKit changes saved globally.");}
    @EventHandler public void onDrop(PlayerDropItemEvent e){Player p=e.getPlayer();if(plugin.inDuel(p)){String arena=plugin.duels().matchArena(p);if(!plugin.duels().arenaRule(arena,"item-drop"))e.setCancelled(true);return;}if(!plugin.inArena(p)&&isLobbyItem(e.getItemDrop().getItemStack()))e.setCancelled(true);}
    @EventHandler public void onLobbyHandSwap(PlayerSwapHandItemsEvent e){Player p=e.getPlayer();if(!plugin.inArena(p)&&!plugin.inDuel(p)&&(isLobbyItem(e.getMainHandItem())||isLobbyItem(e.getOffHandItem())))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void onDuelCrystalPlace(PlayerInteractEvent e){Player p=e.getPlayer();if(!plugin.inDuel(p)||e.getAction()!=Action.RIGHT_CLICK_BLOCK||e.getItem()==null||e.getItem().getType()!=Material.END_CRYSTAL||e.getClickedBlock()==null)return;org.bukkit.Location target=e.getClickedBlock().getRelative(org.bukkit.block.BlockFace.UP).getLocation().add(0.5,0,0.5);if(!plugin.duels().isDuelArenaLocation(target)||!plugin.duels().explosionsAllowedAt(target))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void onDuelEntityExplosion(org.bukkit.event.entity.EntityExplodeEvent e){org.bukkit.Location origin=e.getLocation();if(!plugin.duels().isDuelArenaLocation(origin))return;if(!plugin.duels().explosionsAllowedAt(origin)){e.setCancelled(true);return;}e.blockList().removeIf(block->!plugin.duels().explosionBlockInside(origin,block));}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void onDuelBlockExplosion(org.bukkit.event.block.BlockExplodeEvent e){org.bukkit.Location origin=e.getBlock().getLocation();if(!plugin.duels().isDuelArenaLocation(origin))return;if(!plugin.duels().explosionsAllowedAt(origin)){e.setCancelled(true);return;}e.blockList().removeIf(block->!plugin.duels().explosionBlockInside(origin,block));}
    @EventHandler(priority=EventPriority.HIGHEST)
    public void onCommandDuringDuel(PlayerCommandPreprocessEvent e){if(!plugin.inDuel(e.getPlayer()))return;String command=e.getMessage().trim().toLowerCase(Locale.ROOT);if(command.matches("^/(?:duel|duels) (?:leave|quit)(?:\\s.*)?$"))return;e.setCancelled(true);e.getPlayer().sendMessage("§cCommands are disabled during duels. Use /duel leave to forfeit.");}
    private boolean isLobbyItem(ItemStack i){return isNamed(i,"Kit Editor")||isNamed(i,"FreeForAll")||isNamed(i,"Duels")||isNamed(i,"Party")||isNamed(i,"Party Queue")||isNamed(i,"Party Invites")||isNamed(i,"Invite Player")||isNamed(i,"Party Info")||isNamed(i,"Leave Party")||isNamed(i,"Kick Player")||isNamed(i,"Totem Practice")||isNamed(i,"Player Stats")||isNamed(i,"Settings");}
    @EventHandler public void onHunger(org.bukkit.event.entity.EntityExhaustionEvent e){if(e.getEntity() instanceof Player p&&plugin.inDuel(p)&&!plugin.duels().arenaRule(plugin.duels().matchArena(p),"hunger"))e.setCancelled(true);}
    @EventHandler public void onDamage(EntityDamageByEntityEvent e){Player victim=e.getEntity() instanceof Player p?p:null;Player attacker=null;
        if(e.getDamager() instanceof Player p)attacker=p;else if(e.getDamager() instanceof Projectile projectile){ProjectileSource source=projectile.getShooter();if(source instanceof Player p)attacker=p;}
        if((victim!=null&&(plugin.isInSpawnProtection(victim.getLocation())||plugin.duels().isInWaitingSpawnProtection(victim.getLocation())))||(attacker!=null&&(plugin.isInSpawnProtection(attacker.getLocation())||plugin.duels().isInWaitingSpawnProtection(attacker.getLocation())))){e.setCancelled(true);return;}
        if(e.getEntity() instanceof org.bukkit.entity.EnderCrystal crystal&&attacker!=null&&plugin.inDuel(attacker)){if(!plugin.duels().canHitCrystal(attacker,crystal))e.setCancelled(true);return;}
        if(victim!=null&&plugin.inDuel(victim)){if(e.getDamager() instanceof org.bukkit.entity.EnderCrystal crystal&&!plugin.duels().canCrystalDamage(victim,crystal))e.setCancelled(true);if(attacker!=null&&!plugin.duels().canDamage(attacker,victim))e.setCancelled(true);return;}
        if(attacker!=null&&plugin.inDuel(attacker)){e.setCancelled(true);return;}
        if(victim!=null&&(plugin.inArena(victim)&&plugin.isProtected(victim)||attacker!=null&&(plugin.inArena(attacker)&&plugin.isProtected(attacker)))){e.setCancelled(true);return;}
        if(victim!=null&&attacker!=null&&(!plugin.inArena(victim)||!plugin.inArena(attacker)))e.setCancelled(true);
    }
}
