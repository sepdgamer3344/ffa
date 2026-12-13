package dev.shivaji.ffa;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scheduler.BukkitTask;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.zip.Deflater;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Isolated 1v1 duels and party free-for-all matches with streamed arena instancing. */
public final class DuelManager {
    private static final int MAX_PARTY_SIZE = 20;
    private static final int BLOCKS_PER_TICK = 500_000;
    private static final long COPY_BUDGET_NANOS = 12_000_000L;
    /** Shared cap for all duel template copies/resets in one server tick. */
    private static final long GLOBAL_ARENA_WORK_BUDGET_NANOS = 18_000_000L;
    private static final int GRID_STEP = 8192;
    private final FFAPlugin plugin;
    private final YamlConfiguration config;
    private final File configFile;
    private final File kitsFile,templateDir,arenaPropertiesFile,kitBindingsFile;
    private final YamlConfiguration kits,arenaProperties,kitBindings;
    private final Map<UUID, Match> matches = new HashMap<>();
    private final Map<UUID, PlayerState> savedStates = new HashMap<>();
    private final Set<UUID> restoreAfterRespawn = new HashSet<>();
    private final Set<UUID> directSpawnDeaths = new HashSet<>();
    private final Map<UUID, String> queued = new HashMap<>();
    private final List<QueueGroup> queue = new ArrayList<>();
    private final Queue<Long> freeInstances = new ConcurrentLinkedQueue<>();
    private final Map<UUID,Location[]> selections=new HashMap<>();
    private final Map<String,Closeable> captureStreams=new HashMap<>();
    private String cachedTemplateName;
    private byte[] cachedTemplate;
    private long nextInstance = 1;
    private long nextMatch = 1;
    private int nextArenaIndex;
    private long arenaWorkTick = Long.MIN_VALUE;
    private long arenaWorkUsedNanos;

    public DuelManager(FFAPlugin plugin) {
        this.plugin=plugin;
        this.configFile=new File(plugin.getDataFolder(),"duels.yml");
        this.kitsFile=new File(plugin.getDataFolder(),"duelkits.yml");
        this.templateDir=new File(plugin.getDataFolder(),"duel-templates");
        this.arenaPropertiesFile=new File(plugin.getDataFolder(),"duel-arena-properties.yml");
        this.kitBindingsFile=new File(plugin.getDataFolder(),"duel-kit-bindings.yml");
        this.templateDir.mkdirs();
        this.config=YamlConfiguration.loadConfiguration(configFile);
        this.kits=YamlConfiguration.loadConfiguration(kitsFile);
        this.arenaProperties=YamlConfiguration.loadConfiguration(arenaPropertiesFile);
        this.kitBindings=YamlConfiguration.loadConfiguration(kitBindingsFile);
        if(!configFile.exists())save();
        if(!config.contains("settings.party-max-size")){config.set("settings.party-max-size",MAX_PARTY_SIZE);save();}
        if(!kitsFile.exists())saveKits();
        migrateSeparatedDuelData();
    }

    public void save(){try{config.save(configFile);}catch(IOException ex){plugin.getLogger().severe("Could not save duels.yml: "+ex.getMessage());}}
    private void saveKits(){try{kits.save(kitsFile);}catch(IOException ex){plugin.getLogger().severe("Could not save duelkits.yml: "+ex.getMessage());}}
    private void saveArenaProperties(){try{arenaProperties.save(arenaPropertiesFile);}catch(IOException ex){plugin.getLogger().severe("Could not save duel-arena-properties.yml: "+ex.getMessage());}}
    private void saveKitBindings(){try{kitBindings.save(kitBindingsFile);}catch(IOException ex){plugin.getLogger().severe("Could not save duel-kit-bindings.yml: "+ex.getMessage());}}
    private void migrateSeparatedDuelData(){boolean propertiesChanged=false,bindingsChanged=false,legacyChanged=false;
        if(!arenaPropertiesFile.exists())for(String arena:config.getKeys(false)){if(arena.equalsIgnoreCase("settings")||arena.equalsIgnoreCase("kit-arenas"))continue;String path=arena+".properties";if(config.isConfigurationSection(path)){for(String key:config.getConfigurationSection(path).getKeys(false)){arenaProperties.set(arena+"."+key,config.get(path+"."+key));}config.set(path,null);propertiesChanged=true;legacyChanged=true;}}
        if(!kitBindingsFile.exists()&&config.isConfigurationSection("kit-arenas")){for(String kit:config.getConfigurationSection("kit-arenas").getKeys(false))kitBindings.set(kit,config.getString("kit-arenas."+kit));config.set("kit-arenas",null);bindingsChanged=true;legacyChanged=true;}
        if(legacyChanged)save();if(propertiesChanged||!arenaPropertiesFile.exists())saveArenaProperties();if(bindingsChanged||!kitBindingsFile.exists())saveKitBindings();
    }
    public List<String> getKitNames(){return new ArrayList<>(kits.getKeys(false));}
    public boolean hasKit(String name){return kits.isConfigurationSection(FFAPlugin.key(name));}
    public Map<String,String> kitDescriptions(){Map<String,String> out=new TreeMap<>();for(String k:getKitNames())out.put(k,kits.getString(k+".name",k));return out;}
    public void saveKit(String name,Player p){String k=FFAPlugin.key(name);kits.set(k+".name",name);saveIndexedItems(kits,k+".contents",p.getInventory().getStorageContents());saveIndexedItems(kits,k+".armor",p.getInventory().getArmorContents());kits.set(k+".offhand",cloneItem(p.getInventory().getItemInOffHand()));saveKits();p.sendMessage("§aDuel kit §f"+name+"§a saved separately from FFA kits.");}
    public void deleteKit(String name){kits.set(FFAPlugin.key(name),null);saveKits();}
    public ItemStack[] kitContents(String name){return readIndexedItems(FFAPlugin.key(name)+".contents",36);}
    public ItemStack[] kitArmor(String name){return readIndexedItems(FFAPlugin.key(name)+".armor",4);}
    public ItemStack kitOffhand(String name){ItemStack item=kits.getItemStack(FFAPlugin.key(name)+".offhand");return item==null?null:item.clone();}
    private static ItemStack cloneItem(ItemStack item){return item==null?null:item.clone();}
    private void saveIndexedItems(YamlConfiguration cfg,String path,ItemStack[] items){cfg.set(path,null);for(int i=0;i<items.length;i++)cfg.set(path+"."+i,cloneItem(items[i]));}
    private ItemStack[] readIndexedItems(String path,int length){ItemStack[] out=new ItemStack[length];List<?> legacy=kits.getList(path);for(int i=0;i<length;i++){ItemStack item=kits.getItemStack(path+"."+i);if(item==null&&legacy!=null&&i<legacy.size()&&legacy.get(i) instanceof ItemStack old)item=old;if(item!=null)out[i]=item.clone();}return out;}
    public void giveKit(Player p,String name){
        ItemStack[] inventory=plugin.hasPersonalKit(p,name)?plugin.personalKitContents(p,name):kitContents(name);
        ItemStack[] armor=plugin.hasPersonalKit(p,name)?plugin.personalKitArmor(p,name):kitArmor(name);
        ItemStack offhand=plugin.hasPersonalKit(p,name)?plugin.personalKitOffhand(p,name):kitOffhand(name);
        p.getInventory().clear();p.getInventory().setArmorContents(null);p.getInventory().setItemInOffHand(null);
        p.getInventory().setStorageContents(inventory);p.getInventory().setArmorContents(armor);p.getInventory().setItemInOffHand(offhand);p.updateInventory();
    }

    /** Reserve a slice of one shared arena-work budget for the current server tick. */
    private long arenaWorkDeadline(long perJobBudgetNanos){
        long tick=Bukkit.getCurrentTick();
        if(tick!=arenaWorkTick){arenaWorkTick=tick;arenaWorkUsedNanos=0L;}
        long remaining=Math.max(0L,GLOBAL_ARENA_WORK_BUDGET_NANOS-arenaWorkUsedNanos);
        return System.nanoTime()+Math.min(perJobBudgetNanos,remaining);
    }
    private void recordArenaWork(long started){
        arenaWorkUsedNanos=Math.min(GLOBAL_ARENA_WORK_BUDGET_NANOS,
                arenaWorkUsedNanos+Math.max(0L,System.nanoTime()-started));
    }
    public List<String> getArenaNames(){return config.getKeys(false).stream().filter(k->!k.equalsIgnoreCase("settings")&&hasSnapshot(k)&&config.contains(k+".spawn1.x")&&config.contains(k+".spawn2.x")).sorted(String.CASE_INSENSITIVE_ORDER).toList();}
    public boolean hasSnapshot(String name){return snapshotFile(name).isFile();}
    private File snapshotFile(String name){return new File(templateDir,FFAPlugin.key(name)+".dat.gz");}
    public boolean arenaRule(String arena,String rule){return arenaProperties.getBoolean(FFAPlugin.key(arena)+"."+rule, switch(rule){case "block-break","block-place","pvp","hunger","item-drop","explosions"->true;default->false;});}
    public void toggleArenaRule(String arena,String rule){String key=FFAPlugin.key(arena)+"."+rule;arenaProperties.set(key,!arenaRule(arena,rule));saveArenaProperties();}
    public String arenaTitle(String arena){return arenaProperties.getString(FFAPlugin.key(arena)+".title","Fight!");}
    public String arenaSubtitle(String arena){return arenaProperties.getString(FFAPlugin.key(arena)+".subtitle","Kit: %kit%");}
    public String arenaLore(String arena){return arenaProperties.getString(FFAPlugin.key(arena)+".lore","Custom duel arena");}
    public void setArenaText(String arena,String field,String value){if(!Set.of("title","subtitle","lore").contains(field))throw new IllegalArgumentException("Unsupported arena text field.");arenaProperties.set(FFAPlugin.key(arena)+"."+field,value);saveArenaProperties();}
    public ItemStack createWand(){ItemStack item=FFAPlugin.named(Material.GOLDEN_AXE,"§dDuel Region Wand","§7Left-click: first corner","§7Right-click: second corner");var meta=item.getItemMeta();meta.getPersistentDataContainer().set(new NamespacedKey(plugin,"duel_region_wand"),PersistentDataType.BYTE,(byte)1);item.setItemMeta(meta);return item;}
    public boolean isWand(ItemStack item){return item!=null&&item.hasItemMeta()&&item.getItemMeta().getPersistentDataContainer().has(new NamespacedKey(plugin,"duel_region_wand"),PersistentDataType.BYTE);}
    public boolean setSelection(Player p,int side,Location location){if(p==null||location==null||location.getWorld()==null||(side!=1&&side!=2))return false;Location[] points=selections.computeIfAbsent(p.getUniqueId(),u->new Location[2]);points[side-1]=location.clone();return true;}
    public boolean createArena(String name, Player requester) throws IOException {
        String key = FFAPlugin.key(name);
        if (!name.matches("[A-Za-z0-9_-]{1,32}"))
            throw new IllegalArgumentException("Arena names may contain letters, numbers, _ and - (up to 32 characters).");
        if (captureStreams.containsKey(key)) throw new IllegalArgumentException("A duel arena capture is already running.");
        Location[] points = selections.get(requester.getUniqueId());
        if (points == null || points[0] == null || points[1] == null || !points[0].getWorld().equals(points[1].getWorld()))
            throw new IllegalArgumentException("Select both corners in one world with /dueladmin wand.");

        World world = points[0].getWorld();
        int minX = Math.min(points[0].getBlockX(), points[1].getBlockX()), maxX = Math.max(points[0].getBlockX(), points[1].getBlockX());
        int minY = Math.min(points[0].getBlockY(), points[1].getBlockY()), maxY = Math.max(points[0].getBlockY(), points[1].getBlockY());
        int minZ = Math.min(points[0].getBlockZ(), points[1].getBlockZ()), maxZ = Math.max(points[0].getBlockZ(), points[1].getBlockZ());
        if (minY < world.getMinHeight() || maxY >= world.getMaxHeight())
            throw new IllegalArgumentException("Selection is outside the world's build height.");
        long volume;
        try {
            volume = Math.multiplyExact(Math.multiplyExact((long) maxX - minX + 1, (long) maxY - minY + 1), (long) maxZ - minZ + 1);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("Selection is too large.");
        }

        TemplateBounds bounds = new TemplateBounds(2, world.getName(), minX, minY, minZ, maxX, maxY, maxZ, volume);
        CaptureJob job = new CaptureJob(key, name, world, bounds, requester);
        captureStreams.put(key, job.out);
        job.begin();
        return true;
    }
    public void deleteArena(String name){String k=FFAPlugin.key(name);Closeable stream=captureStreams.remove(k);if(stream!=null)try{stream.close();}catch(IOException ignored){}config.set(k,null);arenaProperties.set(k,null);for(String kit:getKitNames())if(kitBindings.getString(kit,"").equalsIgnoreCase(k))kitBindings.set(kit,null);saveArenaProperties();saveKitBindings();try{Files.deleteIfExists(snapshotFile(k).toPath());Files.deleteIfExists(new File(snapshotFile(k).getPath()+".tmp").toPath());}catch(IOException ex){plugin.getLogger().warning("Could not delete duel template: "+ex.getMessage());}save();invalidateSnapshot(k);}
    public void invalidateSnapshot(String arena){if(Objects.equals(cachedTemplateName,FFAPlugin.key(arena))){cachedTemplateName=null;cachedTemplate=null;}}
    public void setSpawn(String arena,int side,Location loc){
        if(loc==null||loc.getWorld()==null||side<1||side>2)throw new IllegalArgumentException("Set side 1 or 2 in a loaded world.");
        File snapshot=snapshotFile(arena);if(!snapshot.isFile())throw new IllegalArgumentException("Create the duel arena template first with /dueladmin create "+arena+".");
        TemplateBounds bounds;
        try (TemplateReader reader = new TemplateReader(snapshot)) {
            bounds = reader.bounds;
        } catch (IOException ex) {
            throw new IllegalArgumentException("Could not read duel arena snapshot: " + ex.getMessage(), ex);
        }
        if (!loc.getWorld().getName().equals(bounds.worldName()))
            throw new IllegalArgumentException("Duel spawns must be in template world " + bounds.worldName() + ".");
        if (!bounds.contains(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()))
            throw new IllegalArgumentException("Duel spawn must be inside the region captured by /dueladmin create.");
        String path=FFAPlugin.key(arena)+".spawn"+side+".";
        config.set(path+"world",loc.getWorld().getName());config.set(path+"x",loc.getX());config.set(path+"y",loc.getY());config.set(path+"z",loc.getZ());config.set(path+"yaw",loc.getYaw());config.set(path+"pitch",loc.getPitch());save();
    }
    private Location spawn(String arena,int side){String path=FFAPlugin.key(arena)+".spawn"+side+".";World w=Bukkit.getWorld(config.getString(path+"world",""));if(w==null||!config.contains(path+"x"))return null;return new Location(w,config.getDouble(path+"x"),config.getDouble(path+"y"),config.getDouble(path+"z"),(float)config.getDouble(path+"yaw"),(float)config.getDouble(path+"pitch"));}
    public boolean inDuel(Player p){return p!=null&&matches.containsKey(p.getUniqueId());}
    public void updateScoreboardFor(Player p){Match match=matches.get(p.getUniqueId());if(match!=null)updateScoreboard(p,match);}
    public void shutdown(){Set<Match> active=new HashSet<>(matches.values());for(Match match:active)finish(match,null);for(Closeable stream:captureStreams.values())try{stream.close();}catch(IOException ignored){}for(String key:captureStreams.keySet())try{Files.deleteIfExists(new File(snapshotFile(key).getPath()+".tmp").toPath());}catch(IOException ignored){}}
    public boolean isQueued(Player p){return p!=null&&queued.containsKey(p.getUniqueId());}
    public boolean isQueued(Player p,boolean partyMode){if(p==null)return false;String groupId=queued.get(p.getUniqueId());return queue.stream().anyMatch(group->Objects.equals(group.id,groupId)&&group.party==partyMode);}
    public int maxPartySize(Player player){int configured=config.getInt("settings.party-max-size",MAX_PARTY_SIZE);int cap=configured<=0?MAX_PARTY_SIZE:Math.min(configured,MAX_PARTY_SIZE),permitted=0;if(player!=null)for(int size=2;size<=MAX_PARTY_SIZE;size++)if(player.hasPermission("duel.party.limit."+size))permitted=size;return permitted>0?Math.min(cap,permitted):cap;}
    public int queuedPlayersForKit(String kit,boolean partyMode){String key=FFAPlugin.key(kit);return queue.stream().filter(g->g.party==partyMode&&g.kit.equals(key)).mapToInt(g->g.players.size()).sum();}
    public int playingPlayersForKit(String kit,boolean partyMode){String key=FFAPlugin.key(kit);Set<UUID> ids=new HashSet<>();for(Match match:new HashSet<>(matches.values()))if(match.partyMode==partyMode&&match.kit.equals(key))for(UUID id:match.all())if(!match.departed.contains(id))ids.add(id);return ids.size();}
    public boolean canDamage(Player attacker,Player victim){if(attacker==null||victim==null)return false;Match a=matches.get(attacker.getUniqueId()),v=matches.get(victim.getUniqueId());return a!=null&&a==v&&a.active&&!a.dead.contains(attacker.getUniqueId())&&!a.dead.contains(victim.getUniqueId())&&!a.sameTeam(attacker.getUniqueId(),victim.getUniqueId())&&arenaRule(a.arena,"pvp");}
    public void joinSolo(Player p,String kit){joinQueue(p,List.of(p.getUniqueId()),kit,false);}
    public void toggleSoloQueue(Player p,String kit){if(inDuel(p)){p.sendMessage("§cYou are already playing a duel.");return;}String normalized=kit==null||kit.isBlank()?defaultKit():FFAPlugin.key(kit);String groupId=queued.get(p.getUniqueId());QueueGroup current=queue.stream().filter(g->Objects.equals(g.id,groupId)).findFirst().orElse(null);if(current!=null&&current.party){p.sendMessage("§cYour party is queued; use the Party Queue hand item to manage that queue.");return;}if(current!=null&&!current.party&&current.kit.equals(normalized)){leaveQueue(p);return;}if(current!=null)leaveQueue(p);joinQueue(p,List.of(p.getUniqueId()),normalized,false);}
    public void joinParty(Player p,List<UUID> party,String kit){
        if(party==null||party.size()<2){p.sendMessage("§cParty queue needs at least two party members.");return;}
        if(!Objects.equals(plugin.parties().leader(p.getUniqueId()),p.getUniqueId())){p.sendMessage("§cOnly the party leader can queue the party.");return;}
        int limit=maxPartySize(p);if(party.size()>limit){p.sendMessage("§cYour party exceeds the maximum of "+limit+" players.");return;}
        for(UUID id:party){Player member=Bukkit.getPlayer(id);if(member==null||!member.isOnline()){p.sendMessage("§cAll party members must be online.");return;}if(plugin.inArena(member)||inDuel(member)||isQueued(member)){p.sendMessage("§cEvery party member must be outside FFA, duels, and queues.");return;}}
        if(!hasKit(kit==null||kit.isBlank()?defaultKit():kit)){p.sendMessage("§cThat duel kit does not exist.");return;}
        QueueGroup group=new QueueGroup(UUID.randomUUID().toString(),List.copyOf(party),kit==null||kit.isBlank()?defaultKit():FFAPlugin.key(kit),"",true);
        for(UUID id:party){Player member=Bukkit.getPlayer(id);if(member!=null)member.sendMessage("§aStarting party free-for-all with kit §f"+group.kit+"§a. Everyone is an opponent.");}
        startMatch(group,null,true);
    }
    public void togglePartyQueue(Player p,List<UUID> party,String kit){if(inDuel(p)){p.sendMessage("§cYour party is already playing a duel.");return;}String normalized=kit==null||kit.isBlank()?defaultKit():FFAPlugin.key(kit);for(UUID member:party){Player queuedPlayer=Bukkit.getPlayer(member);if(queuedPlayer!=null&&isQueued(queuedPlayer)){p.sendMessage("§cA party member is already in the 1v1 queue; leave that queue first.");return;}}joinParty(p,party,normalized);}
    private void joinQueue(Player caller,List<UUID> ids,String rawKit,boolean party){
        String kit=rawKit==null||rawKit.isBlank()?defaultKit():FFAPlugin.key(rawKit);
        if(kit.isBlank()||!hasKit(kit)){caller.sendMessage("§cNo usable duel kit found. Create a separate kit with /dueladmin kitcreate <name>.");return;}
        for(UUID id:ids){Player member=Bukkit.getPlayer(id);if(member==null||plugin.inArena(member)||inDuel(member)||isQueued(member)){caller.sendMessage("§cEvery member must be online and outside FFA, duels, and queues.");return;}}
        if(!hasReadyArena()){caller.sendMessage("§cNo duel arena is ready. Admin: create a template and set both spawns with /dueladmin.");return;}
        String groupId=UUID.randomUUID().toString();QueueGroup group=new QueueGroup(groupId,List.copyOf(ids),kit,"",party);
        queue.add(group);for(UUID id:ids)queued.put(id,groupId);
        for(UUID id:ids){Player member=Bukkit.getPlayer(id);if(member!=null)member.sendMessage("§aQueued for "+(party?"party free-for-all":"1v1")+" duels with kit §f"+kit+"§a.");}
        pair(group);
    }
    private String defaultKit(){return getKitNames().stream().sorted(String.CASE_INSENSITIVE_ORDER).findFirst().orElse("");}
    private boolean hasReadyArena(){return getArenaNames().stream().anyMatch(name->spawn(name,1)!=null&&spawn(name,2)!=null);}
    public String boundArena(String kit){return kitBindings.getString(FFAPlugin.key(kit),"");}
    public void bindKitArena(String kit,String arena){String k=FFAPlugin.key(kit),a=FFAPlugin.key(arena);if(!hasKit(k))throw new IllegalArgumentException("Unknown duel kit.");if(!getArenaNames().contains(a))throw new IllegalArgumentException("Arena must have a saved template and both spawns.");kitBindings.set(k,a);saveKitBindings();}
    private String selectArena(String kit){String bound=boundArena(kit);List<String> eligible=getArenaNames().stream().filter(name->spawn(name,1)!=null&&spawn(name,2)!=null).filter(name->bound.isBlank()?getKitNames().stream().map(this::boundArena).filter(v->!v.isBlank()).noneMatch(name::equalsIgnoreCase):name.equalsIgnoreCase(bound)).sorted(String.CASE_INSENSITIVE_ORDER).toList();if(eligible.isEmpty())return null;Set<String> busy=new HashSet<>();for(Match match:new HashSet<>(matches.values()))if(!match.ended)busy.add(FFAPlugin.key(match.arena));List<String> unused=eligible.stream().filter(name->!busy.contains(FFAPlugin.key(name))).toList();List<String> choices=unused.isEmpty()?eligible:unused;return choices.get(Math.floorMod(nextArenaIndex++,choices.size()));}
    private World instanceWorld()throws IOException{String name=config.getString("settings.instance-world","ShivajiFFA_Duels");World world=Bukkit.getWorld(name);if(world==null)world=new WorldCreator(name).type(WorldType.FLAT).createWorld();if(world==null)throw new IOException("Could not create duel instance world "+name);world.setGameRule(GameRule.DO_MOB_SPAWNING,false);world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE,false);world.setGameRule(GameRule.DO_WEATHER_CYCLE,false);world.setTime(6000);world.setStorm(false);return world;}
    public Location waitingSpawn(){
        String path="settings.waiting-spawn.";
        String worldName=config.getString(path+"world","");
        World world=Bukkit.getWorld(worldName);
        if(world==null||!config.contains(path+"x"))return plugin.getSpawn();
        return new Location(world,config.getDouble(path+"x"),config.getDouble(path+"y"),config.getDouble(path+"z"),
                (float)config.getDouble(path+"yaw"),(float)config.getDouble(path+"pitch"));
    }
    public void setWaitingSpawn(Location location){
        if(location==null||location.getWorld()==null)throw new IllegalArgumentException("Waiting spawn must be in a loaded world.");
        String path="settings.waiting-spawn.";
        config.set(path+"world",location.getWorld().getName());config.set(path+"x",location.getX());config.set(path+"y",location.getY());
        config.set(path+"z",location.getZ());config.set(path+"yaw",location.getYaw());config.set(path+"pitch",location.getPitch());save();
    }
    public void clearWaitingSpawn(){config.set("settings.waiting-spawn",null);save();}
    private void sendToWaitingSpawn(Player player){
        Location waiting=waitingSpawn();
        if(waiting==null)return;
        player.closeInventory();player.teleport(waiting);player.setGameMode(GameMode.ADVENTURE);
        player.setFlying(false);player.setAllowFlight(false);player.setInvulnerable(true);
    }
    public boolean isAtWaitingSpawn(Player player){
        if(player==null||!inDuel(player))return false;
        Match match=matches.get(player.getUniqueId());
        Location waiting=waitingSpawn();
        return match!=null&&!match.active&&waiting!=null&&player.getWorld().equals(waiting.getWorld())&&player.getLocation().distanceSquared(waiting)<=64.0;
    }
    public boolean isInWaitingSpawnProtection(Location location){
        Location waiting=waitingSpawn();
        return plugin.spawnProtectionEnabled()&&waiting!=null&&location!=null&&waiting.getWorld().equals(location.getWorld())&&location.distanceSquared(waiting)<=((double)plugin.spawnProtectionRadius()*plugin.spawnProtectionRadius());
    }
    private void pair(QueueGroup newlyQueued){
        if(newlyQueued.party)return;QueueGroup opponent=null;for(QueueGroup candidate:queue){if(candidate==newlyQueued||candidate.party||!candidate.kit.equals(newlyQueued.kit))continue;opponent=candidate;break;}
        if(opponent==null)return;
        queue.remove(newlyQueued);queue.remove(opponent);for(UUID id:newlyQueued.players)queued.remove(id);for(UUID id:opponent.players)queued.remove(id);
        startMatch(newlyQueued,opponent);
    }
    public void leaveQueue(Player p){String id=queued.remove(p.getUniqueId());if(id==null){Match match=matches.get(p.getUniqueId());if(match!=null){if(match.partyFfa)leavePartyFfa(p,match,true);else finish(match,p.getUniqueId());p.sendMessage("§eYou left the duel.");}else p.sendMessage("§7You are not queued or in a duel.");return;}QueueGroup group=queue.stream().filter(g->g.id.equals(id)).findFirst().orElse(null);if(group!=null){queue.remove(group);for(UUID member:group.players){queued.remove(member);Player online=Bukkit.getPlayer(member);if(online!=null&&online!=p)online.sendMessage("§eYour party queue was cancelled.");}}p.sendMessage("§eQueue cancelled.");}
    public void handleQuit(Player p){if(isQueued(p))leaveQueue(p);Match match=matches.get(p.getUniqueId());if(match!=null){if(match.partyFfa)leavePartyFfa(p,match,false);else finish(match,p.getUniqueId());}}
    public void handleDeath(Player p){Match match=matches.get(p.getUniqueId());if(match==null)return;UUID id=p.getUniqueId();match.dead.add(id);if(match.partyFfa){long alive=match.teamOne.stream().filter(member->!match.dead.contains(member)&&!match.departed.contains(member)).count();if(alive<=1)finish(match,id);else p.sendMessage("§eYou were eliminated; you will spectate until the party FFA ends.");return;}boolean teamOut=match.teamOne.contains(id)?match.teamOne.stream().allMatch(match.dead::contains):match.teamTwo.stream().allMatch(match.dead::contains);if(teamOut)finish(match,id);else{for(UUID teammate:(match.teamOne.contains(id)?match.teamOne:match.teamTwo)){Player ally=Bukkit.getPlayer(teammate);if(ally!=null&&teammate.equals(id))ally.sendMessage("§eYou are eliminated; you will spectate until the match ends.");}}}
    private void leavePartyFfa(Player player,Match match,boolean restore){UUID id=player.getUniqueId();match.dead.add(id);match.departed.add(id);matches.remove(id);PlayerState state=savedStates.remove(id);if(restore&&player.isOnline()&&!player.isDead()&&state!=null){state.restore(player);plugin.applyPreferences(player);}long alive=match.teamOne.stream().filter(member->!match.dead.contains(member)&&!match.departed.contains(member)).count();if(alive<=1)finish(match,id);}
    public void markDirectSpawnDeath(Player player){if(player!=null)directSpawnDeaths.add(player.getUniqueId());}
    public boolean handleRespawn(org.bukkit.event.player.PlayerRespawnEvent event){UUID id=event.getPlayer().getUniqueId();if(directSpawnDeaths.remove(id)){Match active=matches.get(id);if(active!=null&&active.partyFfa)leavePartyFfa(event.getPlayer(),active,false);else if(active!=null)finish(active,id);restoreAfterRespawn.remove(id);savedStates.remove(id);Location lobby=plugin.getSpawn();if(lobby!=null)event.setRespawnLocation(lobby);Bukkit.getScheduler().runTask(plugin,()->{Player p=event.getPlayer();if(p.isOnline()){plugin.leaveArena(p);plugin.giveLobbyItems(p);plugin.applyPreferences(p);}});return true;}Match active=matches.get(id);if(active!=null&&active.dead.contains(id)){Location spectator=spawn(active.arena,active.partyFfa||active.teamOne.contains(id)?1:2);if(spectator!=null)event.setRespawnLocation(shift(spectator,active.dx,active.dz,active.world));Bukkit.getScheduler().runTask(plugin,()->{Player p=event.getPlayer();if(p.isOnline())p.setGameMode(GameMode.SPECTATOR);});return true;}if(!restoreAfterRespawn.remove(id))return false;PlayerState state=savedStates.remove(id);if(state!=null){Location mainSpawn=plugin.getSpawn();event.setRespawnLocation(mainSpawn==null?state.location:mainSpawn);Bukkit.getScheduler().runTask(plugin,()->{Player p=event.getPlayer();if(p.isOnline()){state.restore(p);if(mainSpawn!=null)p.teleport(mainSpawn);plugin.giveLobbyItems(p);}});}plugin.applyPreferences(event.getPlayer());return true;}
    public void handleJoin(Player p){PlayerState state=savedStates.remove(p.getUniqueId());restoreAfterRespawn.remove(p.getUniqueId());if(state!=null)Bukkit.getScheduler().runTask(plugin,()->{if(p.isOnline()){state.restore(p);plugin.applyPreferences(p);}});}
    public void handleSpawn(Player p){Match match=matches.get(p.getUniqueId());if(match!=null){if(match.partyFfa)leavePartyFfa(p,match,true);else finish(match,p.getUniqueId());}if(isQueued(p))leaveQueue(p);}
    private void startMatch(QueueGroup one,QueueGroup two){startMatch(one,two,false);}
    private void startMatch(QueueGroup one,QueueGroup two,boolean partyFfa){
        String selected=selectArena(one.kit);if(selected==null){if(two==null)notify(one,"§cNo duel arena is available; queue again after setup.");else notify(one,two,"§cNo duel arena is available anymore; queue again after setup.");return;}one=new QueueGroup(one.id,one.players,one.kit,selected,one.party);if(two!=null)two=new QueueGroup(two.id,two.players,two.kit,selected,two.party);
        long id=nextMatch++;File template=snapshotFile(FFAPlugin.key(one.arena));if(!template.isFile()){String error="Duel template file is missing.";if(two==null)notify(one,"§cDuel template load failed: "+error);else notify(one,two,"§cDuel template load failed: "+error);return;}
        final Match match=new Match(id,one,two,partyFfa);List<UUID> participants=two==null?one.players:concat(one.players,two.players);for(UUID uuid:participants){matches.put(uuid,match);Player p=Bukkit.getPlayer(uuid);if(p!=null){savedStates.put(uuid,new PlayerState(p));sendToWaitingSpawn(p);}}
        if(two==null)notify(one,"§ePreparing your party free-for-all arena copy #"+id+"...");else notify(one,two,"§ePreparing isolated arena copy #"+id+"...");for(UUID uuid:participants){Player joining=Bukkit.getPlayer(uuid);if(joining!=null)joining.sendTitle("§eJoining...","§7Preparing your arena",0,40,10);}
        try{new CopyJob(match,template).begin();}catch(Exception ex){finish(match,null);plugin.getLogger().warning("Could not begin duel arena copy: "+ex.getMessage());}
    }
    private final class CaptureJob {
        final String key, name;
        final World world;
        final TemplateBounds bounds;
        final Player requester;
        final File target, temp;
        final DataOutputStream out;
        private long runLength;
        private BlockData runState;

        CaptureJob(String key, String name, World world, TemplateBounds bounds, Player requester) throws IOException {
            this.key = key;
            this.name = name;
            this.world = world;
            this.bounds = bounds;
            this.requester = requester;
            target = snapshotFile(key);
            temp = new File(target.getPath() + ".tmp");
            out = new DataOutputStream(new FastGzip(new FileOutputStream(temp)));
            try {
                bounds.write(out);
            } catch (IOException ex) {
                closeQuietly(out);
                Files.deleteIfExists(temp.toPath());
                throw ex;
            }
        }

        void begin() {
            int minChunkX = bounds.minX() >> 4, minChunkZ = bounds.minZ() >> 4;
            List<CompletableFuture<Chunk>> loads = new ArrayList<>();
            for (int cx = minChunkX; cx <= bounds.maxX() >> 4; cx++)
                for (int cz = minChunkZ; cz <= bounds.maxZ() >> 4; cz++)
                    loads.add(world.getChunkAtAsync(cx, cz));
            CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).whenComplete((ignored, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
                if (error != null) {
                    failed(new IOException("could not load selection chunks", error));
                    return;
                }
                if (captureStreams.get(key) != out) return;
                ChunkSnapshot[][] chunks = new ChunkSnapshot[(bounds.maxX() >> 4) - minChunkX + 1][(bounds.maxZ() >> 4) - minChunkZ + 1];
                for (CompletableFuture<Chunk> load : loads) {
                    Chunk chunk = load.join();
                    chunks[chunk.getX() - minChunkX][chunk.getZ() - minChunkZ] = chunk.getChunkSnapshot(false, false, false);
                }
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(chunks, minChunkX, minChunkZ));
            }));
        }

        private void write(ChunkSnapshot[][] chunks, int minChunkX, int minChunkZ) {
            try {
                TemplateCursor cursor = new TemplateCursor(bounds);
                for (long i = 0; i < bounds.volume(); i++) {
                    ChunkSnapshot chunk = chunks[(cursor.x >> 4) - minChunkX][(cursor.z >> 4) - minChunkZ];
                    append(chunk.getBlockData(cursor.x & 15, cursor.y, cursor.z & 15));
                    cursor.advance();
                }
                writeRun();
                out.close();
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                Bukkit.getScheduler().runTask(plugin, this::saved);
            } catch (Exception ex) {
                Bukkit.getScheduler().runTask(plugin, () -> failed(ex));
            }
        }

        private void append(BlockData state) throws IOException {
            if (state.equals(runState)) {
                runLength++;
                return;
            }
            writeRun();
            runState = state;
            runLength = 1;
        }

        private void writeRun() throws IOException {
            if (runLength == 0) return;
            out.writeLong(runLength);
            out.writeUTF(runState.getAsString());
        }

        private void saved() {
            if (!captureStreams.remove(key, out)) {
                // The arena was deleted while we were writing it.
                try {
                    Files.deleteIfExists(target.toPath());
                } catch (IOException ignored) {
                }
                return;
            }
            config.set(key + ".name", name);
            config.set(key + ".world", world.getName());
            config.set(key + ".spawn1", null);
            config.set(key + ".spawn2", null);
            save();
            invalidateSnapshot(key);
            if (requester.isOnline())
                requester.sendMessage("§aDuel arena template saved: §f" + name + " §7(" + bounds.volume() + " blocks). Set both duel spawns again with /dueladmin spawn.");
        }

        private void failed(Exception ex) {
            boolean deleted = !captureStreams.remove(key, out);
            closeQuietly(out);
            try {
                Files.deleteIfExists(temp.toPath());
            } catch (IOException ignored) {
            }
            if (deleted) return;
            plugin.getLogger().warning("Duel arena capture failed for " + key + ": " + ex.getMessage());
            if (requester.isOnline()) requester.sendMessage("§cDuel arena capture failed: " + ex.getMessage());
        }
    }

    private record TemplateBounds(int version, String worldName, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, long volume) {
        static TemplateBounds read(DataInputStream in) throws IOException {
            int version = in.readInt();
            if (version != 1 && version != 2) throw new IOException("Unsupported snapshot version " + version);
            String worldName = in.readUTF();
            int minX = in.readInt(), minY = in.readInt(), minZ = in.readInt();
            int maxX = in.readInt(), maxY = in.readInt(), maxZ = in.readInt();
            long volume = version == 1 ? in.readInt() : in.readLong();
            return new TemplateBounds(version, worldName, minX, minY, minZ, maxX, maxY, maxZ, volume);
        }

        void write(DataOutputStream out) throws IOException {
            out.writeInt(version);
            out.writeUTF(worldName);
            out.writeInt(minX);
            out.writeInt(minY);
            out.writeInt(minZ);
            out.writeInt(maxX);
            out.writeInt(maxY);
            out.writeInt(maxZ);
            out.writeLong(volume);
        }

        boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }
    }

    // Template files store blocks with Z varying fastest, then X, then Y.
    private static final class TemplateCursor {
        final TemplateBounds bounds;
        int x, y, z;

        TemplateCursor(TemplateBounds bounds) {
            this.bounds = bounds;
            x = bounds.minX();
            y = bounds.minY();
            z = bounds.minZ();
        }

        void advance() {
            if (z < bounds.maxZ()) {
                z++;
                return;
            }
            z = bounds.minZ();
            if (x < bounds.maxX()) {
                x++;
                return;
            }
            x = bounds.minX();
            y++;
        }
    }

    private static final class TemplateReader implements Closeable {
        final TemplateBounds bounds;
        private final DataInputStream in;
        private final Map<String, BlockData> parsed = new HashMap<>();
        private BlockData run;
        private long runLeft;

        TemplateReader(File file) throws IOException {
            in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(file), 65536), 65536));
            try {
                bounds = TemplateBounds.read(in);
            } catch (IOException ex) {
                in.close();
                throw ex;
            }
        }

        BlockData next() throws IOException {
            if (bounds.version() == 1) return readLegacyBlock();
            if (runLeft == 0) {
                runLeft = in.readLong();
                if (runLeft < 1) throw new IOException("Bad run length in snapshot");
                run = parsed.computeIfAbsent(in.readUTF(), Bukkit::createBlockData);
            }
            runLeft--;
            return run;
        }

        private BlockData readLegacyBlock() throws IOException {
            String material = in.readUTF(), encoded = in.readUTF();
            try {
                return Bukkit.createBlockData(encoded);
            } catch (IllegalArgumentException ex) {
                Material type = Material.matchMaterial(material);
                if (type == null) throw new IOException("Invalid block in template: " + material);
                return type.createBlockData();
            }
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    private static void closeQuietly(Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException ignored) {
        }
    }
    private static final class FastGzip extends GZIPOutputStream{FastGzip(OutputStream out)throws IOException{super(out,65536);def.setLevel(Deflater.BEST_SPEED);}}
    private List<UUID> concat(List<UUID>a,List<UUID>b){List<UUID> out=new ArrayList<>(a);out.addAll(b);return out;}
    private void notify(QueueGroup group,String message){for(UUID id:group.players){Player p=Bukkit.getPlayer(id);if(p!=null)p.sendMessage(message);}}
    private void notify(QueueGroup a,QueueGroup b,String message){for(UUID id:concat(a.players,b.players)){Player p=Bukkit.getPlayer(id);if(p!=null)p.sendMessage(message);}}
    public String matchArena(Player p){Match m=p==null?null:matches.get(p.getUniqueId());return m==null?"":m.arena;}
    public boolean isArenaBlock(Player player,org.bukkit.block.Block block){Match m=matches.get(player.getUniqueId());return m!=null&&m.active&&!m.ended&&m.world==block.getWorld()&&block.getX()>=m.minX+m.dx&&block.getX()<=m.maxX+m.dx&&block.getY()>=m.minY&&block.getY()<=m.maxY&&block.getZ()>=m.minZ+m.dz&&block.getZ()<=m.maxZ+m.dz;}
    private boolean inside(Match match,Location location){return match!=null&&location!=null&&location.getWorld()==match.world&&location.getBlockX()>=match.minX+match.dx&&location.getBlockX()<=match.maxX+match.dx&&location.getBlockY()>=match.minY&&location.getBlockY()<=match.maxY&&location.getBlockZ()>=match.minZ+match.dz&&location.getBlockZ()<=match.maxZ+match.dz;}
    private Match matchAt(Location location){if(location==null)return null;for(Match match:new HashSet<>(matches.values()))if(!match.ended&&inside(match,location))return match;return null;}
    public boolean isDuelArenaLocation(Location location){return matchAt(location)!=null;}
    public boolean explosionsAllowedAt(Location location){Match match=matchAt(location);return match!=null&&arenaRule(match.arena,"explosions");}
    public boolean explosionBlockInside(Location explosion,org.bukkit.block.Block block){Match match=matchAt(explosion);return match!=null&&inside(match,block.getLocation());}
    public boolean canHitCrystal(Player attacker,org.bukkit.entity.EnderCrystal crystal){Match match=attacker==null?null:matches.get(attacker.getUniqueId());return match!=null&&match.active&&!match.ended&&arenaRule(match.arena,"explosions")&&inside(match,crystal.getLocation());}
    public boolean canCrystalDamage(Player victim,org.bukkit.entity.EnderCrystal crystal){Match match=victim==null?null:matches.get(victim.getUniqueId());return match!=null&&match.active&&!match.ended&&arenaRule(match.arena,"explosions")&&inside(match,crystal.getLocation());}
    private abstract class PasteJob implements Runnable {
        final Match match;
        final TemplateReader reader;
        private TemplateCursor cursor;
        private BukkitTask task;
        private long pasted;

        PasteJob(Match match, TemplateReader reader) {
            this.match = match;
            this.reader = reader;
        }

        BukkitTask start() {
            cursor = new TemplateCursor(reader.bounds);
            return task = Bukkit.getScheduler().runTaskTimer(plugin, this, 1L, 1L);
        }

        @Override
        public void run() {
            long started = System.nanoTime();
            try {
                long deadline = arenaWorkDeadline(COPY_BUDGET_NANOS);
                long total = reader.bounds.volume();
                for (int budget = BLOCKS_PER_TICK; budget > 0 && pasted < total && System.nanoTime() < deadline; budget--) {
                    Block block = match.world.getBlockAt(cursor.x + match.dx, cursor.y, cursor.z + match.dz);
                    BlockData data = reader.next();
                    // Most of a template is air landing on air, and a reset only differs where players built or broke.
                    if (block.getType() != data.getMaterial() || !block.getBlockData().equals(data)) block.setBlockData(data, false);
                    cursor.advance();
                    pasted++;
                }
                if (pasted >= total) {
                    stop();
                    completed();
                }
            } catch (Exception ex) {
                stop();
                failed(ex);
            } finally {
                recordArenaWork(started);
            }
        }

        private void stop() {
            task.cancel();
            closeQuietly(reader);
        }

        abstract void completed();

        abstract void failed(Exception ex);
    }

    private final class CopyJob extends PasteJob {
        private long nextTitleTick;

        CopyJob(Match match, File template) throws IOException {
            super(match, new TemplateReader(template));
            try {
                placeInCell();
            } catch (IOException | RuntimeException ex) {
                closeQuietly(reader);
                throw ex;
            }
        }

        private void placeInCell() throws IOException {
            TemplateBounds bounds = reader.bounds;
            if (Bukkit.getWorld(bounds.worldName()) == null) throw new IOException("Template world is not loaded: " + bounds.worldName());
            World world = instanceWorld();
            long width = (long) bounds.maxX() - bounds.minX() + 1;
            long height = (long) bounds.maxY() - bounds.minY() + 1;
            long depth = (long) bounds.maxZ() - bounds.minZ() + 1;
            long volume;
            try {
                volume = Math.multiplyExact(Math.multiplyExact(width, height), depth);
            } catch (ArithmeticException ex) {
                throw new IOException("Invalid template bounds.", ex);
            }
            if (width < 1 || height < 1 || depth < 1 || bounds.volume() != volume)
                throw new IOException("Snapshot block count does not match its bounds.");
            if (bounds.minY() < world.getMinHeight() || bounds.maxY() >= world.getMaxHeight())
                throw new IOException("Template Y bounds do not fit the duel world.");
            if (width > GRID_STEP - 256 || depth > GRID_STEP - 256)
                throw new IOException("Template exceeds the 7936-block instance grid size.");

            boolean arenaInUse = matches.values().stream()
                    .anyMatch(other -> other != match && !other.ended && other.arena.equalsIgnoreCase(match.arena));
            Long freeCell = arenaInUse ? null : freeInstances.poll();
            long cell = freeCell == null ? nextInstance++ : freeCell;
            match.instanceCell = cell;
            match.dx = 64 + (int) ((cell % 64) * GRID_STEP) - bounds.minX();
            match.dz = 64 + (int) ((cell / 64 + 1) * GRID_STEP) - bounds.minZ();
            match.minX = bounds.minX();
            match.minY = bounds.minY();
            match.minZ = bounds.minZ();
            match.maxX = bounds.maxX();
            match.maxY = bounds.maxY();
            match.maxZ = bounds.maxZ();
            match.world = world;
        }

        void begin() {
            TemplateBounds bounds = reader.bounds;
            List<CompletableFuture<Chunk>> loads = new ArrayList<>();
            for (int cx = (bounds.minX() + match.dx) >> 4; cx <= (bounds.maxX() + match.dx) >> 4; cx++)
                for (int cz = (bounds.minZ() + match.dz) >> 4; cz <= (bounds.maxZ() + match.dz) >> 4; cz++)
                    loads.add(match.world.getChunkAtAsync(cx, cz));
            CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new))
                    .whenComplete((ignored, error) -> Bukkit.getScheduler().runTask(plugin, () -> chunksLoaded(loads, error)));
        }

        private void chunksLoaded(List<CompletableFuture<Chunk>> loads, Throwable error) {
            if (match.ended || error != null) {
                closeQuietly(reader);
                if (error != null) failed(new IOException("could not load arena chunks", error));
                return;
            }
            for (CompletableFuture<Chunk> load : loads) {
                Chunk chunk = load.join();
                chunk.addPluginChunkTicket(plugin);
                match.pinnedChunks.add(chunk);
            }
            match.copyTask = start();
        }

        @Override
        public void run() {
            long tick = Bukkit.getCurrentTick();
            if (tick >= nextTitleTick) {
                nextTitleTick = tick + 20;
                showTitle(match, "§eGenerating Arena", "§7Please wait while the duel arena is prepared", 40, 0);
            }
            super.run();
        }

        @Override
        void completed() {
            showTitle(match, "§aArena Ready", "§7Teleporting you now", 20, 5);
            teleportAndStart(match);
        }

        @Override
        void failed(Exception ex) {
            plugin.getLogger().warning("Duel arena copy failed: " + ex.getMessage());
            finish(match, null);
        }
    }

    private final class ResetJob extends PasteJob {
        ResetJob(Match match, File template) throws IOException {
            super(match, new TemplateReader(template));
            TemplateBounds b = reader.bounds;
            if (b.volume() < 1 || b.minX() != match.minX || b.minY() != match.minY || b.minZ() != match.minZ
                    || b.maxX() != match.maxX || b.maxY() != match.maxY || b.maxZ() != match.maxZ) {
                closeQuietly(reader);
                throw new IOException("Snapshot bounds changed since arena copy.");
            }
        }

        @Override
        void completed() {
            removeArenaDrops(match);
            freeInstances.add(match.instanceCell);
            unpinChunks(match);
        }

        @Override
        void failed(Exception ex) {
            unpinChunks(match);
            plugin.getLogger().warning("Duel arena reset failed for match #" + match.id + "; instance cell will not be reused: " + ex.getMessage());
        }
    }

    private void unpinChunks(Match match) {
        for (Chunk chunk : match.pinnedChunks) chunk.removePluginChunkTicket(plugin);
        match.pinnedChunks.clear();
    }

    private void showTitle(Match match, String title, String subtitle, int stay, int fadeOut) {
        for (UUID id : match.all()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) player.sendTitle(title, subtitle, 0, stay, fadeOut);
        }
    }
    private void teleportAndStart(Match match){
        Location a=spawn(match.arena,1),b=spawn(match.arena,2);if(a==null||b==null){finish(match,null);return;}a=shift(a,match.dx,match.dz,match.world);b=shift(b,match.dx,match.dz,match.world);
        int split=(match.teamOne.size()+1)/2;
        for(int i=0;i<match.teamOne.size();i++){UUID id=match.teamOne.get(i);if(match.departed.contains(id))continue;Player p=Bukkit.getPlayer(id);if(p==null){finish(match,null);return;}Location target=match.partyFfa?(i<split?offset(a,i):offset(b,i-split)):offset(a,i);preparePlayer(p,target,match);}
        for(int i=0;i<match.teamTwo.size();i++){UUID id=match.teamTwo.get(i);if(match.departed.contains(id))continue;Player p=Bukkit.getPlayer(id);if(p==null){finish(match,null);return;}preparePlayer(p,offset(b,i),match);}
        final int[] countdown={match.partyFfa?10:5};match.countdown=Bukkit.getScheduler().runTaskTimer(plugin,()->{if(countdown[0]<=0){match.active=true;for(UUID id:match.all()){Player p=Bukkit.getPlayer(id);if(p!=null){p.setInvulnerable(false);p.sendTitle(arenaTitle(match.arena),arenaSubtitle(match.arena).replace("%kit%",match.kit),0,25,5);}}match.countdown.cancel();return;}for(UUID id:match.all()){Player p=Bukkit.getPlayer(id);if(p!=null)p.sendTitle("§e"+countdown[0],"§7Duel starts soon",0,20,0);}countdown[0]--;},0L,20L);
        match.boardTask=Bukkit.getScheduler().runTaskTimer(plugin,()->{if(match.ended)return;match.elapsed++;for(UUID id:match.all()){Player p=Bukkit.getPlayer(id);if(p!=null)updateScoreboard(p,match);}},20L,20L);
    }
    private void preparePlayer(Player p,Location target,Match match){p.closeInventory();p.teleport(target);p.setFlying(false);p.setAllowFlight(false);p.setGameMode(GameMode.SURVIVAL);p.getActivePotionEffects().forEach(effect->p.removePotionEffect(effect.getType()));giveKit(p,match.kit);p.setHealth(p.getMaxHealth());p.setFoodLevel(20);p.setFireTicks(0);p.setInvulnerable(true);updateScoreboard(p,match);}
    private Location shift(Location loc,int dx,int dz,World world){return new Location(world,loc.getX()+dx,loc.getY(),loc.getZ()+dz,loc.getYaw(),loc.getPitch());}
    private Location offset(Location l,int i){if(i==0)return l.clone();int index=i-1,column=index%5,row=index/5;return l.clone().add((column-2)*1.5,0,(row+1)*1.5);}
    private void updateScoreboard(Player p,Match match){if(!plugin.preference(p,"scoreboard"))return;UUID id=p.getUniqueId();Scoreboard board=match.scoreboards.get(id);Objective objective;if(board==null){board=Bukkit.getScoreboardManager().getNewScoreboard();objective=board.registerNewObjective("duel","dummy","§c§lDUEL");objective.setDisplaySlot(DisplaySlot.SIDEBAR);match.scoreboards.put(id,board);match.scoreboardLines.put(id,new HashSet<>());}else{objective=board.getObjective("duel");if(objective==null){objective=board.registerNewObjective("duel","dummy","§c§lDUEL");objective.setDisplaySlot(DisplaySlot.SIDEBAR);}}for(String previous:match.scoreboardLines.getOrDefault(id,Set.of()))board.resetScores(previous);Set<String> lines=new HashSet<>();String[] values={match.partyFfa?"§7Mode":"§7Opponent","§f"+match.opponentName(id),"§7Kit","§b"+match.kit,"§7Time","§f"+format(match.elapsed)};for(int i=0;i<values.length;i++){int score=6-i;objective.getScore(values[i]).setScore(score);lines.add(values[i]);}match.scoreboardLines.put(id,lines);p.setScoreboard(board);}
    private String format(int seconds){return String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);}
    private void removeArenaDrops(Match match){double minX=match.minX+match.dx,minY=match.minY,minZ=match.minZ+match.dz,maxX=match.maxX+match.dx+1.0,maxY=match.maxY+1.0,maxZ=match.maxZ+match.dz+1.0;org.bukkit.util.BoundingBox box=new org.bukkit.util.BoundingBox(minX,minY,minZ,maxX,maxY,maxZ);for(org.bukkit.entity.Entity entity:match.world.getNearbyEntities(box))if(entity instanceof org.bukkit.entity.Item||entity instanceof org.bukkit.entity.ExperienceOrb)entity.remove();}
    private void finish(Match match,UUID loser){if(match==null||match.ended)return;match.ended=true;if(match.copyTask!=null)match.copyTask.cancel();if(match.countdown!=null)match.countdown.cancel();if(match.boardTask!=null)match.boardTask.cancel();if(match.instanceCell>=0&&match.world!=null){try{match.resetTask=new ResetJob(match,snapshotFile(FFAPlugin.key(match.arena))).start();}catch(Exception ex){unpinChunks(match);plugin.getLogger().warning("Could not start duel arena reset for match #"+match.id+": "+ex.getMessage()+"; cell held to prevent dirty reuse.");}}
        Set<UUID> winners=Set.of();if(loser!=null){if(match.partyFfa)winners=match.all().stream().filter(id->!id.equals(loser)&&!match.dead.contains(id)&&!match.departed.contains(id)).collect(java.util.stream.Collectors.toSet());else winners=new HashSet<>(match.teamOne.contains(loser)?match.teamTwo:match.teamOne);}
        for(UUID id:match.all()){if(match.departed.contains(id))continue;matches.remove(id);Player p=Bukkit.getPlayer(id);PlayerState state=savedStates.get(id);if(p!=null){p.setInvulnerable(false);p.setFireTicks(0);if(p.isDead()){restoreAfterRespawn.add(id);}else{savedStates.remove(id);if(state!=null)state.restore(p);Location mainSpawn=plugin.getSpawn();if(mainSpawn!=null)p.teleport(mainSpawn);plugin.giveLobbyItems(p);plugin.applyPreferences(p);}p.sendMessage(loser==null?"§cDuel ended because the arena/player was unavailable.":winners.contains(id)?"§aYou won the duel!":match.partyFfa?"§cYou were eliminated from the party free-for-all.":"§cYour team lost the duel.");}else if(state!=null){if(id.equals(loser))restoreAfterRespawn.add(id);}}
        for(UUID id:winners){Player p=Bukkit.getPlayer(id);if(p!=null)p.sendTitle("§aVictory!","§7Duel complete",0,50,10);}
    }
    private final class Match{
        final long id;final QueueGroup one,two;final List<UUID> teamOne,teamTwo;final String kit,arena;final boolean partyMode,partyFfa;final Set<UUID> dead=new HashSet<>(),departed=new HashSet<>();final Map<UUID,Scoreboard> scoreboards=new HashMap<>();final List<Chunk> pinnedChunks=new ArrayList<>();final Map<UUID,Set<String>> scoreboardLines=new HashMap<>();boolean active,ended;int elapsed,dx,dz;long instanceCell=-1;World world;int minX,minY,minZ,maxX,maxY,maxZ;BukkitTask copyTask,countdown,boardTask,resetTask;
        Match(long id,QueueGroup one,QueueGroup two,boolean partyFfa){this.id=id;this.one=one;this.two=two;teamOne=one.players;teamTwo=two==null?List.of():two.players;kit=one.kit;arena=one.arena;partyMode=one.party;this.partyFfa=partyFfa;}
        List<UUID> all(){return concat(teamOne,teamTwo).stream().filter(id->!departed.contains(id)).toList();}boolean sameTeam(UUID a,UUID b){return !partyFfa&&(teamOne.contains(a)&&teamOne.contains(b)||teamTwo.contains(a)&&teamTwo.contains(b));}String opponentName(UUID p){if(partyFfa)return Math.max(0,(int)teamOne.stream().filter(id->!dead.contains(id)&&!departed.contains(id)&&!id.equals(p)).count())+" opponents";List<UUID> opp=teamOne.contains(p)?teamTwo:teamOne;return opp.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).map(Player::getName).reduce((a,b)->a+", "+b).orElse("Opponent");}
    }
    private record QueueGroup(String id,List<UUID> players,String kit,String arena,boolean party){}
    private static final class PlayerState{
        final Location location;final ItemStack[] inventory,armor;final ItemStack offhand;final GameMode mode;final double health;final int food,level;final float exp;final boolean allowFlight,flying,invulnerable;final List<org.bukkit.potion.PotionEffect> effects;
        PlayerState(Player p){location=p.getLocation().clone();inventory=cloneItems(p.getInventory().getStorageContents());armor=cloneItems(p.getInventory().getArmorContents());offhand=p.getInventory().getItemInOffHand()==null?null:p.getInventory().getItemInOffHand().clone();mode=p.getGameMode();health=p.getHealth();food=p.getFoodLevel();level=p.getLevel();exp=p.getExp();allowFlight=p.getAllowFlight();flying=p.isFlying();invulnerable=p.isInvulnerable();effects=new ArrayList<>(p.getActivePotionEffects());}
        static ItemStack[] cloneItems(ItemStack[] source){ItemStack[] out=new ItemStack[source.length];for(int i=0;i<source.length;i++)out[i]=source[i]==null?null:source[i].clone();return out;}
        void restore(Player p){p.teleport(location);p.getInventory().clear();p.getInventory().setStorageContents(cloneItems(inventory));p.getInventory().setArmorContents(cloneItems(armor));p.getInventory().setItemInOffHand(offhand==null?null:offhand.clone());p.setGameMode(mode);p.setAllowFlight(allowFlight);if(allowFlight)p.setFlying(flying);p.setInvulnerable(invulnerable);p.getActivePotionEffects().forEach(effect->p.removePotionEffect(effect.getType()));for(org.bukkit.potion.PotionEffect effect:effects)p.addPotionEffect(effect);p.setFoodLevel(food);p.setLevel(level);p.setExp(exp);p.setHealth(Math.max(1,Math.min(health,p.getMaxHealth())));p.updateInventory();}
    }
}
