package bms.rankutilities;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.lang.reflect.Field;
import java.util.function.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;
import com.earth2me.essentials.Essentials;
import org.illustro.pixelprofile.PixelProfiler;
import org.illustro.pixelprofile.currency.CurrencyManager;
import org.illustro.pixelprofile.kits.*;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.node.types.InheritanceNode;
import net.luckperms.api.node.types.PermissionNode;
import net.milkbowl.vault.economy.Economy;

final class RankPlatform implements Listener,CommandExecutor {
    static final List<String> RANKS=List.of("abyss","celestial","eternal","booster","youtuber");
    static final int[] RANK_SLOTS={11,13,15,29,33};
    static final class Menu implements InventoryHolder {
        final UUID owner;final String kind,rank;final boolean seasonal;final int page;Inventory inv;String quoteKey="";String replacingCycle;int replacingSlot=-1;List<RankCosmetics.Selection> selections=List.of();
        Menu(Player p,String kind,String rank,boolean seasonal,int page){owner=p.getUniqueId();this.kind=kind;this.rank=rank;this.seasonal=seasonal;this.page=page;}
        public Inventory getInventory(){return inv;}
    }
    final JavaPlugin plugin;final PixelProfiler pixel;final CurrencyManager currency;final Essentials essentials;
    final Economy economy;final YamlConfiguration config;YamlConfiguration data;
    final Map<UUID,String> timerStatus=new HashMap<>();
    final Map<UUID,Long> activity=new ConcurrentHashMap<>(),clicks=new HashMap<>();
    final Set<UUID> busy=new HashSet<>();
    final Map<String,Boolean> receiptPlans=new HashMap<>();
    RankCosmetics benefits;KitManager kits;boolean dirty;long previousTick=System.nanoTime();
    org.illustro.pixelprofile.afk.AfkManager afk;
    RankPlatform(JavaPlugin plugin){
        this.plugin=plugin;pixel=(PixelProfiler)Bukkit.getPluginManager().getPlugin("PixelProfiler");
        try{Field f=PixelProfiler.class.getDeclaredField("currencyManager");f.setAccessible(true);currency=(CurrencyManager)f.get(pixel);}catch(Exception e){throw new IllegalStateException("Cannot connect native Shards wallet",e);}
        essentials=(Essentials)Bukkit.getPluginManager().getPlugin("Essentials");
        economy=Objects.requireNonNull(Bukkit.getServicesManager().getRegistration(Economy.class)).getProvider();
        config=YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(),"platform.yml"));
        data=YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(),"platform-data.yml"));
        File[] receipts=new File(plugin.getDataFolder(),"receipts").listFiles((dir,name)->name.endsWith(".yml"));
        if(receipts!=null){Arrays.sort(receipts,Comparator.comparingLong(File::lastModified));for(File file:receipts){var receipt=YamlConfiguration.loadConfiguration(file);if("purchase".equals(receipt.getString("transaction.kind"))&&"COMPLETE".equals(receipt.getString("transaction.state")))receiptPlans.put(receipt.getString("transaction.player")+":"+receipt.getString("transaction.rank"),receipt.getBoolean("transaction.seasonal"));}}
    }
    void start(){
        benefits=new RankCosmetics(this);benefits.validate();
        if(config.getConfigurationSection("daily")==null||config.getConfigurationSection("ranks")==null)throw new IllegalStateException("platform.yml is missing");
        for(String command:List.of("ranks","rankrewards","daily","bmsrankshop"))plugin.getCommand(command).setExecutor(this);
        // The old finite PixelProfiler daily module is disabled in its configuration.
        claimCommand("daily");claimCommand("ranks");
        try{
            PluginCommand command=Bukkit.getPluginCommand("pixelprofiler:kit");if(command==null)command=Bukkit.getPluginCommand("kit");
            Object executor=command.getExecutor();Field field=executor.getClass().getDeclaredField("mgr");field.setAccessible(true);kits=(KitManager)field.get(executor);
        }catch(Exception e){throw new IllegalStateException("Cannot connect rank kit previews to PixelProfiler",e);}
        Bukkit.getPluginManager().registerEvents(this,plugin);
        for(var registered:HandlerList.getRegisteredListeners(pixel))if(registered.getListener() instanceof org.illustro.pixelprofile.afk.AfkManager nativeAfk){afk=nativeAfk;break;}
        Bukkit.getScheduler().runTaskTimer(plugin,this::tick,20L,20L);
        Bukkit.getScheduler().runTaskTimer(plugin,()->{save();for(Player p:Bukkit.getOnlinePlayers())entitlement(p);},100L,100L);
        plugin.getLogger().info("Five-rank platform and repeatable 30-day active-play rewards ready; timezone Asia/Dhaka.");
    }
    void claimCommand(String name){
        var map=Bukkit.getCommandMap();var command=plugin.getCommand(name);
        map.getKnownCommands().put(name,command);
    }
    static String rewardDate(Instant now,ZoneId zone,int resetHour){return now.atZone(zone).minusHours(resetHour).toLocalDate().toString();}
    String today(){return rewardDate(Instant.now(),ZoneId.of(config.getString("timezone","Asia/Dhaka")),config.getInt("daily-reset-hour",6));}
    static boolean claimedPeriod(String last,String date){return last!=null&&!last.isBlank()&&last.compareTo(date)>=0;}
    String root(UUID id){return "players."+id;}
    String c(String text){return ChatColor.translateAlternateColorCodes('&',text);}
    ConfigurationSection rank(String id){return Objects.requireNonNull(config.getConfigurationSection("ranks."+id));}
    void message(Player p,String text){p.sendMessage(c(text));}
    void touch(Player p){activity.put(p.getUniqueId(),System.nanoTime());}
    static boolean countable(boolean afk,boolean alive,boolean survival,long idleNs,long elapsedNs){return !afk&&alive&&survival&&idleNs<=120_000_000_000L&&elapsedNs>0&&elapsedNs<=5_000_000_000L;}
    static double migratedSeconds(double seconds,int version,boolean consumed,int required){return version<2&&consumed?0:Math.max(0,Math.min(required,seconds));}
    void normalizeTimer(UUID id){
        String path=root(id);int version=data.getInt(path+".timer-version");boolean consumed=data.getString(path+".last")!=null&&Objects.equals(data.getString(path+".date"),data.getString(path+".last"));
        double before=data.getDouble(path+".seconds"),after=migratedSeconds(before,version,consumed,requiredSeconds());
        if(version<2||before!=after){data.set(path+".seconds",after);data.set(path+".timer-version",2);dirty=true;}
    }
    void tick(){
        long now=System.nanoTime(),elapsed=now-previousTick;previousTick=now;
        for(Player p:Bukkit.getOnlinePlayers()){
            UUID id=p.getUniqueId();String r=root(id);String date=today();
            normalizeTimer(id);
            if(!date.equals(data.getString(r+".date"))){data.set(r+".date",date);dirty=true;}
            boolean nativeAfk=essentials.getUser(p).isAfk()||(afk!=null&&afk.isAfk(id.toString()));
            boolean suitable=p.getGameMode()==GameMode.SURVIVAL||p.getGameMode()==GameMode.ADVENTURE;
            activity.putIfAbsent(id,now);long idle=now-activity.get(id);boolean claimed=claimedPeriod(data.getString(r+".last"),date);
            String status=claimed?"Claimed today — resumes at 6am":nativeAfk?"Paused: AFK status":!suitable?"Paused: switch to Survival / Adventure":p.isDead()?"Paused: respawn to continue":idle>120_000_000_000L?"Paused: idle — move or interact":elapsed>5_000_000_000L?"Paused: server catching up":"Counting active play";
            timerStatus.put(id,status);
            if(!claimed&&countable(nativeAfk,!p.isDead(),suitable,idle,elapsed)){
                double seconds=Math.min(requiredSeconds(),data.getDouble(r+".seconds")+elapsed/1e9);data.set(r+".seconds",seconds);dirty=true;
            }
            if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu menu&&menu.kind.equals("daily"))renderDaily(p,menu,true);
        }
    }
    @EventHandler(ignoreCancelled=true) public void move(PlayerMoveEvent e){if(e.getTo()!=null&&(e.getFrom().getWorld()!=e.getTo().getWorld()||(e.getFrom().distanceSquared(e.getTo())>0.000001||Math.abs(e.getFrom().getYaw()-e.getTo().getYaw())>0.01||Math.abs(e.getFrom().getPitch()-e.getTo().getPitch())>0.01)))touch(e.getPlayer());}
    @EventHandler(ignoreCancelled=true) public void interact(PlayerInteractEvent e){touch(e.getPlayer());}
    @EventHandler public void joined(PlayerJoinEvent e){touch(e.getPlayer());Bukkit.getScheduler().runTask(plugin,()->{if(e.getPlayer().isOnline())entitlement(e.getPlayer());});}
    @EventHandler public void quit(PlayerQuitEvent e){activity.remove(e.getPlayer().getUniqueId());clicks.remove(e.getPlayer().getUniqueId());timerStatus.remove(e.getPlayer().getUniqueId());save();}
    @EventHandler public void inventoryActivity(InventoryClickEvent e){if(e.getWhoClicked() instanceof Player p)touch(p);}
    @EventHandler public void inventoryDragActivity(InventoryDragEvent e){if(e.getWhoClicked() instanceof Player p)touch(p);}
    @EventHandler(ignoreCancelled=true) public void blockActivity(org.bukkit.event.block.BlockBreakEvent e){touch(e.getPlayer());}
    @EventHandler(ignoreCancelled=true) public void placeActivity(org.bukkit.event.block.BlockPlaceEvent e){touch(e.getPlayer());}
    @EventHandler(ignoreCancelled=true) public void combatActivity(org.bukkit.event.entity.EntityDamageByEntityEvent e){if(e.getDamager() instanceof Player p)touch(p);}
    Menu menu(Player p,String kind,String id,boolean season,int page,int size,String title){
        Menu m=new Menu(p,kind,id,season,page);m.inv=Bukkit.createInventory(m,size,c(title));
        ItemStack fill=RankSettings.item(Material.BLACK_STAINED_GLASS_PANE," ",List.of());for(int i=0;i<size;i++)m.inv.setItem(i,fill);
        return m;
    }
    ItemStack item(Material icon,String title,List<String> lore){ItemStack stack=RankSettings.item(icon,c(title),lore.stream().map(this::c).toList());var meta=stack.getItemMeta();meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES,ItemFlag.HIDE_ENCHANTS);stack.setItemMeta(meta);if(icon.name().endsWith("BUNDLE"))stack.setData(io.papermc.paper.datacomponent.DataComponentTypes.TOOLTIP_DISPLAY,io.papermc.paper.datacomponent.item.TooltipDisplay.tooltipDisplay().addHiddenComponents(io.papermc.paper.datacomponent.DataComponentTypes.BUNDLE_CONTENTS).build());return stack;}
    void showRanks(Player p,boolean season){
        entitlement(p);ActiveRank active=activeRank(p);Menu m=menu(p,"ranks","",season,0,54,"&8Rank Perks");
        m.inv.setItem(4,item(Material.NETHER_STAR,"&bRanks",List.of("&7Shards: &b"+Math.round(currency.get(p,"shard")),"&7Select a rank to inspect its perks.")));
        m.inv.setItem(2,item(Material.CLOCK,"&bMonthly",List.of(!season?"&aSelected":"&eClick to select")));
        m.inv.setItem(6,item(Material.AMETHYST_SHARD,"&dSeasonal",List.of(season?"&aSelected":"&eClick to select")));
        for(int i=0;i<RANKS.size();i++){
            String id=RANKS.get(i);var r=rank(id);List<String> lore=new ArrayList<>();Quote q=r.getBoolean("purchasable")?quote(id,season,active):null;
            String badge=r.getString("badge",r.getString("name"));lore.add("&7Prefix: &f"+badge);
            lore.add("&7Discord role: &f"+r.getString("discord-role-name",r.getString("name")));
            lore.add("&7Homes: &f1 free &8| &7Maximum: &f"+r.getInt("homes"));
            lore.add("&7Extra home slots: &f10,000 money each");
            lore.add("&7Vaults: &f"+r.getInt("vaults"));
            lore.add("&7Auction slots: &f"+r.getInt("auction")+" &8| &7Orders: &f"+r.getInt("orders"));
            lore.add("&7Job limit: &f"+r.getInt("jobs"));
            if(r.getInt("warps")>0)lore.add("&7Player warps: &f"+r.getInt("warps"));
            lore.add("&7Teleport delay: &f"+r.getInt("delay")+"s");
            if(r.getInt("job-boost")>0)lore.add("&7Job income & job XP: &a+"+r.getInt("job-boost")+"%");
            if(id.equals("eternal")){lore.add("&7Minecraft XP: &a+30%");lore.add("&8Extra enchanting and anvil experience.");}
            if(r.getInt("gifts")>0){lore.add("&7Included cosmetic choices: &d"+r.getInt("gifts"));lore.add(benefits.mode(id)==RankCosmetics.Mode.RANK_LINKED?"&eNew cosmetic choices require this rank.":"&aNew cosmetic choices stay permanently.");}
            if(r.getBoolean("purchasable")&&q.allowed()&&q.renewal()){
                lore.add("&7Renewal keeps your cosmetic selections.");lore.add("&8One-time purchase bonuses are not repeated.");
            }else if(r.getBoolean("purchasable")){
                boolean upgrade=q.allowed()&&q.upgrade();String extra=upgrade?"Additional ":"";UUID player=p.getUniqueId();
                lore.add("&7"+(upgrade?"Additional claim blocks":"Bonus claim blocks")+": &f"+(upgrade?bonusDifference(q,season?"seasonal-claims":"monthly-claims",player):r.getInt(season?"seasonal-claims":"monthly-claims")));
                int factor=season?4:1;
                if(r.getInt("umbral")>0)lore.add("&7"+extra+"Umbral Forge keys: &f"+(upgrade?bonusDifference(q,"umbral",player):r.getInt("umbral"))*factor);
                if(r.getInt("wyrmrest")>0)lore.add("&7"+extra+"Wyrmrest keys: &f"+(upgrade?bonusDifference(q,"wyrmrest",player):r.getInt("wyrmrest"))*factor);
            }else if(r.getInt("claim-bonus")>0)lore.add("&7Starting claim allowance: &f"+r.getInt("claim-total")+" total");
            lore.add(" ");lore.add("&7Command access:");for(String command:r.getStringList("commands"))lore.add("&a"+command);
            if(i<3)lore.add("&7No TPA cooldown");if(id.equals("celestial")||id.equals("eternal"))lore.add("&7No RTP cooldown");
            lore.add(" ");
            if(r.getBoolean("purchasable")){
                if(!q.allowed())lore.add("&8"+q.reason());
                else {lore.add("&7"+(q.renewal()?"Renewal cost: &b":q.upgrade()?"Upgrade cost: &b":"Price: &b")+q.price()+" Shards");if(q.upgrade()){lore.add("&7From: &f"+rank(q.source()).getString("name"));lore.add("&7Keeps your current expiry date.");lore.add("&8Only the additional purchase bonuses are granted.");}if(q.renewal()){lore.add("&7Adds &f"+termDays(id,season)+" days &7to your existing expiry.");lore.add("&7New expiry: &a"+expiryLabel(resultingExpiry(q,Instant.now())));}lore.add(q.renewal()?"&eLeft-click to renew":q.upgrade()?"&eLeft-click to upgrade":"&eLeft-click to purchase");}
            }else lore.add("&6"+r.getString("note"));
            lore.add("&bRight-click to preview items and rewards");
            m.inv.setItem(RANK_SLOTS[i],item(Material.valueOf(r.getString("icon")),"&f"+badge+" &7"+r.getString("name"),lore));
        }
        m.inv.setItem(48,item(Material.CHEST,"&dFree Cosmetic Choices",List.of("&7Available choices: &f"+benefits.available(p),"&7No Shards needed.","&eClick to choose")));
        if(active!=null&&active.expiry()!=null)m.inv.setItem(46,item(Material.CLOCK,"&aRenew Current Rank",List.of("&f"+rank(active.id()).getString("name")+" — "+(active.seasonal()?"Seasonal":"Monthly"),"&7Price: &b"+rank(active.id()).getInt(active.seasonal()?"seasonal-price":"monthly-price")+" Shards","&7Adds "+termDays(active.id(),active.seasonal())+" days to the remaining time.","&7Keeps your rank cosmetic selections.","&eClick to review renewal")));
        m.inv.setItem(50,item(Material.CLOCK,"&eDaily Rewards",List.of("&7Play 120 active minutes to claim the next day.","&eClick to open")));
        p.openInventory(m.inv);
    }
    void preview(Player p,String id,boolean season){
        var r=rank(id);Menu m=menu(p,"preview",id,season,0,54,"&8"+r.getString("name")+" Rewards");
        if(r.contains("kit")){
            Kit kit=kits.kit(r.getString("kit"));if(kit==null){message(p,"&cRank kit is unavailable. Please contact staff.");return;}
            int slot=10;for(ItemStack stack:kit.items.values()){if(slot>43)break;m.inv.setItem(slot,stack.clone());if(++slot%9==8)slot+=2;}
            m.inv.setItem(45,item(Material.CHEST,"&eClaim Rank Kit",List.of("&7Requires this rank. Once every 30 days.","&eClick to claim")));
        }
        List<String> lore=new ArrayList<>();if(r.getBoolean("purchasable")){
            int factor=season?4:1;lore.add("&7Claim blocks: &f"+r.getInt(season?"seasonal-claims":"monthly-claims"));
            if(r.getInt("umbral")>0)lore.add("&7Umbral Forge keys: &f"+r.getInt("umbral")*factor);
            if(r.getInt("wyrmrest")>0)lore.add("&7Wyrmrest keys: &f"+r.getInt("wyrmrest")*factor);
        }else {lore.add("&7"+r.getString("note"));if(r.getInt("claim-bonus")>0)lore.add("&7Starting claim allowance: &f"+r.getInt("claim-total")+" total");}
        if(!r.contains("kit"))lore.add("&7No equipment kit included.");
        lore.add("&7Free cosmetic choices: &f"+r.getInt("gifts"));lore.add("&8Preview only — these icons cannot be taken.");
        m.inv.setItem(4,item(Material.BOOK,"&dIncluded Rewards",lore));
        m.inv.setItem(49,item(Material.ARROW,"&cBack",List.of()));p.openInventory(m.inv);
    }
    int day(UUID id){return data.getInt(root(id)+".next",1);}
    static int following(int day){return day==30?1:day+1;}
    boolean eligible(int clicked,int next,String last,String today,double seconds,boolean pending){return clicked==next&&!claimedPeriod(last,today)&&seconds>=requiredSeconds()&&!pending;}
    int requiredSeconds(){return Math.max(1,config.getInt("active-seconds-required",7200));}
    boolean pending(UUID id){return data.contains(root(id)+".pending")||busy.contains(id);}
    void daily(Player p){Menu m=menu(p,"daily","",false,0,54,"&8Daily Rewards");renderDaily(p,m);p.openInventory(m.inv);}
    int daySlot(int day){return 10+((day-1)/6)*9+(day-1)%6;}
    int dayAt(int slot){for(int day=1;day<=30;day++)if(daySlot(day)==slot)return day;return -1;}
    List<ItemStack> rewardItems(int day){
        List<ItemStack> items=new ArrayList<>();for(Map<?,?> x:config.getMapList("daily."+day+".items"))items.add(new ItemStack(Material.valueOf(x.get("material").toString()),((Number)x.get("amount")).intValue()));return items;
    }
    void renderDaily(Player p,Menu m){
        renderDaily(p,m,false);
    }
    void renderDaily(Player p,Menu m,boolean incremental){
        UUID id=p.getUniqueId();normalizeTimer(id);int next=day(id);String r=root(id),today=today();boolean claimed=claimedPeriod(data.getString(r+".last"),today);
        double seconds=data.getDouble(r+".seconds");
        for(int n=1;n<=30;n++){
            if(incremental&&n!=next)continue;
            var reward=config.getConfigurationSection("daily."+n);List<String> lore=rewardLore(n);
            Material icon=Material.PURPLE_SHULKER_BOX;
            boolean completed=n<next||(claimed&&next==1);
            String title=reward.getBoolean("milestone")?"&d&lDay "+n+" &7| &dMilestone":"&b&lDay "+n;
            if(n==30)title="&6&lDay 30 &7| &6Grand Finale";
            lore.add(" ");
            if(n==next&&!claimed){
                long left=(long)Math.ceil(Math.max(0,requiredSeconds()-seconds));
                if(pending(id)){icon=Material.PURPLE_SHULKER_BOX;lore.add("&6Delivery pending — contact staff if it persists.");}
                else if(left==0){icon=Material.LIME_SHULKER_BOX;title="&a&lDay "+n+" &7| &aReady to Claim";lore.add("&a&lCLICK TO CLAIM");}
                else {title="&e&lDay "+n+" &7| &eYour Next Reward";lore.add("&ePlaytime left: &f"+remaining(left));lore.add("&7Active play: &f"+(int)(seconds/60)+" / "+requiredSeconds()/60+" minutes");}
            }else if(n<next||(claimed&&next==1)){icon=Material.PURPLE_SHULKER_BOX;title="&aDay "+n+" &7| &aClaimed";lore.add("&aAlready claimed in this cycle.");}
            else {lore.add(claimed&&n==next?"&eYour next reward — return after the 6am reset.":"&8Claim the earlier rewards to reach this day.");}
            ItemStack stack=item(icon,title,lore);stack.setAmount(n);
            if(reward.getBoolean("milestone")&&!completed){var meta=stack.getItemMeta();meta.setEnchantmentGlintOverride(true);stack.setItemMeta(meta);}
            m.inv.setItem(daySlot(n),stack);
        }
        long left=(long)Math.ceil(Math.max(0,requiredSeconds()-seconds));
        boolean ready=!claimed&&!pending(id)&&left==0;
        m.inv.setItem(2,item(ready?Material.LIME_SHULKER_BOX:Material.CLOCK,ready?"&a&lClaim Day "+next:"&e&lNext Reward: Day "+next,List.of(claimed?"&aToday's reward is claimed.":ready?"&aYour reward is ready. Click to claim!":"&7Active play left: &e"+remaining(left),"&7Resets at 6am Bangladesh time.","&7One reward per day. Your progress is saved.")));
        int bars=(int)Math.min(20,seconds/requiredSeconds()*20);
        m.inv.setItem(4,item(Material.EXPERIENCE_BOTTLE,"&b&lReward Playtime",List.of("&a"+"▌".repeat(bars)+"&8"+"▌".repeat(20-bars),"&7Active play: &f"+(int)Math.min(requiredSeconds()/60,seconds/60)+" / "+requiredSeconds()/60+" minutes","&7AFK time does not count.","&e"+timerStatus.getOrDefault(id,"Move or interact to start counting"),claimed?"&aClaimed today. Resets at 6am Bangladesh time.":"&7Complete the bar to unlock Day "+next)));
        if(!incremental){
            List<String> finale=rewardLore(30);finale.add(" ");finale.add("&7Finish the cycle to collect these rewards.");
            m.inv.setItem(6,item(Material.CHEST,"&6&lThe Day 30 Finale",finale));
            m.inv.setItem(16,item(Material.LIME_SHULKER_BOX,"&aReady",List.of("&7Green boxes are ready to claim.","&7Click the reward or the claim button.")));
            m.inv.setItem(25,item(Material.CLOCK,"&eIn Progress",List.of("&7Your next reward shows the playtime left.","&7Play actively to fill today's bar.")));
            m.inv.setItem(34,item(Material.PURPLE_SHULKER_BOX,"&dUnavailable",List.of("&7Purple boxes are not available yet.","&7Hover to see the reward and its requirement.")));
            m.inv.setItem(43,item(Material.AMETHYST_SHARD,"&dMilestones",List.of("&7Days &d7&7, &d14&7, &d21 &7and &630","&7Checkpoints with upgraded supplies.","&7Look for the glowing reward icons.")));
            m.inv.setItem(52,item(Material.BOOK,"&bHow It Works",List.of("&7120 active minutes unlock one daily reward.","&7Missing a day never skips or resets a reward.","&7Your next visit continues from the same day.","&7After Day 30, a new cycle starts.","&7Shards rise from &b1 &7to &b30 &7each cycle.")));
            m.inv.setItem(45,item(Material.ARROW,"&bRank Menu",List.of("&7View ranks, perks and cosmetic choices.")));
            m.inv.setItem(53,item(Material.BARRIER,"&cClose",List.of()));
        }
    }
    String remaining(long seconds){return seconds>=3600?seconds/3600+"h "+(seconds%3600)/60+"m "+seconds%60+"s":seconds/60+"m "+seconds%60+"s";}
    List<String> rewardLore(int day){
        var reward=config.getConfigurationSection("daily."+day);List<String> lore=new ArrayList<>();
        lore.add("&6&lREWARDS");lore.add("&8• &a$"+String.format(Locale.US,"%,d",reward.getInt("money"))+" &7Money");
        lore.add("&8• &b"+reward.getInt("shards")+" Shards");lore.add("&8• &e"+reward.getInt("claims")+" Claim Blocks");
        for(ItemStack stack:rewardItems(day))lore.add("&8• &f"+stack.getAmount()+"x "+nice(stack.getType().name()));
        var keys=reward.getConfigurationSection("keys");if(keys!=null)for(String key:keys.getKeys(false))lore.add("&8• &d"+keys.getInt(key)+"x "+reward.getString("key-names."+key,key));
        return lore;
    }
    String nice(String text){StringJoiner out=new StringJoiner(" ");for(String part:text.toLowerCase(Locale.ROOT).split("_"))out.add(Character.toUpperCase(part.charAt(0))+part.substring(1));return out.toString();}
    boolean fits(Player p,List<ItemStack> incoming){
        ItemStack[] slots=Arrays.stream(p.getInventory().getStorageContents()).map(i->i==null?null:i.clone()).toArray(ItemStack[]::new);
        for(ItemStack original:incoming){int left=original.getAmount();for(ItemStack s:slots)if(s!=null&&s.isSimilar(original)){int take=Math.min(left,s.getMaxStackSize()-s.getAmount());s.setAmount(s.getAmount()+take);left-=take;}
            for(int i=0;i<slots.length&&left>0;i++)if(slots[i]==null||slots[i].getType().isAir()){slots[i]=original.clone();int take=Math.min(left,original.getMaxStackSize());slots[i].setAmount(take);left-=take;}if(left>0)return false;}
        return true;
    }
    String reserve(Player p,String kind,String rank,boolean season){
        UUID id=p.getUniqueId();if(pending(id))throw new IllegalStateException("Another delivery is pending");String tx=UUID.randomUUID().toString();
        data.set(root(id)+".pending",tx);data.set("transactions."+tx+".player",id.toString());data.set("transactions."+tx+".kind",kind);data.set("transactions."+tx+".rank",rank);data.set("transactions."+tx+".seasonal",season);data.set("transactions."+tx+".state","RESERVED");dirty=true;saveRequired();busy.add(id);return tx;
    }
    void step(String tx,String name,Runnable operation){
        String key="transactions."+tx+".steps."+name;String status=data.getString(key,"");if(status.equals("DONE"))return;
        if(status.equals("STARTED"))throw new IllegalStateException("Uncertain delivery step; manual review required: "+name);
        data.set(key,"STARTED");dirty=true;saveRequired();operation.run();data.set(key,"DONE");dirty=true;saveRequired();
    }
    void finish(Player p,String tx){
        data.set("transactions."+tx+".state","COMPLETE");
        try{Path dir=plugin.getDataFolder().toPath().resolve("receipts");Files.createDirectories(dir);YamlConfiguration receipt=new YamlConfiguration();receipt.set("transaction",data.getConfigurationSection("transactions."+tx).getValues(true));Files.writeString(dir.resolve(tx+".yml"),receipt.saveToString());}catch(IOException e){throw new IllegalStateException("Cannot archive delivery receipt",e);}
        data.set("transactions."+tx,null);data.set(root(p.getUniqueId())+".pending",null);busy.remove(p.getUniqueId());dirty=true;saveRequired();
    }
    void fail(Player p,String tx,Throwable error){busy.remove(p.getUniqueId());data.set("transactions."+tx+".error",error.toString());data.set("transactions."+tx+".state","REVIEW");dirty=true;save();message(p,"&cThis delivery needs a staff check. Reference: "+tx.substring(0,8)+". It will not be charged or delivered twice.");plugin.getLogger().log(java.util.logging.Level.SEVERE,"Rank/reward delivery needs review: "+tx,error);}
    void console(String command){if(!Bukkit.dispatchCommand(Bukkit.getConsoleSender(),command))throw new IllegalStateException("Command failed: "+command);}
    void claim(Player p,int clicked){
        normalizeTimer(p.getUniqueId());
        UUID id=p.getUniqueId();String r=root(id);double seconds=data.getDouble(r+".seconds");
        if(!eligible(clicked,day(id),data.getString(r+".last",""),today(),seconds,pending(id))){message(p,"&cClaim rewards in order after 120 active minutes. Only one reward can be claimed each day.");return;}
        List<ItemStack> items=rewardItems(clicked);if(!fits(p,items)){message(p,"&cMake room in your inventory before claiming.");return;}
        String tx=reserve(p,"daily",String.valueOf(clicked),false);var reward=config.getConfigurationSection("daily."+clicked);
        try{
            step(tx,"money",()->{var result=economy.depositPlayer(p,reward.getDouble("money"));if(!result.transactionSuccess())throw new IllegalStateException(result.errorMessage);});
            step(tx,"shards",()->{currency.give(p,"shard",reward.getDouble("shards"),"daily-reward",tx);currency.flush();});
            step(tx,"claims",()->console("adjustbonusclaimblocks "+p.getName()+" "+reward.getInt("claims")));
            var keys=reward.getConfigurationSection("keys");
            if(keys!=null)for(String key:keys.getKeys(false)){
                if(!key.matches("[a-z0-9_]+")||keys.getInt(key)<=0)throw new IllegalStateException("Invalid milestone key");
                step(tx,"crate-"+key,()->console("cratekey give "+p.getName()+" "+key+" "+keys.getInt(key)));
            }
            step(tx,"items",()->{if(!p.getInventory().addItem(items.toArray(ItemStack[]::new)).isEmpty())throw new IllegalStateException("Inventory changed during claim");p.saveData();});
            data.set(r+".last",today());data.set(r+".seconds",0.0);data.set(r+".date",today());data.set(r+".timer-version",2);data.set(r+".next",following(clicked));if(clicked==30)data.set(r+".cycles",data.getInt(r+".cycles")+1);finish(p,tx);message(p,"&aDaily reward "+clicked+" claimed!");daily(p);
        }catch(Exception e){fail(p,tx,e);}
    }
    record ActiveRank(String id,boolean seasonal,Instant expiry){}
    record Quote(String target,boolean seasonal,String source,int price,Instant expiry,boolean allowed,String reason){
        boolean upgrade(){return !source.isEmpty()&&!source.equals(target);}
        boolean renewal(){return !source.isEmpty()&&source.equals(target);}
        String key(){return target+":"+seasonal+":"+source+":"+price+":"+expiry+":"+allowed;}
    }
    ActiveRank activeRank(Player p){
        var user=LuckPermsProvider.get().getUserManager().getUser(p.getUniqueId());
        if(user==null)throw new IllegalStateException("Permissions still loading");
        return activeRank(p.getUniqueId(),user.getNodes(),Instant.now());
    }
    ActiveRank activeRank(UUID player,Collection<? extends net.luckperms.api.node.Node> nodes,Instant now){
        InheritanceNode highest=null;
        for(var n:nodes)if(n instanceof InheritanceNode group&&group.getValue()&&group.getContexts().isEmpty()&&RANKS.subList(0,3).contains(group.getGroupName())&&(!group.hasExpiry()||group.getExpiry().isAfter(now))){
            if(highest==null||RANKS.indexOf(group.getGroupName())>RANKS.indexOf(highest.getGroupName())||(group.getGroupName().equals(highest.getGroupName())&&(!group.hasExpiry()||(highest.hasExpiry()&&group.getExpiry().isAfter(highest.getExpiry())))))highest=group;
        }
        if(highest==null)return null;
        Instant expiry=highest.hasExpiry()?highest.getExpiry():null;String id=highest.getGroupName(),path=root(player)+".rank-plan";
        boolean season;
        if(id.equals(data.getString(path+".rank"))&&sameExpiry(expiry,data.getString(path+".expiry")))season=data.getBoolean(path+".seasonal");
        else {
            // Compatibility with ranks granted before plan tracking existed.
            // Receipts retain the actual purchased plan, including near-expiry seasonal ranks.
            Boolean recorded=receiptPlans.get(player+":"+id);
            season=recorded!=null?recorded:expiry!=null&&Duration.between(now,expiry).compareTo(Duration.ofDays(30))>0;
        }
        return new ActiveRank(id,season,expiry);
    }
    Quote quote(String id,boolean season,ActiveRank active){
        if(!RANKS.subList(0,3).contains(id)||!rank(id).getBoolean("purchasable"))return new Quote(id,season,"",0,null,false,"This special rank cannot be purchased.");
        int full=rank(id).getInt(season?"seasonal-price":"monthly-price");
        if(active==null)return new Quote(id,season,"",full,null,true,"");
        if(RANKS.indexOf(active.id())>RANKS.indexOf(id))return new Quote(id,season,active.id(),0,active.expiry(),false,"You already own this rank or a higher rank.");
        if(active.seasonal()!=season)return new Quote(id,season,active.id(),0,active.expiry(),false,"Select "+(active.seasonal()?"Seasonal":"Monthly")+" to renew or upgrade your current plan.");
        if(active.id().equals(id)){
            if(active.expiry()==null)return new Quote(id,season,active.id(),0,null,false,"This rank is permanent and does not need renewal.");
            return new Quote(id,season,active.id(),full,active.expiry(),true,"");
        }
        int difference=full-rank(active.id()).getInt(season?"seasonal-price":"monthly-price");
        if(difference<=0)return new Quote(id,season,active.id(),0,active.expiry(),false,"Upgrade pricing is unavailable. Contact staff.");
        return new Quote(id,season,active.id(),difference,active.expiry(),true,"");
    }
    int bonusDifference(Quote q,String field){return Math.max(0,rank(q.target()).getInt(field)-((q.upgrade()||q.renewal())?rank(q.source()).getInt(field):0));}
    int previousBonus(Quote q,String field,UUID player){
        if(!q.upgrade()&&!q.renewal())return 0;
        String plan=root(player)+".rank-plan";int previous=rank(q.source()).getInt(field);
        if(q.source().equals(data.getString(plan+".rank"))&&sameExpiry(q.expiry(),data.getString(plan+".expiry"))&&q.seasonal()==data.getBoolean(plan+".seasonal"))previous=Math.max(previous,data.getInt(plan+".reward-credit."+field));
        return previous;
    }
    int bonusDifference(Quote q,String field,UUID player){return Math.max(0,rank(q.target()).getInt(field)-previousBonus(q,field,player));}
    int termDays(String id,boolean season){return rank(id).getInt(season?"seasonal-days":"monthly-days",season?120:30);}
    static boolean sameExpiry(Instant actual,String recorded){if(actual==null)return "permanent".equals(recorded);if(recorded==null||recorded.equals("permanent"))return false;try{return actual.getEpochSecond()==Instant.parse(recorded).getEpochSecond();}catch(Exception ignored){return false;}}
    Instant resultingExpiry(Quote q,Instant now){return q.renewal()?q.expiry().plus(Duration.ofDays(termDays(q.target(),q.seasonal()))):q.upgrade()?q.expiry():now.truncatedTo(java.time.temporal.ChronoUnit.SECONDS).plus(Duration.ofDays(termDays(q.target(),q.seasonal())));}
    String expiryLabel(Instant expiry){return expiry==null?"Permanent":expiry.atZone(ZoneId.of("Asia/Dhaka")).format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm"));}
    boolean paidMembership(net.luckperms.api.node.Node node){return node instanceof InheritanceNode n&&n.getValue()&&n.getContexts().isEmpty()&&RANKS.subList(0,3).contains(n.getGroupName());}
    void confirm(Player p,String id,boolean season){
        if(!id.equals("sellaxe")&&!rank(id).getBoolean("purchasable")){message(p,"&eThis special rank cannot be purchased.");return;}
        Quote q=id.equals("sellaxe")?null:quote(id,season,activeRank(p));
        if(q!=null&&!q.allowed()){message(p,"&e"+q.reason());return;}
        Menu m=menu(p,"confirm",id,season,0,27,q!=null&&q.renewal()?"&8Confirm Rank Renewal":q!=null&&q.upgrade()?"&8Confirm Rank Upgrade":"&8Confirm Purchase");int price=q==null?100:q.price();m.quoteKey=q==null?"sellaxe":q.key();
        String name=id.equals("sellaxe")?"Sell Axe — 100 durability":rank(id).getString("name")+" — "+(season?"Seasonal":"Monthly");
        List<String> details=new ArrayList<>(List.of("&7Cost: &b"+price+" Shards","&7Balance: &b"+Math.round(currency.get(p,"shard"))));
        if(q!=null&&q.upgrade()){
            details.add("&7Upgrade from: &f"+rank(q.source()).getString("name"));details.add("&7Current rank credit: &b"+rank(q.source()).getInt(season?"seasonal-price":"monthly-price")+" Shards");details.add("&7Expiry: &f"+(q.expiry()==null?"Permanent":q.expiry().atZone(ZoneId.of("Asia/Dhaka")).toLocalDate()));details.add("&7Only additional bonuses are delivered.");
            UUID player=p.getUniqueId();int factor=season?4:1;
            details.add("&7Additional claim blocks: &f"+bonusDifference(q,season?"seasonal-claims":"monthly-claims",player));
            details.add("&7Additional Umbral Forge keys: &f"+bonusDifference(q,"umbral",player)*factor);
            details.add("&7Additional Wyrmrest keys: &f"+bonusDifference(q,"wyrmrest",player)*factor);
            details.add("&7Additional cosmetic choices: &d"+bonusDifference(q,"gifts",player));
        }
        if(q!=null&&q.renewal()){
            details.add("&7Extends your current rank by &f"+termDays(id,season)+" days");
            details.add("&7Current expiry: &f"+expiryLabel(q.expiry()));
            details.add("&7New expiry: &a"+expiryLabel(resultingExpiry(q,Instant.now())));
            details.add("&7Keeps your selected rank cosmetics.");
            details.add("&8One-time purchase bonuses are not repeated.");
        }
        m.inv.setItem(13,item(Material.BOOK,"&b"+name,details));
        m.inv.setItem(11,item(Material.LIME_CONCRETE,q!=null&&q.renewal()?"&aConfirm Renewal":q!=null&&q.upgrade()?"&aConfirm Upgrade":"&aConfirm Purchase",List.of("&7Pay "+price+" Shards")));
        m.inv.setItem(15,item(Material.RED_CONCRETE,"&cCancel",List.of()));p.openInventory(m.inv);
    }
    void purchase(Player p,String id,boolean season,String expectedQuote){
        boolean axe=id.equals("sellaxe");if(pending(p.getUniqueId())){message(p,"&cYou already have a pending delivery.");return;}
        if(axe&&p.getInventory().firstEmpty()<0){message(p,"&cMake one empty inventory slot before purchasing the Sell Axe.");return;}
        Quote q=axe?null:quote(id,season,activeRank(p));
        if(q!=null&&!q.allowed()){message(p,"&c"+q.reason());return;}
        if(!Objects.equals(expectedQuote,axe?"sellaxe":q.key())){message(p,"&eYour rank or upgrade price changed. Please review it again.");confirm(p,id,season);return;}
        if(!currency.loaded(p.getUniqueId())){message(p,"&cYour balance is still loading. Try again shortly.");return;}
        int price=axe?100:q.price();if(!currency.has(p.getUniqueId(),"shard",price)){message(p,"&cYou need "+price+" Shards.");return;}
        String tx=reserve(p,"purchase",id,season);p.closeInventory();
        try{
            step(tx,"payment",()->{if(!currency.take(p,"shard",price,"rank-platform",tx))throw new IllegalStateException("Insufficient Shards");currency.flush();});
            if(axe){step(tx,"sellaxe",()->console("sellaxe give "+p.getName()+" 100"));finish(p,tx);message(p,"&aPurchased a Sell Axe with 100 durability for 100 Shards.");return;}
            var user=LuckPermsProvider.get().getUserManager().getUser(p.getUniqueId());if(user==null)throw new IllegalStateException("Permissions still loading");
            Instant expiry=resultingExpiry(q,Instant.now());
            var builder=InheritanceNode.builder(id);if(expiry!=null)builder.expiry(expiry);var node=builder.build();
            data.set("transactions."+tx+".source",q.source());data.set("transactions."+tx+".price",price);data.set("transactions."+tx+".expiry",expiry==null?"permanent":expiry.toString());
            data.set("transactions."+tx+".steps.membership","STARTED");dirty=true;saveRequired();
            var previousPaid=user.getNodes().stream().filter(this::paidMembership).toList();String previousPrimary=user.getPrimaryGroup();
            for(var old:previousPaid)user.data().remove(old);
            user.data().add(node);if(RANKS.subList(0,3).contains(previousPrimary)||previousPrimary.equals("default"))user.setPrimaryGroup(id);
            LuckPermsProvider.get().getUserManager().saveUser(user).whenComplete((v,error)->Bukkit.getScheduler().runTask(plugin,()->{
                if(error!=null){user.data().remove(node);for(var old:previousPaid)user.data().add(old);user.setPrimaryGroup(previousPrimary);LuckPermsProvider.get().getUserManager().saveUser(user);fail(p,tx,error);return;}
                try{
                    data.set("transactions."+tx+".steps.membership","DONE");dirty=true;saveRequired();
                    var r=rank(id);int factor=season?4:1;
                    UUID player=p.getUniqueId();String claimField=season?"seasonal-claims":"monthly-claims";
                    Map<String,Integer> rewardCredits=new HashMap<>();for(String field:List.of(claimField,"umbral","wyrmrest","gifts"))rewardCredits.put(field,Math.max(previousBonus(q,field,player),r.getInt(field)));
                    int claims=bonusDifference(q,claimField,player),umbral=bonusDifference(q,"umbral",player)*factor,wyrmrest=bonusDifference(q,"wyrmrest",player)*factor;
                    if(!q.renewal()&&claims>0)step(tx,"claims",()->console("adjustbonusclaimblocks "+p.getName()+" "+claims));
                    if(!q.renewal()&&umbral>0)step(tx,"umbral",()->console("cratekey give "+p.getName()+" bms_dark_loyal "+umbral));
                    if(!q.renewal()&&wyrmrest>0)step(tx,"wyrmrest",()->console("cratekey give "+p.getName()+" bms_eagle_ascendant "+wyrmrest));
                    String plan=root(p.getUniqueId())+".rank-plan";data.set(plan,null);data.set(plan+".rank",id);data.set(plan+".seasonal",season);data.set(plan+".expiry",expiry==null?"permanent":expiry.toString());for(var credit:rewardCredits.entrySet())data.set(plan+".reward-credit."+credit.getKey(),credit.getValue());dirty=true;saveRequired();
                    benefits.membership(p,id,expiry,q.upgrade()||q.renewal());
                    finish(p,tx);entitlement(p);message(p,q.renewal()?"&aRank renewed for "+termDays(id,season)+" more days. New expiry: "+expiryLabel(expiry):q.upgrade()?"&aUpgraded to "+r.getString("name")+" for "+price+" Shards. Your expiry date stays the same.":"&aYour "+(season?"Seasonal ":"Monthly ")+r.getString("name")+" rank is active!");
                }catch(Exception e){fail(p,tx,e);}
            }));
        }catch(Exception e){fail(p,tx,e);}
    }
    static int claimAllowance(boolean booster,boolean media,int playerBonus,int boosterBonus,int mediaBonus){return Math.max(playerBonus,Math.max(booster?boosterBonus:0,media?mediaBonus:0));}
    static int claimTopup(int target,int credited){return Math.max(0,target-credited);}
    void entitlement(Player p){
        var api=LuckPermsProvider.get();var user=api.getUserManager().getUser(p.getUniqueId());if(user==null)return;
        benefits.sync(p);
        Set<String> groups=new HashSet<>();for(var group:user.getInheritedGroups(api.getContextManager().getQueryOptions(p)))groups.add(group.getName());
        boolean media=groups.contains("youtuber"),booster=groups.contains("booster");
        int target=claimAllowance(booster,media,config.getInt("starting-claims.player-bonus",400),config.getInt("starting-claims.booster-bonus",900),config.getInt("starting-claims.media-bonus",1900));
        String key=root(p.getUniqueId())+".starting-claims-credited";
        if(!data.contains(key)&&data.getBoolean(root(p.getUniqueId())+".youtuber-claims")){
            data.set(key,Math.max(target,config.getInt("starting-claims.legacy-media-bonus",3500)));dirty=true;saveRequired();
        }
        int credited=data.getInt(key),amount=claimTopup(target,credited);
        if(amount<=0||pending(p.getUniqueId()))return;
        String tx=reserve(p,"starting-claims-v2",media?"youtuber":booster?"booster":"player",false);
        data.set("transactions."+tx+".amount",amount);data.set("transactions."+tx+".previous-credit",credited);data.set("transactions."+tx+".target-credit",target);dirty=true;saveRequired();
        try{step(tx,"claims",()->console("adjustbonusclaimblocks "+p.getName()+" "+amount));data.set(key,target);if(media)data.set(root(p.getUniqueId())+".youtuber-claims",true);finish(p,tx);}
        catch(Exception e){fail(p,tx,e);}
    }
    List<String> cosmetics(){return new ArrayList<>(Objects.requireNonNull(config.getConfigurationSection("cosmetics")).getKeys(false));}
    void cosmetics(Player p,int page){cosmetics(p,page,null,-1);}
    void cosmetics(Player p,int page,String replacingCycle,int replacingSlot){
        benefits.sync(p);
        Menu m=menu(p,"cosmetics","",false,page,54,"&8Free Cosmetic Choices");m.replacingCycle=replacingCycle;m.replacingSlot=replacingSlot;List<String> ids=cosmetics();
        for(int i=0;i<28;i++){int index=page*28+i;if(index>=ids.size())break;String id=ids.get(index);var r=config.getConfigurationSection("cosmetics."+id);
            boolean owned=p.hasPermission(r.getString("permission"));String cycle=replacingCycle!=null?replacingCycle:benefits.availableCycle(p);
            boolean linked=cycle!=null&&"RANK_LINKED".equals(data.getString(benefits.cycleRoot(p.getUniqueId(),cycle)+".mode"));
            ItemStack stack=item(Material.valueOf(r.getString("material")),r.getString("name"),List.of(owned?"&aAlready owned":replacingCycle!=null?"&eClick to replace your selected cosmetic":"&eClick to use one free choice",owned?"&7Access follows its original unlock conditions.":cycle==null?"&7No unused rank choices available.":linked?"&eUsable while the qualifying rank is active.":"&aPermanent cosmetic unlock.","&7No Shards are charged."));
            if(r.getInt("model-data")>0){var meta=stack.getItemMeta();meta.setCustomModelData(r.getInt("model-data"));stack.setItemMeta(meta);}m.inv.setItem(10+(i/7)*9+i%7,stack);
        }
        m.inv.setItem(47,item(Material.CLOCK,"&bChange Rank Cosmetic",List.of("&7Change each selected slot once per 30-day period.","&7Seasonal includes four selection periods.","&7View your selections and next-change countdown.","&eClick to view")));
        m.inv.setItem(4,item(Material.EMERALD,"&dChoices: "+benefits.available(p),List.of("&7Free cosmetic unlocks from your rank.")));
        if(page>0)m.inv.setItem(45,item(Material.ARROW,"&ePrevious",List.of()));if((page+1)*28<ids.size())m.inv.setItem(53,item(Material.ARROW,"&eNext",List.of()));
        m.inv.setItem(49,item(Material.ARROW,"&cBack",List.of()));p.openInventory(m.inv);
    }
    void selectionMenu(Player p){
        benefits.sync(p);Menu m=menu(p,"cosmetic-slots","",false,0,54,"&8Change Rank Cosmetics");m.selections=benefits.selections(p);
        m.inv.setItem(4,item(Material.CLOCK,"&bMonthly Cosmetic Changes",List.of("&7One choice per slot in each 30-day period.","&7Changing removes the previous rank-issued access.","&7Separately purchased cosmetics remain yours.","&7Unused periods are not banked.")));
        for(int i=0;i<m.selections.size()&&i<28;i++){
            var selection=m.selections.get(i);var cosmetic=config.getConfigurationSection("cosmetics."+selection.cosmetic());if(cosmetic==null)continue;
            List<String> lore=new ArrayList<>(List.of("&7Selection slot: &f"+(selection.slot()+1),"&e"+benefits.changeStatus(selection),selection.ready()?"&aClick to choose a replacement":"&7Next period: &f"+expiryLabel(selection.next())));
            m.inv.setItem(10+(i/7)*9+i%7,item(Material.valueOf(cosmetic.getString("material")),cosmetic.getString("name"),lore));
        }
        if(m.selections.isEmpty())m.inv.setItem(22,item(Material.BOOK,"&eNo rank-linked selections yet",List.of("&7Choose an included cosmetic first.","&7Permanent unlocks are not replaced here.")));
        m.inv.setItem(49,item(Material.ARROW,"&cBack",List.of()));p.openInventory(m.inv);
    }
    void unlock(Player p,String id){unlock(p,id,null,-1);}
    void unlock(Player p,String id,String replacingCycle,int replacingSlot){
        benefits.sync(p);
        String root=root(p.getUniqueId());var cosmetic=config.getConfigurationSection("cosmetics."+id);String permission=cosmetic.getString("permission");
        if(p.hasPermission(permission)){message(p,"&eYou already own this cosmetic.");return;}if(pending(p.getUniqueId())||(replacingCycle==null&&benefits.available(p)<=0)){message(p,"&cNo free cosmetic choices are available.");return;}
        var user=LuckPermsProvider.get().getUserManager().getUser(p.getUniqueId());if(user==null)return;
        String cycle=replacingCycle!=null?replacingCycle:benefits.availableCycle(p);if(cycle==null){message(p,"&cNo free cosmetic choices are available.");return;}
        RankCosmetics.Selection replacement=replacingCycle==null?null:benefits.selection(p,replacingCycle,replacingSlot);
        if(replacingCycle!=null&&(replacement==null||!replacement.ready())){message(p,"&e"+(replacement==null?"This selection is no longer active.":benefits.changeStatus(replacement)));return;}
        String tx=reserve(p,replacement==null?"cosmetic":"cosmetic-replacement",id,false);data.set("transactions."+tx+".cosmetic-cycle",cycle);
        if(replacement!=null){data.set("transactions."+tx+".previous-cosmetic",replacement.cosmetic());data.set("transactions."+tx+".selection-slot",replacement.slot());}
        try{user.data().add(replacement==null?benefits.grant(p,id,permission,cycle):benefits.replace(p,user,replacement,id,permission));}catch(RuntimeException error){fail(p,tx,error);return;}
        LuckPermsProvider.get().getUserManager().saveUser(user).whenComplete((v,error)->Bukkit.getScheduler().runTask(plugin,()->{
            if(error!=null){fail(p,tx,error);return;}finish(p,tx);benefits.sync(p);message(p,"&aCosmetic selected. Equip it in /cosmetics. The menu shows whether it is permanent or rank-linked.");if(p.isOnline())cosmetics(p,0);
        }));
    }
    @EventHandler public void click(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu m))return;e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p)||!m.owner.equals(p.getUniqueId())||e.getRawSlot()<0||e.getRawSlot()>=m.inv.getSize()||(e.getClick()!=ClickType.LEFT&&e.getClick()!=ClickType.RIGHT))return;
        long now=System.currentTimeMillis();if(now-clicks.getOrDefault(p.getUniqueId(),0L)<300)return;clicks.put(p.getUniqueId(),now);int slot=e.getRawSlot();
        Bukkit.getScheduler().runTask(plugin,()->{if(!p.isOnline()||p.getOpenInventory().getTopInventory().getHolder()!=m)return;
            try{switch(m.kind){
                case "ranks" -> {if(slot==2||slot==6)showRanks(p,slot==6);else if(slot==46){var active=activeRank(p);if(active!=null)confirm(p,active.id(),active.seasonal());else message(p,"&eNo active paid rank is available to renew.");}else if(slot==48)cosmetics(p,0);else if(slot==50)daily(p);else for(int i=0;i<RANK_SLOTS.length;i++)if(slot==RANK_SLOTS[i]){if(e.getClick()==ClickType.RIGHT)preview(p,RANKS.get(i),m.seasonal);else confirm(p,RANKS.get(i),m.seasonal);}}
                case "preview" -> {if(slot==49)showRanks(p,m.seasonal);else if(slot==45&&rank(m.rank).contains("kit")){p.closeInventory();p.performCommand("kit claim "+rank(m.rank).getString("kit"));}}
                case "confirm" -> {if(slot==15)showRanks(p,m.seasonal);else if(slot==11)purchase(p,m.rank,m.seasonal,m.quoteKey);}
                case "daily" -> {if(slot==45)showRanks(p,false);else if(slot==53)p.closeInventory();else if(slot==2)claim(p,day(p.getUniqueId()));else {int clicked=dayAt(slot);if(clicked>0)claim(p,clicked);}}
                case "cosmetic-slots" -> {if(slot==49)cosmetics(p,0);else{int row=slot/9-1,col=slot%9-1,index=row*7+col;if(row>=0&&row<4&&col>=0&&col<7&&index<m.selections.size()){var selection=m.selections.get(index);var current=benefits.selection(p,selection.cycle(),selection.slot());if(current!=null&&current.ready())cosmetics(p,0,current.cycle(),current.slot());else message(p,"&e"+(current==null?"This rank selection is no longer active.":benefits.changeStatus(current)));}}}
                case "cosmetics" -> {if(slot==49)showRanks(p,false);else if(slot==47)selectionMenu(p);else if(slot==45&&m.page>0)cosmetics(p,m.page-1,m.replacingCycle,m.replacingSlot);else if(slot==53)cosmetics(p,m.page+1,m.replacingCycle,m.replacingSlot);else {int row=slot/9-1,col=slot%9-1,index=m.page*28+row*7+col;if(row>=0&&row<4&&col>=0&&col<7&&index<cosmetics().size())unlock(p,cosmetics().get(index),m.replacingCycle,m.replacingSlot);}}
            }}catch(Exception error){plugin.getLogger().log(java.util.logging.Level.SEVERE,"Rank menu action failed",error);message(p,"&cThis action could not complete. Please contact staff.");}
        });
    }
    @EventHandler public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);}
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(!(sender instanceof Player p)){sender.sendMessage("Use in game. Audit: /bmsrankutilities audit");return true;}
        switch(command.getName()){
            case "ranks" -> showRanks(p,false);
            case "rankrewards" -> {entitlement(p);cosmetics(p,0);}
            case "daily" -> {if(args.length==1&&args[0].equalsIgnoreCase("claim"))claim(p,day(p.getUniqueId()));else daily(p);}
            case "bmsrankshop" -> {if(args.length==1&&args[0].equalsIgnoreCase("sellaxe"))confirm(p,"sellaxe",false);else showRanks(p,false);}
        }return true;
    }
    void saveRequired(){
        if(!dirty)return;
        try{Path dest=plugin.getDataFolder().toPath().resolve("platform-data.yml"),tmp=dest.resolveSibling("platform-data.yml.tmp");Files.createDirectories(dest.getParent());Files.writeString(tmp,data.saveToString());try{Files.move(tmp,dest,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,dest,StandardCopyOption.REPLACE_EXISTING);}dirty=false;}catch(IOException e){throw new IllegalStateException("Cannot persist rank/reward state",e);}
    }
    void save(){try{saveRequired();}catch(Exception e){plugin.getLogger().log(java.util.logging.Level.SEVERE,"Cannot save rank platform",e);}}
    void stop(){for(Player p:Bukkit.getOnlinePlayers())if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu)p.closeInventory();save();if(benefits!=null)benefits.close();}
    int auditUpgrades(){
        int checks=0;Instant now=Instant.parse("2030-12-01T00:00:00Z"),expiry=now.plus(Duration.ofDays(12));
        for(boolean season:List.of(false,true)){
            int[] full=season?new int[]{1500,2100,2700}:new int[]{500,700,900};
            for(int target=0;target<3;target++){
                Quote fresh=quote(RANKS.get(target),season,null);if(!fresh.allowed()||fresh.upgrade()||fresh.price()!=full[target])throw new IllegalStateException("Fresh rank price");checks++;
                for(int source=0;source<3;source++){
                    Quote q=quote(RANKS.get(target),season,new ActiveRank(RANKS.get(source),season,expiry));
                    if(source<target){if(!q.allowed()||q.price()!=full[target]-full[source]||!expiry.equals(q.expiry())||!q.upgrade())throw new IllegalStateException("Upgrade price / expiry");}
                    else if(source==target){if(!q.allowed()||!q.renewal()||q.upgrade()||q.price()!=full[target]||!resultingExpiry(q,now).equals(expiry.plus(Duration.ofDays(season?120:30))))throw new IllegalStateException("Renewal price / extension mismatch");}
                    else if(q.allowed())throw new IllegalStateException("Downgrade allowed");checks++;
                }
            }
            if(quote("celestial",!season,new ActiveRank("abyss",season,expiry)).allowed())throw new IllegalStateException("Cross-plan upgrade accepted");checks++;
        }
        UUID auditId=UUID.randomUUID();String plan=root(auditId)+".rank-plan";
        try{
            List<net.luckperms.api.node.Node> nodes=List.of(InheritanceNode.builder("abyss").expiry(expiry).build(),InheritanceNode.builder("celestial").expiry(now.minusSeconds(1)).build(),InheritanceNode.builder("eternal").expiry(expiry).withContext("server","other").build(),InheritanceNode.builder("booster").build());
            ActiveRank current=activeRank(auditId,nodes,now);if(current==null||!current.id().equals("abyss")||current.seasonal()||!expiry.equals(current.expiry()))throw new IllegalStateException("Active direct membership selection");checks++;
            if(activeRank(auditId,List.of(InheritanceNode.builder("abyss").expiry(now.minusSeconds(1)).build()),now)!=null)throw new IllegalStateException("Expired rank credit accepted");checks++;
            if(paidMembership(nodes.get(2))||paidMembership(nodes.get(3))||!paidMembership(nodes.get(0)))throw new IllegalStateException("Unrelated/contextual memberships would be removed");checks++;
            var permanent=activeRank(auditId,List.of(InheritanceNode.builder("abyss").build()),now);if(quote("eternal",false,permanent).expiry()!=null)throw new IllegalStateException("Permanent grant expiry lost");checks++;
            data.set(plan+".rank","abyss");data.set(plan+".seasonal",true);data.set(plan+".expiry",expiry.toString());
            if(!activeRank(auditId,nodes,now).seasonal())throw new IllegalStateException("Near-expiry seasonal plan lost");checks++;
            data.set(plan,null);receiptPlans.put(auditId+":abyss",true);if(!activeRank(auditId,nodes,now).seasonal())throw new IllegalStateException("Legacy seasonal receipt ignored");checks++;receiptPlans.remove(auditId+":abyss");
            Instant stacked=now.plus(Duration.ofDays(65));data.set(plan+".rank","abyss");data.set(plan+".seasonal",false);data.set(plan+".expiry",stacked.plusNanos(123456789).toString());
            if(activeRank(auditId,List.of(InheritanceNode.builder("abyss").expiry(stacked).build()),now).seasonal())throw new IllegalStateException("Stacked Monthly plan misread as Seasonal");checks++;
            Quote renew=quote("abyss",false,new ActiveRank("abyss",false,stacked));Instant extended=resultingExpiry(renew,now);
            if(!extended.equals(stacked.plus(Duration.ofDays(30)))||quote("abyss",false,new ActiveRank("abyss",false,extended)).key().equals(renew.key()))throw new IllegalStateException("Renewal remaining time / stale confirmation");checks++;
            if(!sameExpiry(stacked,data.getString(plan+".expiry"))||sameExpiry(stacked.plusSeconds(1),data.getString(plan+".expiry")))throw new IllegalStateException("Permission expiry precision");checks++;
            Quote first=quote("celestial",false,new ActiveRank("abyss",false,expiry));
            if(bonusDifference(first,"monthly-claims")!=1500||bonusDifference(first,"gifts")!=2||bonusDifference(first,"umbral")!=0||bonusDifference(first,"wyrmrest")!=3)throw new IllegalStateException("First upgrade additional bonuses");checks++;
            data.set(plan+".rank","celestial");data.set(plan+".seasonal",false);data.set(plan+".expiry",expiry.toString());data.set(plan+".reward-credit.umbral",3);
            Quote second=quote("eternal",false,new ActiveRank("celestial",false,expiry));
            if(bonusDifference(second,"umbral",auditId)!=0||bonusDifference(second,"wyrmrest",auditId)!=0||bonusDifference(second,"gifts",auditId)!=2||bonusDifference(second,"monthly-claims",auditId)!=1500)throw new IllegalStateException("Chained upgrades duplicate bonuses");checks++;
            if(first.key().equals(second.key())||first.key().equals(quote("celestial",false,new ActiveRank("abyss",false,expiry.plusSeconds(1))).key()))throw new IllegalStateException("Stale confirmation not detected");checks++;
        }finally{data.set(root(auditId),null);receiptPlans.remove(auditId+":abyss");}
        return checks;
    }
    void reloadSettings(CommandSender sender){
        String old=config.saveToString();
        try{
            config.load(new File(plugin.getDataFolder(),"platform.yml"));benefits.validate();
            for(String rank:RANKS.subList(0,3))if(termDays(rank,false)!=30||termDays(rank,true)!=120)throw new IllegalArgumentException("Monthly must be 30 days and Seasonal must be 120 days.");
            for(Player p:Bukkit.getOnlinePlayers())benefits.sync(p);
            sender.sendMessage("Rank settings reloaded. New cosmetic selections use the configured mode; existing unlocks retain their original mode.");
        }catch(Exception error){try{config.loadFromString(old);}catch(Exception ignored){}sender.sendMessage("Rank settings were not applied: "+error.getMessage());}
    }
    void audit(CommandSender sender){
        int checks=auditUpgrades()+benefits.audit();
        ZoneId dhaka=ZoneId.of("Asia/Dhaka");
        if(!rewardDate(Instant.parse("2030-12-01T23:59:59Z"),dhaka,6).equals("2030-12-01")||!rewardDate(Instant.parse("2030-12-02T00:00:00Z"),dhaka,6).equals("2030-12-02")||!rewardDate(Instant.parse("2030-12-01T18:00:00Z"),dhaka,6).equals("2030-12-01")||!claimedPeriod("2030-12-02","2030-12-01"))throw new IllegalStateException("6am Bangladesh reset boundary / transition duplicate claim");checks+=4;
        for(String rankId:RANKS){
            ItemStack probe=item(Material.valueOf(rank(rankId).getString("icon")),"Rank tooltip",List.of("Rank perks stay visible"));
            var display=probe.getData(io.papermc.paper.datacomponent.DataComponentTypes.TOOLTIP_DISPLAY);
            if(probe.getType().name().endsWith("BUNDLE")&&(display==null||display.hideTooltip()||!display.hiddenComponents().contains(io.papermc.paper.datacomponent.DataComponentTypes.BUNDLE_CONTENTS)||!probe.getItemMeta().hasLore()))throw new IllegalStateException("Bundle contents tooltip not hidden for "+rankId);
            checks++;
        }
        for(int d=1;d<=30;d++){
            var reward=config.getConfigurationSection("daily."+d);
            if(reward==null||reward.getDouble("money")<=0||reward.getInt("shards")<0||reward.getInt("claims")<0||rewardItems(d).isEmpty())throw new IllegalStateException("Invalid reward day "+d);checks++;
        }
        if(following(1)!=2||following(29)!=30||following(30)!=1)throw new IllegalStateException("Reward cycle boundary");checks++;
        record ClaimCase(String label,int clicked,int next,String last,String now,double seconds,boolean pending,boolean allowed){}
        for(var test:List.of(
            new ClaimCase("one hour no longer enough",1,1,"","2030-12-01",3600,false,false),
            new ClaimCase("one second short",1,1,"","2030-12-01",7199,false,false),
            new ClaimCase("two hours reached",1,1,"","2030-12-01",7200,false,true),
            new ClaimCase("future reward",2,1,"","2030-12-01",7200,false,false),
            new ClaimCase("same day repeat",2,2,"2030-12-01","2030-12-01",7200,false,false),
            new ClaimCase("missed seven days",2,2,"2030-12-01","2030-12-08",7200,false,true),
            new ClaimCase("pending delivery after reconnect",2,2,"2030-12-01","2030-12-08",7200,true,false),
            new ClaimCase("cycle restart tomorrow",1,1,"2030-12-30","2030-12-31",7200,false,true),
            new ClaimCase("fraction short",1,1,"","2030-12-01",7199.999,false,false))){
            if(eligible(test.clicked(),test.next(),test.last(),test.now(),test.seconds(),test.pending())!=test.allowed())throw new IllegalStateException(test.label());checks++;
        }
        if(!countable(false,true,true,1_000_000_000L,1_000_000_000L)||countable(true,true,true,1_000_000_000L,1_000_000_000L)||countable(false,true,true,121_000_000_000L,1_000_000_000L)||countable(false,true,true,0,30_000_000_000L))throw new IllegalStateException("Active/AFK/idle/lag time gate");checks+=4;
        if(migratedSeconds(3500,1,false,7200)!=3500||migratedSeconds(7200,1,true,7200)!=0||migratedSeconds(3500,2,true,7200)!=3500||migratedSeconds(9000,2,false,7200)!=7200)throw new IllegalStateException("Timer rollover / consumed-progress migration");checks+=4;
        for(String id:RANKS){var r=rank(id);if(r.getBoolean("purchasable")!=(RANKS.indexOf(id)<3))throw new IllegalStateException("Special rank purchase gate");if(r.contains("kit")&&kits.kit(r.getString("kit"))==null)throw new IllegalStateException("Missing rank kit "+id);checks++;}
        if(rank("booster").getInt("gifts")!=0||rank("youtuber").getInt("gifts")!=1||cosmetics().isEmpty())throw new IllegalStateException("Gift definition mismatch");checks++;
        if(Bukkit.getCommandMap().getCommand("daily")!=plugin.getCommand("daily")||Bukkit.getCommandMap().getCommand("ranks")!=plugin.getCommand("ranks"))throw new IllegalStateException("Obsolete menu still owns commands");checks+=2;
        if(requiredSeconds()!=7200||rank("youtuber").getInt("claim-bonus")!=1900||rank("youtuber").getInt("jobs")!=2)throw new IllegalStateException("Updated reward / rank policy not loaded");checks++;
        if(claimAllowance(false,false,400,900,1900)!=400||claimAllowance(true,false,400,900,1900)!=900||claimAllowance(false,true,400,900,1900)!=1900||claimAllowance(true,true,400,900,1900)!=1900)throw new IllegalStateException("Starting allowance tier totals");checks+=4;
        if(claimTopup(400,0)!=400||claimTopup(900,400)!=500||claimTopup(1900,900)!=1000||claimTopup(900,900)!=0||claimTopup(400,1900)!=0||claimTopup(1900,3500)!=0)throw new IllegalStateException("Claim top-up duplicate/upgrade/legacy preservation");checks+=6;
        if(rank("booster").getInt("claim-bonus")!=900||rank("booster").getInt("homes")!=2||rank("booster").getInt("vaults")!=2||rank("booster").getInt("auction")!=8||rank("booster").getInt("orders")!=8||!rank("youtuber").getString("name").equals("MEDIA"))throw new IllegalStateException("Booster/MEDIA policy mismatch");checks++;
        Set<Integer> cells=new HashSet<>();for(int day=1;day<=30;day++){
            if(!cells.add(daySlot(day))||dayAt(daySlot(day))!=day||config.getInt("daily."+day+".shards")!=day)throw new IllegalStateException("Calendar layout / ascending Shards mismatch");checks++;
        }
        for(int control:List.of(2,4,6,16,25,34,43,45,52,53))if(dayAt(control)!=-1)throw new IllegalStateException("Calendar control overlaps a reward");checks++;
        UUID auditId=UUID.randomUUID();
        Player probe=(Player)java.lang.reflect.Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(o,m,a)->switch(m.getName()){
            case "getUniqueId"->auditId;
            case "getName","toString"->"RankPlatformAudit";
            case "hashCode"->auditId.hashCode();
            case "equals"->o==a[0];
            default->throw new UnsupportedOperationException(m.getName());
        });
        String tx=null;
        try{
            Menu calendar=menu(probe,"daily","",false,0,54,"Daily Rewards Audit");renderDaily(probe,calendar);
            if(calendar.inv.getItem(daySlot(30)).getType()!=Material.PURPLE_SHULKER_BOX||calendar.inv.getItem(45).getType()!=Material.ARROW||calendar.inv.getItem(53).getType()!=Material.BARRIER)throw new IllegalStateException("Rendered calendar controls / finale missing");checks++;
            data.set(root(auditId)+".date",today());data.set(root(auditId)+".seconds",7200);renderDaily(probe,calendar,true);
            if(calendar.inv.getItem(2).getType()!=Material.LIME_SHULKER_BOX||calendar.inv.getItem(daySlot(1)).getType()!=Material.LIME_SHULKER_BOX)throw new IllegalStateException("Rendered ready-to-claim state missing");checks++;
            tx=reserve(probe,"synthetic-audit","none",false);
            try{reserve(probe,"synthetic-audit","none",false);throw new AssertionError("Duplicate reservation accepted");}catch(IllegalStateException expected){checks++;}
            int[] deliveries={0};step(tx,"idempotency",()->deliveries[0]++);step(tx,"idempotency",()->deliveries[0]++);
            if(deliveries[0]!=1)throw new IllegalStateException("Duplicate delivery");checks++;
            data.set("transactions."+tx+".steps.uncertain","STARTED");dirty=true;saveRequired();
            try{step(tx,"uncertain",()->deliveries[0]++);throw new AssertionError("Uncertain step was replayed");}catch(IllegalStateException expected){checks++;}
            var reloaded=YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(),"platform-data.yml"));
            if(!tx.equals(reloaded.getString(root(auditId)+".pending"))||!"STARTED".equals(reloaded.getString("transactions."+tx+".steps.uncertain")))throw new IllegalStateException("Pending delivery lost across reload");checks++;
        }finally{busy.remove(auditId);data.set(root(auditId),null);if(tx!=null)data.set("transactions."+tx,null);dirty=true;saveRequired();}
        sender.sendMessage("RANK PLATFORM AUDIT PASS: checks="+checks+" rankUpgrades=true differenceOnly=true expiryPreserved=true noDuplicateUpgradeBonuses=true personal30DayCycle=true missedDaysRetained=true twoHoursPerDay=true noRealPlayerCharges=true referenceStyleMaterials=true protectedPreviews=true");
    }
}
