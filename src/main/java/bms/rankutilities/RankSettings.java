package bms.rankutilities;

import java.io.*;
import java.nio.file.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;
import io.papermc.paper.event.player.AsyncChatEvent;
import com.destroystokyo.paper.event.entity.PhantomPreSpawnEvent;
import com.wikmor.lpcpro.model.PlayerSettings;
import com.wikmor.lpcpro.settings.PlayerSettingsManager;
import org.illustro.pixelprofile.PixelProfiler;
import org.illustro.pixelprofile.tpa.TpaManager;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.event.user.UserDataRecalculateEvent;

final class RankSettings implements Listener, CommandExecutor {
    static final String PERMISSION="bms.settings.use";
    enum Option {
        CHAT("Global chat",Material.PAPER,"Hide incoming player chat."),
        TP("Teleport requests",Material.ENDER_PEARL,"Block incoming teleport requests."),
        PHANTOMS("Phantoms",Material.PHANTOM_MEMBRANE,"Prevent natural phantoms spawning on you."),
        JOIN_QUIT("Join / quit messages",Material.OAK_DOOR,"Hide player join and leave messages."),
        BOSSBARS("Event boss bars",Material.END_ROD,"Hide optional event and announcement bars.","Boss health bars stay visible."),
        PM("Private messages",Material.WRITABLE_BOOK,"Block incoming private messages.");
        final String title;final Material icon;final List<String> detail;
        Option(String title,Material icon,String... detail){this.title=title;this.icon=icon;this.detail=List.of(detail);}
    }
    static final int[] SLOTS={10,12,14,28,30,32};
    static final class Menu implements InventoryHolder {
        final UUID owner; Inventory inventory;
        Menu(UUID owner){this.owner=owner;}
        public Inventory getInventory(){return inventory;}
    }
    final JavaPlugin plugin;
    // All preferences and native override bookkeeping are main-thread only.
    final Map<UUID,EnumSet<Option>> preferences=new HashMap<>();
    final Map<UUID,Map<String,Boolean>> baselines=new HashMap<>();
    // Immutable snapshots for asynchronous chat and packet handling; never access Bukkit permissions there.
    final Map<UUID,Set<Option>> active=new ConcurrentHashMap<>();
    final Map<UUID,Long> clickTimes=new HashMap<>();
    final PlayerSettingsManager lpc=PlayerSettingsManager.getInstance();
    TpaManager tpa;Field disabledField;
    BossBarFilter bars;
    boolean dirty;
    RankSettings(JavaPlugin plugin){this.plugin=plugin;}
    void start(){
        load();
        try {
            tpa=((PixelProfiler)Bukkit.getPluginManager().getPlugin("PixelProfiler")).getTpaManager();
            disabledField=TpaManager.class.getDeclaredField("tpaDisabled");disabledField.setAccessible(true);
            if(tpa==null)throw new IllegalStateException("PixelProfiler TPA manager unavailable");
            disabledField.get(tpa); // Fail clearly at startup if this installed API changes.
        }catch(ReflectiveOperationException e){throw new IllegalStateException("Cannot inspect native TPA state",e);}
        bars=new BossBarFilter(plugin,id->enabled(id,Option.BOSSBARS));bars.start();
        Bukkit.getPluginManager().registerEvents(this,plugin);
        plugin.getCommand("settings").setExecutor(this);
        LuckPermsProvider.get().getEventBus().subscribe(plugin,UserDataRecalculateEvent.class,e->{
            UUID id=e.getUser().getUniqueId();
            Bukkit.getScheduler().runTask(plugin,()->{Player p=Bukkit.getPlayer(id);if(p!=null)sync(p,false);});
        });
        Bukkit.getScheduler().runTaskTimer(plugin,()->{
            for(Player p:Bukkit.getOnlinePlayers())sync(p,false);
            save();
        },1L,20L);
        plugin.getLogger().info("Six persistent /settings controls enabled inside BMSRankUtilities; access: "+PERMISSION);
    }
    static EnumSet<Option> effective(boolean allowed,Set<Option> saved){
        return !allowed||saved.isEmpty()?EnumSet.noneOf(Option.class):EnumSet.copyOf(saved);
    }
    boolean enabled(UUID id,Option option){return active.getOrDefault(id,Set.of()).contains(option);}
    void sync(Player p,boolean stopping){
        UUID id=p.getUniqueId();
        Set<Option> next=effective(!stopping&&p.hasPermission(PERMISSION),preferences.getOrDefault(id,EnumSet.noneOf(Option.class)));
        Set<Option> old=active.put(id,Set.copyOf(next));
        if(old==null||old.contains(Option.BOSSBARS)!=next.contains(Option.BOSSBARS))bars.refresh(p);
        try {
            if(lpc.isReady(id)){
                PlayerSettings s=lpc.getSettings(id);
                synchronized(s){
                    boolean changed=false;
                    changed|=overlay(id,"pm",next.contains(Option.PM),s::isPmEnabled,s::setPmEnabled,false);
                    changed|=overlay(id,"join",next.contains(Option.JOIN_QUIT),s::isJoinMessagesVisible,s::setJoinMessagesVisible,false);
                    changed|=overlay(id,"quit",next.contains(Option.JOIN_QUIT),s::isQuitMessagesVisible,s::setQuitMessagesVisible,false);
                    if(changed)lpc.saveSettings(s);
                }
            }
            overlay(id,"tp",next.contains(Option.TP),()->tpaBlocked(id),v->{if(tpaBlocked(id)!=v)tpa.toggle(p);},true);
        }catch(Exception e){plugin.getLogger().log(java.util.logging.Level.SEVERE,"Settings integration failed for "+id,e);}
    }
    boolean tpaBlocked(UUID id){
        try{return ((Set<?>)disabledField.get(tpa)).contains(id);}catch(IllegalAccessException e){throw new IllegalStateException(e);}
    }
    boolean overlay(UUID id,String key,boolean use,BooleanSupplier read,Consumer<Boolean> write,boolean forced){
        Map<String,Boolean> base=baselines.computeIfAbsent(id,k->new HashMap<>());
        if(use){
            if(!base.containsKey(key)){base.put(key,read.getAsBoolean());dirty=true;save();}
            if(read.getAsBoolean()!=forced){write.accept(forced);return true;}
        }else if(base.containsKey(key)){
            boolean original=base.get(key);
            if(read.getAsBoolean()!=original)write.accept(original);
            base.remove(key);dirty=true;
            return true;
        }
        return false;
    }
    void open(Player p){
        sync(p,false);
        Menu menu=new Menu(p.getUniqueId());
        menu.inventory=Bukkit.createInventory(menu,45,ChatColor.DARK_PURPLE+"Settings");
        ItemStack background=item(Material.GRAY_STAINED_GLASS_PANE," ",List.of());
        for(int i=0;i<45;i++)menu.inventory.setItem(i,background);
        boolean allowed=p.hasPermission(PERMISSION);
        for(Option o:Option.values()){
            List<String> lore=new ArrayList<>();for(String d:o.detail)lore.add(ChatColor.GRAY+d);
            lore.add("");
            lore.add(allowed?(enabled(p.getUniqueId(),o)?ChatColor.RED+"Hidden / blocked":ChatColor.GREEN+"Visible / allowed"):ChatColor.RED+"Requires Eternal");
            if(allowed)lore.add(ChatColor.YELLOW+"Click to toggle");
            menu.inventory.setItem(SLOTS[o.ordinal()],item(o.icon,ChatColor.AQUA+o.title,lore));
        }
        menu.inventory.setItem(40,item(Material.BARRIER,ChatColor.RED+"Close",List.of()));p.openInventory(menu.inventory);
    }
    static ItemStack item(Material material,String title,List<String> lore){
        ItemStack i=new ItemStack(material);var m=i.getItemMeta();m.setDisplayName(title);m.setLore(lore);i.setItemMeta(m);return i;
    }
    static int optionAt(int raw){for(int i=0;i<SLOTS.length;i++)if(SLOTS[i]==raw)return i;return -1;}
    static boolean validClick(boolean owner,boolean leftOrRight,int raw,int topSize){return owner&&leftOrRight&&raw>=0&&raw<topSize;}
    @EventHandler public void click(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu menu))return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p)||!validClick(menu.owner.equals(p.getUniqueId()),e.getClick()==ClickType.LEFT||e.getClick()==ClickType.RIGHT,e.getRawSlot(),45))return;
        if(e.getRawSlot()==40){Bukkit.getScheduler().runTask(plugin,()->p.closeInventory());return;}
        int index=optionAt(e.getRawSlot());if(index<0)return;
        if(!p.hasPermission(PERMISSION)){p.sendMessage(ChatColor.RED+"These settings require Eternal.");return;}
        long now=System.currentTimeMillis();if(now-clickTimes.getOrDefault(p.getUniqueId(),0L)<250)return;clickTimes.put(p.getUniqueId(),now);
        Option o=Option.values()[index];EnumSet<Option> saved=preferences.computeIfAbsent(p.getUniqueId(),k->EnumSet.noneOf(Option.class));
        if(!saved.remove(o))saved.add(o);dirty=true;save();sync(p,false);save();
        Bukkit.getScheduler().runTask(plugin,()->{if(p.isOnline()&&p.getOpenInventory().getTopInventory().getHolder()==menu)open(p);});
    }
    @EventHandler public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);}
    // Run before LPC Pro's HIGH-priority listener copies the Paper audience.
    @EventHandler(priority=EventPriority.LOW,ignoreCancelled=true) public void chat(AsyncChatEvent e){
        e.viewers().removeIf(a->a instanceof Player p&&enabled(p.getUniqueId(),Option.CHAT));
    }
    @EventHandler(priority=EventPriority.LOW,ignoreCancelled=true) public void legacyChat(AsyncPlayerChatEvent e){
        e.getRecipients().removeIf(p->enabled(p.getUniqueId(),Option.CHAT));
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void phantom(PhantomPreSpawnEvent e){
        if(e.getReason()==org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.NATURAL&&e.getSpawningEntity() instanceof Player p&&p.hasPermission(PERMISSION)&&enabled(p.getUniqueId(),Option.PHANTOMS))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.MONITOR) public void join(PlayerJoinEvent e){sync(e.getPlayer(),false);}
    @EventHandler(priority=EventPriority.LOWEST) public void quit(PlayerQuitEvent e){
        sync(e.getPlayer(),true);active.remove(e.getPlayer().getUniqueId());clickTimes.remove(e.getPlayer().getUniqueId());bars.forget(e.getPlayer().getUniqueId());save();
    }
    @Override public boolean onCommand(CommandSender s,Command c,String label,String[] args){
        if(s instanceof Player p){if(args.length==0)open(p);else p.sendMessage(ChatColor.RED+"Usage: /settings");}
        else s.sendMessage("Open /settings in game. Audit: /bmsrankutilities audit");return true;
    }
    void load(){
        YamlConfiguration y=YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(),"preferences.yml"));
        var section=y.getConfigurationSection("players");if(section==null)return;
        for(String key:section.getKeys(false))try{
            UUID id=UUID.fromString(key);EnumSet<Option> selected=EnumSet.noneOf(Option.class);
            for(String name:y.getStringList("players."+key+".hidden"))try{selected.add(Option.valueOf(name));}catch(IllegalArgumentException ignored){}
            preferences.put(id,selected);Map<String,Boolean> base=new HashMap<>();var b=y.getConfigurationSection("players."+key+".baseline");
            if(b!=null)for(String k:b.getKeys(false))base.put(k,b.getBoolean(k));baselines.put(id,base);
        }catch(IllegalArgumentException ex){plugin.getLogger().warning("Skipping invalid settings UUID: "+key);}
    }
    void save(){
        if(!dirty)return;
        try{
            YamlConfiguration y=new YamlConfiguration();Set<UUID> ids=new HashSet<>(preferences.keySet());ids.addAll(baselines.keySet());
            for(UUID id:ids){String root="players."+id; y.set(root+".hidden",preferences.getOrDefault(id,EnumSet.noneOf(Option.class)).stream().map(Enum::name).toList());
                baselines.getOrDefault(id,Map.of()).forEach((k,v)->y.set(root+".baseline."+k,v));}
            Files.createDirectories(plugin.getDataFolder().toPath());Path target=plugin.getDataFolder().toPath().resolve("preferences.yml"),temp=target.resolveSibling("preferences.yml.tmp");
            Files.writeString(temp,y.saveToString());try{Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException ex){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}dirty=false;
        }catch(IOException e){plugin.getLogger().log(java.util.logging.Level.SEVERE,"Cannot save settings",e);}
    }
    void stop(){for(Player p:Bukkit.getOnlinePlayers()){if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu)p.closeInventory();sync(p,true);}save();if(bars!=null)bars.stop();active.clear();}
    Player testPlayer(UUID id,boolean allowed){
        return (Player)java.lang.reflect.Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(o,m,a)->switch(m.getName()){
            case "getUniqueId" -> id;
            case "hasPermission" -> allowed;
            case "hashCode" -> id.hashCode();
            case "equals" -> o==a[0];
            case "getName","toString" -> "SettingsAudit";
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }
    void audit(CommandSender sender){
        int checks=0;UUID id=new UUID(0,940);EnumSet<Option> all=EnumSet.allOf(Option.class);
        for(Option o:Option.values())for(boolean allowed:new boolean[]{false,true}){
            if(effective(allowed,all).contains(o)!=allowed)throw new IllegalStateException("Rank access mismatch");checks++;
        }
        if(!effective(false,all).isEmpty()||!effective(true,Set.of()).isEmpty())throw new IllegalStateException("Expiry/default mismatch");checks+=2;
        // Exercise native preference overlay and restoration without changing any actual player.
        for(boolean original:new boolean[]{false,true})for(boolean forced:new boolean[]{false,true}){
            boolean[] state={original};overlay(id,"test",true,()->state[0],v->state[0]=v,forced);
            if(state[0]!=forced)throw new IllegalStateException("Native override failed");
            overlay(id,"test",false,()->state[0],v->state[0]=v,forced);
            if(state[0]!=original)throw new IllegalStateException("Native baseline not restored");checks+=2;
        }
        baselines.remove(id);dirty=true;save();
        YamlConfiguration roundtrip=new YamlConfiguration();roundtrip.set("hidden",all.stream().map(Enum::name).toList());
        try{YamlConfiguration reloaded=new YamlConfiguration();reloaded.loadFromString(roundtrip.saveToString());if(reloaded.getStringList("hidden").size()!=6)throw new IllegalStateException("Persistence mismatch");checks++;}catch(Exception e){throw new IllegalStateException(e);}
        for(int raw:new int[]{-999,-1,0,10,44,45,60,80})for(boolean owner:new boolean[]{false,true})for(boolean normal:new boolean[]{false,true}){
            if(validClick(owner,normal,raw,45)!=(owner&&normal&&raw>=0&&raw<45))throw new IllegalStateException("Unsafe GUI click");checks++;
        }
        for(int i=0;i<6;i++){if(optionAt(SLOTS[i])!=i)throw new IllegalStateException("GUI option mismatch");checks++;}
        Player muted=testPlayer(new UUID(0,941),true),normal=testPlayer(new UUID(0,942),false);
        active.put(muted.getUniqueId(),Set.of(Option.CHAT,Option.PHANTOMS));
        try{
            Set<Player> recipients=new HashSet<>(List.of(muted,normal));
            var chatEvent=new AsyncPlayerChatEvent(false,normal,"synthetic audit",recipients);legacyChat(chatEvent);
            if(recipients.contains(muted)||!recipients.contains(normal)||chatEvent.isCancelled())throw new IllegalStateException("Chat audience isolation failed");checks++;
            for(var reason:List.of(org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.NATURAL,org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM)){
                var event=new PhantomPreSpawnEvent(new Location(null,0,80,0),muted,reason);phantom(event);
                if(event.isCancelled()!=(reason==org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.NATURAL))throw new IllegalStateException("Natural/custom phantom isolation failed");checks++;
            }
            Player expired=testPlayer(muted.getUniqueId(),false);
            var event=new PhantomPreSpawnEvent(new Location(null,0,80,0),expired,org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.NATURAL);phantom(event);
            if(event.isCancelled())throw new IllegalStateException("Expired rank retained phantom protection");checks++;
        }finally{active.remove(muted.getUniqueId());}
        checks+=bars.audit();
        sender.sendMessage("ETERNAL SETTINGS AUDIT PASS: checks="+checks+" persistentSixToggles=true nativeLpcAndTpa=true permissionExpiryRestore=true protectedGui=true optionalBarsOnly=true");
    }
}
