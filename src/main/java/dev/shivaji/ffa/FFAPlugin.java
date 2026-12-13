package dev.shivaji.ffa;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.Deflater;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class FFAPlugin extends JavaPlugin {
    private static final int REGION_MAX_BLOCKS_PER_TICK = 32768;
    private static final long REGION_TIME_BUDGET_NANOS = 8_000_000L;
    private YamlConfiguration arenas, kits, players, regens, regenSave;
    private File arenasFile, kitsFile, playersFile, regensFile, regenSaveFile, regenDir;
    private final Set<UUID> arenaPlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, String> activeArenas = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> countdowns = new ConcurrentHashMap<>();
    private final Map<String, BukkitTask> regenTasks = new ConcurrentHashMap<>();
    private final Map<String, BukkitTask> regionOperations = new ConcurrentHashMap<>();
    private final Map<String, Closeable> regionStreams = new ConcurrentHashMap<>();
    private final Map<UUID, Location[]> wandSelections = new ConcurrentHashMap<>();
    private final Map<String,String> statIcons = new HashMap<>();
    private FfaListener listener;
    private DuelManager duelManager;
    private PartyManager partyManager;

    @Override public void onEnable() {
        getDataFolder().mkdirs();
        reloadConfig();
        getConfig().addDefault("server-name", "YOUR SERVER");
        getConfig().addDefault("server-address", "play.example.net");
        List<String> scoreboardLines=List.of(
                "<dark_gray>━━━━━━━━━━━━━━━━",
                "<#62e4fe><bold>%emoji_player%</bold></#62e4fe> <white>%player%</white>",
                "<#5AE36C><bold>%emoji_players%</bold></#5AE36C> <white>Players</white> <#5AE36C>%online%</#5AE36C>",
                "<#ffb347><bold>%emoji_rank%</bold></#ffb347> <white>Rank</white> <#ffb347>%rank%</#ffb347>",
                "<#62e4fe><bold>%emoji_elo%</bold></#62e4fe> <white>Elo</white> <#62e4fe>%elo%</#62e4fe>",
                "<#ff6b6b><bold>%emoji_kills%</bold></#ff6b6b> <white>Kills</white> <#ff6b6b>%kills%</#ff6b6b>",
                "<#ff6b6b><bold>%emoji_deaths%</bold></#ff6b6b> <white>Deaths</white> <#ff6b6b>%deaths%</#ff6b6b>",
                "<#c77dff><bold>%emoji_kd%</bold></#c77dff> <white>K/D</white> <#c77dff>%kd%</#c77dff>",
                "<#62e4fe><bold>%emoji_streak%</bold></#62e4fe> <white>Streak</white> <#62e4fe>%streak%</#62e4fe>",
                "<#ffb347><bold>%emoji_best_streak%</bold></#ffb347> <white>Best streak</white> <#ffb347>%best_streak%</#ffb347>",
                "<dark_gray>━━━━━━━━━━━━━━━━",
                "<#62e4fe>%server_address%</#62e4fe>");
        List<String> tabHeader=List.of("","<#62e4fe><bold>%server_name%</bold></#62e4fe>","<gray>PRACTICE</gray>","","<white>PLAYER:</white> <#62e4fe>%player%</#62e4fe>");
        List<String> tabFooter=List.of("","<#5AE36C>●</#5AE36C> <gray>Displaying</gray> <white>%mode%</white>","<#62e4fe>⌂ %server_address%</#62e4fe>","");
        getConfig().addDefault("scoreboard.title", "<#62e4fe><bold>%server_name%</bold></#62e4fe>");
        getConfig().addDefault("spawn-protection.enabled", true);
        getConfig().addDefault("spawn-protection.radius", 32);
        getConfig().addDefault("scoreboard.lines", scoreboardLines);
        getConfig().addDefault("tab.header", tabHeader);
        getConfig().addDefault("tab.footer", tabFooter);
        migrateVisualDefaults(scoreboardLines,tabHeader,tabFooter);
        getConfig().options().copyDefaults(true);
        saveConfig();
        initializeStatIcons();
        arenasFile = new File(getDataFolder(), "arenas.yml");
        kitsFile = new File(getDataFolder(), "kits.yml");
        playersFile = new File(getDataFolder(), "players.yml");
        regensFile = new File(getDataFolder(), "regens.yml");
        regenSaveFile = new File(getDataFolder(), "regensave.yml");
        regenDir = new File(getDataFolder(), "regens");
        regenDir.mkdirs();
        arenas = YamlConfiguration.loadConfiguration(arenasFile);
        kits = YamlConfiguration.loadConfiguration(kitsFile);
        players = YamlConfiguration.loadConfiguration(playersFile);
        regens = YamlConfiguration.loadConfiguration(regensFile);
        if (!regenSaveFile.exists()) saveResource("regensave.yml", false);
        regenSave = YamlConfiguration.loadConfiguration(regenSaveFile);
        migrateLegacySnapshots();
        migrateLegacyRegenIntervals();

        duelManager = new DuelManager(this);
        partyManager = new PartyManager(this);
        FfaCommand ffaCommand = new FfaCommand(this);
        DuelCommand duelCommand = new DuelCommand(this);
        DuelAdminCommand duelAdminCommand = new DuelAdminCommand(this);
        getCommand("duel").setExecutor(duelCommand);
        getCommand("duel").setTabCompleter(duelCommand);
        getCommand("party").setExecutor(duelCommand);
        getCommand("party").setTabCompleter(duelCommand);
        getCommand("dueladmin").setExecutor(duelAdminCommand);
        getCommand("dueladmin").setTabCompleter(duelAdminCommand);
        getCommand("ffa").setExecutor(ffaCommand);
        getCommand("ffa").setTabCompleter(ffaCommand);
        getCommand("totempractice").setExecutor(ffaCommand);
        getCommand("settings").setExecutor(ffaCommand);
        getCommand("stats").setExecutor(ffaCommand);
        getCommand("spawn").setExecutor((sender, command, label, args) -> {
            if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
            goToSpawn(p);
            return true;
        });
        getCommand("kiteditor").setExecutor((sender, command, label, args) -> { if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; } if (!isAtSpawn(p)) { p.sendMessage("§cYou can only use the kit editor at spawn."); return true; } listener.openPublicKitMenu(p); return true; });
        getCommand("spawnmanager").setExecutor((sender, command, label, args) -> { if (!sender.hasPermission("ffa.admin")) { sender.sendMessage("§cYou need ffa.admin permission."); return true; } if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; } listener.openSpawnManager(p); return true; });
        getCommand("ffareload").setExecutor((sender, command, label, args) -> {if(!sender.hasPermission("shivajiffa.reload")){sender.sendMessage("§cYou need shivajiffa.reload permission.");return true;}requestPluginReload(sender);return true;});
        listener = new FfaListener(this);
        Bukkit.getPluginManager().registerEvents(listener, this);
        for (String key : regens.getKeys(false)) {
            long seconds = regens.getLong(key + ".intervalSeconds", 0);
            if (seconds > 0 && hasRegenSnapshot(key)) scheduleRegeneration(key, seconds);
            else if (seconds > 0) getLogger().warning("Skipped regeneration timer for " + key + ": no snapshot in regensave.yml; run /ffa regencreate " + key);
        }
        for(Player online:Bukkit.getOnlinePlayers()){giveLobbyItems(online);applyPreferences(online);}
        refreshScoreboards();
        Bukkit.getScheduler().runTaskTimer(this, this::refreshScoreboards, 20L, 20L);
        getLogger().info("FFA enabled. Arenas: " + getArenaNames().size());
    }

    public void requestPluginReload(org.bukkit.command.CommandSender sender){sender.sendMessage("§eShivajiFFA is reloading; live queues and party invites will reset.");Bukkit.getScheduler().runTaskLater(this,()->{try{if(duelManager!=null)duelManager.shutdown();Location lobby=getSpawn();for(Player player:Bukkit.getOnlinePlayers()){leaveArena(player);if(lobby!=null)player.teleport(lobby);giveLobbyItems(player);applyPreferences(player);}org.bukkit.plugin.PluginManager manager=Bukkit.getPluginManager();manager.disablePlugin(this);manager.enablePlugin(this);sender.sendMessage("§aShivajiFFA reload complete.");}catch(Throwable ex){getLogger().severe("ShivajiFFA reload failed: "+ex.getMessage());sender.sendMessage("§cShivajiFFA reload failed; check the server console.");}},1L);}

    @Override public void onDisable() {
        if(duelManager!=null)duelManager.shutdown();
        countdowns.values().forEach(BukkitTask::cancel);
        regenTasks.values().forEach(BukkitTask::cancel);
        regionOperations.values().forEach(BukkitTask::cancel);
        regionStreams.values().forEach(stream -> { try { stream.close(); } catch (IOException ignored) { } });
        for(String key:regionOperations.keySet())try{Files.deleteIfExists(new File(regenFile(key).getPath()+".tmp").toPath());}catch(IOException ignored){}
        saveAll();
    }

    private void migrateVisualDefaults(List<String> scoreboardLines,List<String> tabHeader,List<String> tabFooter){
        String oldTitle="<gradient:#ff8a00:#ffe36e><bold>%server_name%</bold></gradient>";
        if(oldTitle.equals(getConfig().getString("scoreboard.title")))getConfig().set("scoreboard.title","<#62e4fe><bold>%server_name%</bold></#62e4fe>");
        List<String> oldLines=List.of("<dark_gray>━━━━━━━━━━━━━━━━","%emoji_player% <white>%player%</white>","%emoji_players% <gray>Players:</gray> <green>%online%</green>","%emoji_rank% <gray>Rank:</gray> <aqua>%rank%</aqua>","%emoji_elo% <gray>ELO:</gray> <yellow>%elo%</yellow>","%emoji_kills% <gray>Kills:</gray> <red>%kills%</red>","%emoji_deaths% <gray>Deaths:</gray> <red>%deaths%</red>","%emoji_kd% <gray>K/D:</gray> <aqua>%kd%</aqua>","%emoji_streak% <gray>Streak:</gray> <gold>%streak%</gold>","%emoji_best_streak% <gray>Best streak:</gray> <yellow>%best_streak%</yellow>","%emoji_wins% <gray>Wins:</gray> <green>%wins%</green>","%emoji_losses% <gray>Losses:</gray> <red>%losses%</red>","<dark_gray>━━━━━━━━━━━━━━━━","%emoji_network% <gray>%server_address%</gray>");
        if(getConfig().getStringList("scoreboard.lines").equals(oldLines))getConfig().set("scoreboard.lines",scoreboardLines);
        Object oldHeader=getConfig().get("tab.header");
        if("<gradient:#ff8a00:#ffe36e><bold>%server_name%</bold></gradient>\n<gray>PRACTICE</gray>\n\n<white>MEMBER:</white> <aqua>👤 %player%</aqua> <green>▮▮▮</green>".equals(oldHeader))getConfig().set("tab.header",tabHeader);
        Object oldFooter=getConfig().get("tab.footer");
        if("<aqua>● Displaying</aqua> <green>%mode%</green>\n<dark_gray>⌂ %server_address%</dark_gray>".equals(oldFooter))getConfig().set("tab.footer",tabFooter);
    }
    public void saveAll() { save(arenas, arenasFile); save(kits, kitsFile); save(players, playersFile); save(regens, regensFile); save(regenSave, regenSaveFile); }
    FfaListener listener() { return listener; }
    public DuelManager duels(){return duelManager;}
    public PartyManager parties(){return partyManager;}
    public boolean inDuel(Player player){return duelManager!=null&&duelManager.inDuel(player);}
    public byte[] regenSnapshotBytes(String name)throws IOException{return snapshotBytes(key(name));}
    private void migrateLegacySnapshots(){
        boolean changed=false;
        for(String arena:regens.getKeys(false)){
            String k=key(arena);
            if(regenSave.contains(k+".data"))continue;
            File legacy=regenFile(k);
            if(!legacy.isFile())continue;
            try{regenSave.set(k+".data",Base64.getEncoder().encodeToString(Files.readAllBytes(legacy.toPath())));changed=true;}
            catch(IOException ex){getLogger().warning("Could not import legacy regeneration snapshot for "+k+": "+ex.getMessage());}
        }
        if(changed)save(regenSave,regenSaveFile);
    }
    private void migrateLegacyRegenIntervals(){
        if(getConfig().getInt("timerUnitVersion",0)>=2)return;
        boolean changed=false;
        for(String name:regens.getKeys(false)){
            long seconds=regens.getLong(name+".intervalSeconds",0);
            if(seconds>0&&seconds<60){regens.set(name+".intervalSeconds",seconds*60);changed=true;}
        }
        getConfig().set("timerUnitVersion",2);saveConfig();
        if(changed){save(regens,regensFile);getLogger().info("Migrated legacy regeneration timers under 60 seconds to minutes. Use a suffix such as 5s for an explicit seconds interval.");}
    }
    public FfaListener getListener() { return listener; }
    private void save(YamlConfiguration cfg, File file) { try { cfg.save(file); } catch (IOException e) { getLogger().severe("Could not save " + file.getName() + ": " + e.getMessage()); } }
    public static String key(String name) { return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", ""); }
    public List<String> getArenaNames() { return new ArrayList<>(arenas.getKeys(false)); }
    public List<String> getKitNames() { return new ArrayList<>(kits.getKeys(false)); }
    public boolean hasArena(String name) { return arenas.isConfigurationSection(key(name)); }
    public boolean hasKit(String name) { return kits.isConfigurationSection(key(name)); }
    public String arenaKit(String arena) { return arenas.getString(key(arena) + ".kit", ""); }
    public Material arenaIcon(String arena) { return Material.matchMaterial(arenas.getString(key(arena) + ".icon", "IRON_SWORD"), true); }
    public int arenaPlayerCount(String arena) { return (int) activeArenas.values().stream().filter(k -> k.equals(key(arena))).count(); }
    public String arenaDisplayName(String arena) { return arenas.getString(key(arena) + ".name", arena); }
    public void setArena(String name, Location loc) {
        String k = key(name); arenas.set(k + ".name", name); arenas.set(k + ".world", loc.getWorld().getName());
        arenas.set(k + ".x", loc.getX()); arenas.set(k + ".y", loc.getY()); arenas.set(k + ".z", loc.getZ());
        arenas.set(k + ".yaw", loc.getYaw()); arenas.set(k + ".pitch", loc.getPitch());
        if (arenas.getString(k + ".icon") == null) arenas.set(k + ".icon", "IRON_SWORD");
        saveAll();
    }
    public void deleteArena(String name) { arenas.set(key(name), null); saveAll(); }
    public void setArenaKit(String arena, String kit) { arenas.set(key(arena) + ".kit", key(kit)); saveAll(); }
    public void setArenaIcon(String arena, Material icon) { arenas.set(key(arena) + ".icon", icon.name()); saveAll(); }
    public Location getArenaLocation(String name) {
        String k = key(name); World w = Bukkit.getWorld(arenas.getString(k + ".world", ""));
        if (w == null) return null;
        return new Location(w, arenas.getDouble(k + ".x"), arenas.getDouble(k + ".y"), arenas.getDouble(k + ".z"), (float) arenas.getDouble(k + ".yaw"), (float) arenas.getDouble(k + ".pitch"));
    }
    public Location getSpawn() {
        String world = getConfig().getString("spawn.world", ""); World w = Bukkit.getWorld(world);
        if (w == null) return null;
        return new Location(w, getConfig().getDouble("spawn.x"), getConfig().getDouble("spawn.y"), getConfig().getDouble("spawn.z"), (float)getConfig().getDouble("spawn.yaw"), (float)getConfig().getDouble("spawn.pitch"));
    }
    public void setSpawn(Location loc) {
        getConfig().set("spawn.world", loc.getWorld().getName()); getConfig().set("spawn.x", loc.getX()); getConfig().set("spawn.y", loc.getY());
        getConfig().set("spawn.z", loc.getZ()); getConfig().set("spawn.yaw", loc.getYaw()); getConfig().set("spawn.pitch", loc.getPitch()); saveConfig();
    }
    public boolean inArena(Player p) { return arenaPlayers.contains(p.getUniqueId()); }
    public void leaveArena(Player p) { arenaPlayers.remove(p.getUniqueId()); activeArenas.remove(p.getUniqueId()); BukkitTask task = countdowns.remove(p.getUniqueId()); if (task != null) task.cancel(); p.setInvulnerable(false); }
    public void goToSpawn(Player p) {
        if(duelManager!=null)duelManager.handleSpawn(p);
        Location spawn = getSpawn(); if (spawn == null) { p.sendMessage("§cFFA spawn is not set. Ask an administrator to use /ffa setspawn."); return; }
        leaveArena(p); p.closeInventory(); p.teleport(spawn); giveLobbyItems(p); applyPreferences(p);
    }
    public void giveLobbyItems(Player p) {
        p.getInventory().clear(); p.getInventory().setArmorContents(null); p.getInventory().setItemInOffHand(null);
        p.getInventory().setItem(0, named(Material.NETHERITE_SWORD, "§aFreeForAll", "§7Click to select an arena"));
        p.getInventory().setItem(1, named(Material.DIAMOND_SWORD, "§bDuels", "§7Duel queue menu"));
        ItemStack statsHead=named(Material.PLAYER_HEAD,"§bPlayer Stats","§7Click to view your stats");
        var headMeta=(org.bukkit.inventory.meta.SkullMeta)statsHead.getItemMeta();headMeta.setOwningPlayer(p);statsHead.setItemMeta(headMeta);p.getInventory().setItem(6,statsHead);
        p.getInventory().setItem(7, named(Material.TOTEM_OF_UNDYING, "§dTotem Practice", "§7Click to open practice arenas"));
        p.getInventory().setItem(8, named(Material.COMPARATOR, "§eSettings", "§7Scoreboard and player visibility"));
        refreshPartyHotbar(p);
        p.updateInventory();
    }
    public void refreshPartyHotbar(Player p){
        if(p==null||!p.isOnline()||inArena(p)||inDuel(p)||partyManager==null)return;
        Set<UUID> members=partyManager.members(p.getUniqueId());
        if(members.isEmpty()){
            p.getInventory().setItem(0,named(Material.NETHERITE_SWORD,"§aFreeForAll","§7Click to select an arena"));
            p.getInventory().setItem(1,named(Material.DIAMOND_SWORD,"§bDuels","§7Duel queue menu"));
            ItemStack stats=named(Material.PLAYER_HEAD,"§bPlayer Stats","§7Click to view your stats");var meta=(org.bukkit.inventory.meta.SkullMeta)stats.getItemMeta();meta.setOwningPlayer(p);stats.setItemMeta(meta);p.getInventory().setItem(6,stats);
            p.getInventory().setItem(7,named(Material.TOTEM_OF_UNDYING,"§dTotem Practice","§7Click to open practice arenas"));
            p.getInventory().setItem(8,named(Material.COMPARATOR,"§eSettings","§7Scoreboard and player visibility"));
            p.getInventory().setItem(2,named(Material.NAME_TAG,"§dParty","§7Open party menu and create a party"));
            int invites=partyManager.pendingInvites(p.getUniqueId()).size();p.getInventory().setItem(3,named(Material.WRITABLE_BOOK,"§eParty Invites","§7Pending invitations: §f"+invites,"§7Click to view and accept"));
            p.getInventory().setItem(4,null);p.getInventory().setItem(5,null);
        }else{
            for(int slot=0;slot<9;slot++)p.getInventory().setItem(slot,null);
            p.getInventory().setItem(0,named(Material.DIAMOND_SWORD,"§bParty Queue","§7Start a free-for-all with your party","§7Click to select a kit"));
            p.getInventory().setItem(1,named(Material.PLAYER_HEAD,"§eInvite Player","§7Click to invite an online player"));
            UUID leader=partyManager.leader(p.getUniqueId());boolean owns=leader!=null&&leader.equals(p.getUniqueId());
            p.getInventory().setItem(7,owns?named(Material.IRON_AXE,"§cKick Player","§7Remove a member from your party"):named(Material.BARRIER,"§cLeave Party","§7Click to leave this party"));
            p.getInventory().setItem(8,named(Material.BOOK,"§6Party Info","§7View your party information"));
        }
        p.updateInventory();
    }
    public static ItemStack named(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material); var meta = item.getItemMeta(); if (meta != null) { meta.setDisplayName(name); if (lore.length > 0) meta.setLore(Arrays.asList(lore)); item.setItemMeta(meta); } return item;
    }
    public ItemStack createWandItem() {
        ItemStack wand=named(Material.GOLDEN_AXE,"§dFFA Region Wand","§7Left-click a block: position 1","§7Right-click a block: position 2");
        var meta=wand.getItemMeta();meta.getPersistentDataContainer().set(new NamespacedKey(this,"region_wand"),PersistentDataType.BYTE,(byte)1);wand.setItemMeta(meta);return wand;
    }
    public boolean isWand(ItemStack item) {
        if(item==null||!item.hasItemMeta())return false;
        return item.getItemMeta().getPersistentDataContainer().has(new NamespacedKey(this,"region_wand"),PersistentDataType.BYTE)
                ||((item.getType()==Material.STICK||item.getType()==Material.GOLDEN_AXE)
                &&ChatColor.stripColor(Objects.toString(item.getItemMeta().getDisplayName(),"")).equalsIgnoreCase("FFA Region Wand"));
    }

    public void saveKit(String name, Player p) {
        String k=key(name); kits.set(k+".name",name); saveIndexedItems(kits,k+".contents",p.getInventory().getStorageContents()); saveIndexedItems(kits,k+".armor",p.getInventory().getArmorContents()); kits.set(k+".offhand",cloneItem(p.getInventory().getItemInOffHand())); saveAll();
    }
    public ItemStack[] kitContents(String name){return readIndexedItems(kits,key(name)+".contents",36);}
    public ItemStack[] kitArmor(String name){return readIndexedItems(kits,key(name)+".armor",4);}
    public ItemStack kitOffhand(String name){ItemStack i=kits.getItemStack(key(name)+".offhand");return i==null?null:i.clone();}
    private static ItemStack cloneItem(ItemStack item){return item==null?null:item.clone();}
    private static void saveIndexedItems(YamlConfiguration cfg,String path,ItemStack[] items){cfg.set(path,null);for(int i=0;i<items.length;i++)cfg.set(path+"."+i,cloneItem(items[i]));}
    private static ItemStack[] readIndexedItems(YamlConfiguration cfg,String path,int length){ItemStack[] out=new ItemStack[length];List<?> legacy=cfg.getList(path);for(int i=0;i<length;i++){ItemStack item=cfg.getItemStack(path+"."+i);if(item==null&&legacy!=null&&i<legacy.size()&&legacy.get(i) instanceof ItemStack old)item=old;if(item!=null)out[i]=item.clone();}return out;}
    public void giveKit(Player p, String name) {
        p.getInventory().clear(); p.getInventory().setArmorContents(null); p.getInventory().setItemInOffHand(null);
        p.getInventory().setStorageContents(personalKitContents(p,name));
        p.getInventory().setArmorContents(personalKitArmor(p,name));
        p.getInventory().setItemInOffHand(personalKitOffhand(p,name));
        p.updateInventory();
    }
    public boolean hasPersonalKit(Player p,String name){return p!=null&&players.isConfigurationSection(p.getUniqueId()+".personal-kits."+key(name));}
    public ItemStack[] personalKitContents(Player p,String name){return hasPersonalKit(p,name)?readPersonalItems(p,name,"contents",36):kitContents(name);}
    public ItemStack[] personalKitArmor(Player p,String name){return hasPersonalKit(p,name)?readPersonalItems(p,name,"armor",4):kitArmor(name);}
    public ItemStack personalKitOffhand(Player p,String name){if(!hasPersonalKit(p,name))return kitOffhand(name);ItemStack i=players.getItemStack(p.getUniqueId()+".personal-kits."+key(name)+".offhand");return i==null?null:i.clone();}
    private ItemStack[] readPersonalItems(Player p,String name,String field,int length){return readIndexedItems(players,p.getUniqueId()+".personal-kits."+key(name)+"."+field,length);}
    public void savePersonalKit(Player p,String name,ItemStack[] content){String path=p.getUniqueId()+".personal-kits."+key(name);saveIndexedItems(players,path+".contents",Arrays.copyOfRange(content,0,36));saveIndexedItems(players,path+".armor",Arrays.copyOfRange(content,36,40));players.set(path+".offhand",cloneItem(content.length>40?content[40]:null));save(players,playersFile);}
    public void resetPersonalKit(Player p,String name){players.set(p.getUniqueId()+".personal-kits."+key(name),null);save(players,playersFile);}
    public ItemStack[] globalKitContents(String name){return hasKit(name)?kitContents(name):duelManager==null?new ItemStack[36]:duelManager.kitContents(name);}
    public ItemStack[] globalKitArmor(String name){return hasKit(name)?kitArmor(name):duelManager==null?new ItemStack[4]:duelManager.kitArmor(name);}
    public ItemStack globalKitOffhand(String name){return hasKit(name)?kitOffhand(name):duelManager==null?null:duelManager.kitOffhand(name);}
    public boolean isAtSpawn(Player p){Location spawn=getSpawn();return spawn!=null&&p.getWorld().equals(spawn.getWorld())&&p.getLocation().distanceSquared(spawn)<=Math.max(4,getConfig().getInt("spawn-protection.radius",32)*getConfig().getInt("spawn-protection.radius",32));}
    public boolean spawnProtectionEnabled(){return getConfig().getBoolean("spawn-protection.enabled",true);}
    public int spawnProtectionRadius(){return Math.max(4,getConfig().getInt("spawn-protection.radius",32));}
    public void setSpawnProtectionEnabled(boolean enabled){getConfig().set("spawn-protection.enabled",enabled);saveConfig();}
    public void setSpawnProtectionRadius(int radius){getConfig().set("spawn-protection.radius",Math.max(4,Math.min(128,radius)));saveConfig();}
    public boolean isInSpawnProtection(Location location){Location spawn=getSpawn();return spawnProtectionEnabled()&&spawn!=null&&location!=null&&spawn.getWorld().equals(location.getWorld())&&location.distanceSquared(spawn)<=spawnProtectionRadius()*spawnProtectionRadius();}
    public void deleteKit(String name) { kits.set(key(name), null); saveAll(); }
    public void saveEditedKit(String name,ItemStack[] content){String k=key(name);saveIndexedItems(kits,k+".contents",Arrays.copyOfRange(content,0,36));saveIndexedItems(kits,k+".armor",Arrays.copyOfRange(content,36,40));kits.set(k+".offhand",cloneItem(content.length>40?content[40]:null));saveAll();}
    public Map<String, String> kitDescriptions() { Map<String,String> out=new TreeMap<>(); for(String k:getKitNames()) out.put(k,kits.getString(k+".name",k)); return out; }

    public void setPreference(Player p, String field, boolean value) { players.set(p.getUniqueId()+"."+field,value); save(players, playersFile); applyPreferences(p); }
    public boolean preference(Player p, String field) { return players.getBoolean(p.getUniqueId()+"."+field, true); }
    public void applyPreferences(Player p) {
        for (Player other:Bukkit.getOnlinePlayers()) if (!other.equals(p)) {
            if (preference(p,"showPlayers")) p.showPlayer(this, other); else p.hidePlayer(this, other);
            if (preference(other,"showPlayers")) other.showPlayer(this, p); else other.hidePlayer(this, p);
        }
        if (preference(p,"scoreboard")) showScoreboard(p); else p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        updateTabHeader(p);
    }
    private void initializeStatIcons(){
        List<String> icons=new ArrayList<>(List.of("👤","🟢","🛡️","🏹","⚔️","💀","⚔","⌂","🔥","🌟"));
        Collections.shuffle(icons,new Random());
        List<String> keys=List.of("player","players","rank","elo","kills","deaths","kd","network","streak","best_streak");
        for(int i=0;i<keys.size();i++)statIcons.put(keys.get(i),icons.get(i));
    }
    public String serverName(){return getConfig().getString("server-name","YOUR SERVER");}
    public String serverAddress(){return getConfig().getString("server-address","play.example.net");}
    private String icon(String key){return statIcons.getOrDefault(key,"•");}
    public int getPlayerStat(Player p,String name){int fallback=name.equals("elo")?1000:0;return players.getInt(p.getUniqueId()+".stats."+name,fallback);}
    public String getPlayerKd(Player p){int kills=getPlayerStat(p,"kills"),deaths=getPlayerStat(p,"deaths");return String.format(Locale.ROOT,"%.2f",deaths==0?(double)kills:(double)kills/deaths);}
    public String getPlayerRank(Player p){return players.getString(p.getUniqueId()+".rank","Member");}
    public void recordArenaDeath(Player victim,Player killer){
        String base=victim.getUniqueId()+".stats.";players.set(base+"deaths",getPlayerStat(victim,"deaths")+1);players.set(base+"streak",0);
        if(killer!=null&&!killer.equals(victim)&&inArena(killer)){String killerBase=killer.getUniqueId()+".stats.";players.set(killerBase+"kills",getPlayerStat(killer,"kills")+1);players.set(killerBase+"elo",getPlayerStat(killer,"elo")+10);int streak=getPlayerStat(killer,"streak")+1;players.set(killerBase+"streak",streak);players.set(killerBase+"best_streak",Math.max(streak,getPlayerStat(killer,"best_streak")));players.set(base+"elo",Math.max(0,getPlayerStat(victim,"elo")-10));}
        save(players,playersFile);refreshScoreboards();
    }
    private String expandTemplate(String template,Player p){
        int kills=getPlayerStat(p,"kills"),deaths=getPlayerStat(p,"deaths");double kd=deaths==0?kills:(double)kills/deaths;
        Map<String,String> values=new LinkedHashMap<>();values.put("%server_name%",serverName());values.put("%server_address%",serverAddress());values.put("%player%",p.getName());
        values.put("%online%",String.valueOf(Bukkit.getOnlinePlayers().size()));values.put("%mode%",inArena(p)?"Arena":"Lobby");values.put("%rank%",getPlayerRank(p));
        values.put("%elo%",String.valueOf(getPlayerStat(p,"elo")));values.put("%kills%",String.valueOf(kills));values.put("%deaths%",String.valueOf(deaths));
        values.put("%kd%",String.format(Locale.ROOT,"%.2f",kd));values.put("%streak%",String.valueOf(getPlayerStat(p,"streak")));values.put("%best_streak%",String.valueOf(getPlayerStat(p,"best_streak")));
        for(String key:List.of("player","players","rank","elo","kills","deaths","kd","network"))values.put("%emoji_"+key+"%",icon(key));
        values.put("%emoji_streak%",icon("streak"));values.put("%emoji_best_streak%",icon("best_streak"));
        String result=template;for(var entry:values.entrySet())result=result.replace(entry.getKey(),entry.getValue());return result;
    }
    private String legacyToMiniMessage(String text){
        java.util.regex.Matcher hex=java.util.regex.Pattern.compile("(?i)[&§]#([0-9a-f]{6})").matcher(text);StringBuffer converted=new StringBuffer();
        while(hex.find())hex.appendReplacement(converted,"<#$1>");hex.appendTail(converted);text=converted.toString();
        Map<Character,String> tags=Map.ofEntries(Map.entry('0',"black"),Map.entry('1',"dark_blue"),Map.entry('2',"dark_green"),Map.entry('3',"dark_aqua"),Map.entry('4',"dark_red"),Map.entry('5',"dark_purple"),Map.entry('6',"gold"),Map.entry('7',"gray"),Map.entry('8',"dark_gray"),Map.entry('9',"blue"),Map.entry('a',"green"),Map.entry('b',"aqua"),Map.entry('c',"red"),Map.entry('d',"light_purple"),Map.entry('e',"yellow"),Map.entry('f',"white"),Map.entry('k',"obfuscated"),Map.entry('l',"bold"),Map.entry('m',"strikethrough"),Map.entry('n',"underlined"),Map.entry('o',"italic"),Map.entry('r',"reset"));
        java.util.regex.Matcher legacy=java.util.regex.Pattern.compile("(?i)[&§]([0-9a-fk-or])").matcher(text);converted=new StringBuffer();
        while(legacy.find()){String tag=tags.get(Character.toLowerCase(legacy.group(1).charAt(0)));legacy.appendReplacement(converted,"<"+tag+">");}legacy.appendTail(converted);return converted.toString();
    }
    private Component parseFormattedText(String text){
        if(text.contains("<")&&text.contains(">"))return MiniMessage.miniMessage().deserialize(legacyToMiniMessage(text));
        if(text.contains("&"))return LegacyComponentSerializer.legacyAmpersand().deserialize(text);
        if(text.contains("§"))return LegacyComponentSerializer.legacySection().deserialize(text);
        return Component.text(text);
    }
    private String legacyFormatted(String text){return LegacyComponentSerializer.legacySection().serialize(parseFormattedText(text));}
    private List<String> templateLines(String path,List<String> fallback){
        Object raw=getConfig().get(path);
        if(raw instanceof List<?> lines)return lines.stream().map(String::valueOf).toList();
        if(raw instanceof String text)return Arrays.asList(text.split("\\R",-1));
        return fallback;
    }
    private void updateTabHeader(Player p){
        String header=String.join("\n",templateLines("tab.header",List.of("<#62e4fe><bold>%server_name%</bold></#62e4fe>")).stream().map(line->legacyFormatted(expandTemplate(line,p))).toList());
        String footer=String.join("\n",templateLines("tab.footer",List.of("<#62e4fe>%server_address%</#62e4fe>")).stream().map(line->legacyFormatted(expandTemplate(line,p))).toList());
        p.setPlayerListHeaderFooter(header,footer);
    }
    public void showScoreboard(Player p) {
        if(duelManager!=null&&duelManager.inDuel(p)){duelManager.updateScoreboardFor(p);return;}
        var board=Bukkit.getScoreboardManager().getNewScoreboard();String title=legacyFormatted(expandTemplate(getConfig().getString("scoreboard.title","<gold><bold>%server_name%</bold></gold>"),p));
        var obj=board.registerNewObjective("ffa","dummy",title);obj.setDisplaySlot(org.bukkit.scoreboard.DisplaySlot.SIDEBAR);
        List<String> lines=getConfig().getStringList("scoreboard.lines");int score=lines.size();
        for(String line:lines)obj.getScore(legacyFormatted(expandTemplate(line,p))).setScore(score--);
        p.setScoreboard(board);
    }
    public void refreshScoreboards() { for(Player p:Bukkit.getOnlinePlayers()){if(preference(p,"scoreboard"))showScoreboard(p);else p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());updateTabHeader(p);} }

    public void joinArena(Player p, String name) {
        if(partyManager!=null&&partyManager.leader(p.getUniqueId())!=null){p.sendMessage("§cLeave or disband your party before joining FFA.");return;}
        if(duelManager!=null&&duelManager.inDuel(p)){p.sendMessage("§cLeave your duel before joining an FFA arena.");return;}
        String k=key(name); Location loc=getArenaLocation(k); if(loc==null){p.sendMessage("§cArena world/location is unavailable.");return;}
        leaveArena(p); p.closeInventory(); p.getInventory().clear(); p.getInventory().setArmorContents(null); p.getInventory().setItemInOffHand(null);
        String kit=arenaKit(k); if(!kit.isBlank() && hasKit(kit)) giveKit(p,kit);
        p.teleport(loc); arenaPlayers.add(p.getUniqueId()); activeArenas.put(p.getUniqueId(), k); p.setInvulnerable(true);
        p.sendMessage("§ePvP protection: §c5 seconds");
        final int[] left={5}; BukkitTask task=Bukkit.getScheduler().runTaskTimer(this,()->{
            if(!p.isOnline()||!inArena(p)){leaveArena(p);return;}
            if(left[0]<=0){p.setInvulnerable(false);p.sendTitle("§cFight!","§7Protection ended",0,20,5);p.sendMessage("§aYou can now fight!");BukkitTask t=countdowns.remove(p.getUniqueId());if(t!=null)t.cancel();return;}
            p.sendTitle("§e"+left[0],"§7Get ready",0,20,0);left[0]--;
        },0L,20L); countdowns.put(p.getUniqueId(),task); refreshScoreboards();
    }
    public boolean isProtected(Player p) { BukkitTask t=countdowns.get(p.getUniqueId()); return t!=null; }

    public boolean setWandPos(Player p, int pos, Location loc) {
        if(p==null||loc==null||loc.getWorld()==null||(pos!=1&&pos!=2))return false;
        Location[] pair=wandSelections.computeIfAbsent(p.getUniqueId(),x->new Location[2]);pair[pos-1]=loc.clone();return true;
    }
    public Location[] getWandSelection(Player p) { return wandSelections.get(p.getUniqueId()); }
    public boolean createRegen(String name, Location a, Location b, Player requester) throws IOException {
        if(a==null||b==null||a.getWorld()==null||b.getWorld()==null||!a.getWorld().equals(b.getWorld())) throw new IllegalArgumentException("Select both points in the same world with /ffa wand.");
        int minX=Math.min(a.getBlockX(),b.getBlockX()), maxX=Math.max(a.getBlockX(),b.getBlockX());
        int minY=Math.min(a.getBlockY(),b.getBlockY()), maxY=Math.max(a.getBlockY(),b.getBlockY());
        int minZ=Math.min(a.getBlockZ(),b.getBlockZ()), maxZ=Math.max(a.getBlockZ(),b.getBlockZ());
        World world=a.getWorld();
        if(minY<world.getMinHeight()||maxY>=world.getMaxHeight())throw new IllegalArgumentException("Selection is outside this world's build height.");
        long dx=(long)maxX-minX+1,dy=(long)maxY-minY+1,dz=(long)maxZ-minZ+1,volume;
        try{volume=Math.multiplyExact(Math.multiplyExact(dx,dy),dz);}catch(ArithmeticException ex){throw new IllegalArgumentException("The selected region exceeds the supported world-coordinate range.");}
        String k=key(name);if(regionOperations.containsKey(k))throw new IllegalArgumentException("A capture or reset is already running for this arena.");
        File target=regenFile(k),temp=new File(target.getPath()+".tmp");target.getParentFile().mkdirs();
        DataOutputStream out=new DataOutputStream(new FastGzipOutputStream(new FileOutputStream(temp)));
        try{out.writeInt(2);out.writeUTF(world.getName());out.writeInt(minX);out.writeInt(minY);out.writeInt(minZ);out.writeInt(maxX);out.writeInt(maxY);out.writeInt(maxZ);out.writeLong(volume);}
        catch(IOException ex){out.close();Files.deleteIfExists(temp.toPath());throw ex;}
        CaptureJob job=new CaptureJob(k,name,world,minX,minY,minZ,maxX,maxY,maxZ,volume,temp,target,out,requester);
        regionStreams.put(k,out);BukkitTask task=Bukkit.getScheduler().runTaskTimer(this,job,1L,1L);regionOperations.put(k,task);job.task=task;return true;
    }
    private File regenFile(String name) { return new File(regenDir,key(name)+".dat.gz"); }
    public boolean hasRegenSnapshot(String name) { return regenSave.contains(key(name)+".data") || regenFile(name).isFile(); }
    private byte[] snapshotBytes(String name) throws IOException {
        String encoded=regenSave.getString(key(name)+".data");
        if(encoded!=null){try{return Base64.getDecoder().decode(encoded);}catch(IllegalArgumentException ex){throw new IOException("Invalid Base64 regeneration snapshot for "+name,ex);}}
        File legacy=regenFile(name);
        if(legacy.isFile())return Files.readAllBytes(legacy.toPath());
        throw new FileNotFoundException("No saved regeneration snapshot for "+name+"; run /ffa regencreate "+name);
    }
    public void deleteRegen(String name) {
        String k=key(name);BukkitTask t=regenTasks.remove(k);if(t!=null)t.cancel();cancelRegionOperation(k);
        regens.set(k,null);regenSave.set(k,null);try{Files.deleteIfExists(regenFile(k).toPath());Files.deleteIfExists(new File(regenFile(k).getPath()+".tmp").toPath());}catch(IOException ignored){}save(regens,regensFile);save(regenSave,regenSaveFile);
    }
    public void scheduleRegeneration(String name,long seconds) {
        String k=key(name);if(seconds>0&&!hasRegenSnapshot(k))throw new IllegalArgumentException("No saved regeneration snapshot for "+name+"; run /ffa regencreate "+name);BukkitTask old=regenTasks.remove(k);if(old!=null)old.cancel();regens.set(k+".intervalSeconds",seconds);save(regens,regensFile);
        if(seconds<=0)return;
        BukkitTask task=Bukkit.getScheduler().runTaskTimer(this,()->{
            if(regionOperations.containsKey(k))return;
            try{regenerate(k,null);}catch(Exception e){getLogger().warning("Could not start regeneration for "+k+": "+e.getMessage());}
        },seconds*20L,seconds*20L);regenTasks.put(k,task);
    }
    public void regenerate(String name,Player requester) throws IOException {
        String k=key(name);byte[] stored=snapshotBytes(k);
        if(regionOperations.containsKey(k))throw new IOException("A capture or reset is already running for "+name+".");
        DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(new ByteArrayInputStream(stored),65536),65536));
        try{
            int version=in.readInt();if(version!=1&&version!=2)throw new IOException("Unsupported snapshot version: "+version);
            String worldName=in.readUTF();World world=Bukkit.getWorld(worldName);if(world==null)throw new IOException("World is not loaded: "+worldName);
            int minX=in.readInt(),minY=in.readInt(),minZ=in.readInt(),maxX=in.readInt(),maxY=in.readInt(),maxZ=in.readInt();long total=version==1?in.readInt():in.readLong();
            RegenerationJob job=new RegenerationJob(k,name,world,minX,minY,minZ,maxX,maxY,maxZ,total,version,in,requester);
            regionStreams.put(k,in);BukkitTask task=Bukkit.getScheduler().runTaskTimer(this,job,1L,1L);regionOperations.put(k,task);job.task=task;
        }catch(Exception ex){try{in.close();}catch(IOException ignored){}if(ex instanceof IOException io)throw io;throw new IOException(ex);}
    }
    private void cancelRegionOperation(String k){BukkitTask task=regionOperations.remove(k);if(task!=null)task.cancel();Closeable stream=regionStreams.remove(k);if(stream!=null)try{stream.close();}catch(IOException ignored){}}
    private void finishRegionOperation(String k){BukkitTask task=regionOperations.remove(k);if(task!=null)task.cancel();regionStreams.remove(k);}
    private void failRegionOperation(String k,Closeable stream,Player requester,File temp,Exception ex){
        getLogger().warning("Region operation failed for "+k+": "+ex.getMessage());
        try{stream.close();}catch(IOException ignored){}finishRegionOperation(k);
        if(temp!=null)try{Files.deleteIfExists(temp.toPath());}catch(IOException ignored){}
        if(requester!=null&&requester.isOnline())requester.sendMessage("§cRegion operation failed: "+ex.getMessage());
    }
    private final class CaptureJob implements Runnable {
        final String key,name;final World world;final int minX,minY,minZ,maxX,maxY,maxZ;final long total;final File temp,target;final DataOutputStream out;final Player requester;
        int x,y,z,nextProgress=10;long processed,runLength;String previous;BukkitTask task;
        CaptureJob(String key,String name,World world,int minX,int minY,int minZ,int maxX,int maxY,int maxZ,long total,File temp,File target,DataOutputStream out,Player requester){this.key=key;this.name=name;this.world=world;this.minX=minX;this.minY=minY;this.minZ=minZ;this.maxX=maxX;this.maxY=maxY;this.maxZ=maxZ;this.total=total;this.temp=temp;this.target=target;this.out=out;this.requester=requester;this.x=minX;this.y=minY;this.z=minZ;}
        @Override public void run(){try{
            long deadline=System.nanoTime()+REGION_TIME_BUDGET_NANOS;int budget=REGION_MAX_BLOCKS_PER_TICK;
            while(budget-->0&&processed<total&&(processed==0||System.nanoTime()<deadline)){String state=world.getBlockAt(x,y,z).getBlockData().getAsString();if(state.equals(previous))runLength++;else{writeRun();previous=state;runLength=1;}processed++;advance();}
            reportProgress();
            if(processed==total){writeRun();out.close();byte[] snapshot=Files.readAllBytes(temp.toPath());regenSave.set(key+".name",name);regenSave.set(key+".world",world.getName());regenSave.set(key+".data",Base64.getEncoder().encodeToString(snapshot));save(regenSave,regenSaveFile);Files.move(temp.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING);regionStreams.remove(key);regens.set(key+".name",name);regens.set(key+".world",world.getName());save(regens,regensFile);finishRegionOperation(key);if(requester!=null&&requester.isOnline())requester.sendMessage("§aSaved regeneration snapshot for §f"+name+"§a ("+total+" blocks).");}
        }catch(Exception ex){failRegionOperation(key,out,requester,temp,ex);}}
        private void writeRun()throws IOException{if(runLength>0){out.writeLong(runLength);out.writeUTF(previous);}}
        private void reportProgress(){if(requester==null||!requester.isOnline()||total<=0)return;int percent=(int)Math.min(100,processed*100.0/total);if(total<=REGION_MAX_BLOCKS_PER_TICK){if(processed==total&&nextProgress<=100)requester.sendMessage("§eRegen snapshot for §f"+name+"§e: 100% completed.");return;}while(nextProgress<=percent){requester.sendMessage("§eRegen snapshot for §f"+name+"§e: "+nextProgress+"% completed.");nextProgress+=10;}}
        private void advance(){if(z<maxZ)z++;else{z=minZ;if(x<maxX)x++;else{x=minX;y++;}}}
    }
    private final class RegenerationJob implements Runnable {
        final String key,name;final World world;final int minX,minY,minZ,maxX,maxY,maxZ,version;final long total;final DataInputStream in;final Player requester;
        int x,y,z,nextProgress=10;long processed,runRemaining;org.bukkit.block.data.BlockData runData;BukkitTask task;
        RegenerationJob(String key,String name,World world,int minX,int minY,int minZ,int maxX,int maxY,int maxZ,long total,int version,DataInputStream in,Player requester){this.key=key;this.name=name;this.world=world;this.minX=minX;this.minY=minY;this.minZ=minZ;this.maxX=maxX;this.maxY=maxY;this.maxZ=maxZ;this.total=total;this.version=version;this.in=in;this.requester=requester;this.x=minX;this.y=minY;this.z=minZ;}
        @Override public void run(){try{
            long deadline=System.nanoTime()+REGION_TIME_BUDGET_NANOS;int budget=REGION_MAX_BLOCKS_PER_TICK;
            while(budget-->0&&processed<total&&(processed==0||System.nanoTime()<deadline)){org.bukkit.block.data.BlockData data;
                if(version==1){String material=in.readUTF(),blockData=in.readUTF();try{data=Bukkit.createBlockData(blockData);}catch(IllegalArgumentException ex){Material m=Material.matchMaterial(material);if(m==null)throw new IOException("Invalid block state: "+blockData);data=m.createBlockData();}}
                else{if(runRemaining==0){runRemaining=in.readLong();String encoded=in.readUTF();if(runRemaining<1)throw new IOException("Corrupt run length in snapshot.");try{runData=Bukkit.createBlockData(encoded);}catch(IllegalArgumentException ex){throw new IOException("Invalid block state in snapshot: "+encoded,ex);}}data=runData;runRemaining--;}
                world.getBlockAt(x,y,z).setBlockData(data,false);processed++;advance();
            }
            reportProgress();
            if(processed==total){in.close();regionStreams.remove(key);finishRegionOperation(key);Bukkit.broadcastMessage("§aArena §f"+name+" §ahas regenerated.");if(requester!=null&&requester.isOnline())requester.sendMessage("§aRegeneration completed.");}
        }catch(Exception ex){failRegionOperation(key,in,requester,null,ex);}}
        private void reportProgress(){if(requester==null||!requester.isOnline()||total<=0)return;int percent=(int)Math.min(100,processed*100.0/total);if(total<=REGION_MAX_BLOCKS_PER_TICK){if(processed==total&&nextProgress<=100)requester.sendMessage("§eRegeneration for §f"+name+"§e: 100% completed.");return;}while(nextProgress<=percent){requester.sendMessage("§eRegeneration for §f"+name+"§e: "+nextProgress+"% completed.");nextProgress+=10;}}
        private void advance(){if(z<maxZ)z++;else{z=minZ;if(x<maxX)x++;else{x=minX;y++;}}}
    }
    private static final class FastGzipOutputStream extends GZIPOutputStream {
        FastGzipOutputStream(OutputStream out)throws IOException{super(out,65536);def.setLevel(Deflater.BEST_SPEED);}
    }
    public long regenInterval(String name) { return regens.getLong(key(name)+".intervalSeconds",0); }
    public String formatTime(long s) { if(s<=0)return "Not scheduled";return s/60+"m "+String.format("%02d",s%60)+"s"; }
}
