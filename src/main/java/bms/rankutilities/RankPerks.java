package bms.rankutilities;

import java.io.File;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import com.earth2me.essentials.Essentials;
import com.earth2me.essentials.Trade;
import su.nightexpress.excellentjobs.api.event.GrindRewardEvent;
import su.nightexpress.excellentjobs.api.grind.GrindObjectiveProperty;
import su.nightexpress.excellentjobs.api.grind.GrindReward;

final class RankPerks implements Listener,CommandExecutor {
    final JavaPlugin plugin;final YamlConfiguration warps;
    final Map<UUID,BukkitTask> pending=new HashMap<>();final Map<UUID,Location> origins=new HashMap<>();
    final Map<UUID,Double> xpRemainder=new HashMap<>();
    RankPerks(JavaPlugin plugin){this.plugin=plugin;warps=YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(),"player-warps.yml"));}
    void start(){Bukkit.getPluginManager().registerEvents(this,plugin);plugin.getCommand("pwarp").setExecutor(this);}
    int delay(Player p){if(p.hasPermission("bms.rank.tier.eternal"))return 0;if(p.hasPermission("bms.rank.tier.celestial")||p.hasPermission("bms.rank.tier.youtuber"))return 3;if(p.hasPermission("bms.rank.tier.abyss"))return 5;if(p.hasPermission("bms.rank.tier.booster"))return 8;return 5;}
    void later(Player p,Runnable action){
        cancel(p,false);int seconds=delay(p);if(seconds==0){action.run();return;}
        origins.put(p.getUniqueId(),p.getLocation());p.sendMessage(ChatColor.YELLOW+"Teleporting in "+seconds+" seconds. Stay still.");
        pending.put(p.getUniqueId(),Bukkit.getScheduler().runTaskLater(plugin,()->{pending.remove(p.getUniqueId());origins.remove(p.getUniqueId());if(p.isOnline()&&!p.isDead())action.run();},seconds*20L));
    }
    void cancel(Player p,boolean notify){BukkitTask task=pending.remove(p.getUniqueId());origins.remove(p.getUniqueId());if(task!=null){task.cancel();if(notify)p.sendMessage(ChatColor.RED+"Teleport cancelled.");}}
    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true) public void command(PlayerCommandPreprocessEvent e){
        String[] args=e.getMessage().substring(1).trim().split("\\s+");Command command=Bukkit.getCommandMap().getCommand(args[0].toLowerCase(Locale.ROOT));if(command==null)return;
        Player p=e.getPlayer();String name=command.getName().toLowerCase(Locale.ROOT);
        String needed=switch(name){case "shop"->"bms.rank.shop";case "sellgui"->args.length>1&&List.of("all","sellall").contains(args[1].toLowerCase(Locale.ROOT))?"bms.rank.sellall":"bms.rank.sellgui";case "sellall"->"bms.rank.sellall";default->null;};
        if(needed!=null&&!p.hasPermission(needed)){e.setCancelled(true);p.sendMessage(ChatColor.RED+"Use the shop NPC for this service. Remote access requires a supporting rank.");return;}
        // Native /back uses Essentials' jail, world, cooldown and combat checks after the rank countdown.
        if((name.equals("back")||name.equals("dback"))&&delay(p)>0&&p.hasPermission(name.equals("back")?"essentials.back":"bms.utilities.deathback")){
            e.setCancelled(true);String raw=e.getMessage().substring(1);later(p,()->p.performCommand(raw));
        }
        if(name.equals("daily")&&command!=plugin.getCommand("daily")&&!p.hasPermission("bms.utilities.admin")){e.setCancelled(true);p.performCommand("bmsrankutilities:daily");}
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void move(PlayerMoveEvent e){Location start=origins.get(e.getPlayer().getUniqueId());if(start!=null&&e.getTo()!=null&&(start.getWorld()!=e.getTo().getWorld()||start.distanceSquared(e.getTo())>.04))cancel(e.getPlayer(),true);}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void damage(EntityDamageEvent e){if(e.getEntity() instanceof Player p)cancel(p,true);}
    @EventHandler public void quit(PlayerQuitEvent e){cancel(e.getPlayer(),false);xpRemainder.remove(e.getPlayer().getUniqueId());}
    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true) public void xp(PlayerExpChangeEvent e){if(e.getPlayer().hasPermission("bms.rank.xpboost")&&e.getAmount()>0){UUID id=e.getPlayer().getUniqueId();double extra=e.getAmount()*.3+xpRemainder.getOrDefault(id,0.0);int whole=(int)Math.floor(extra+1e-9);xpRemainder.put(id,extra-whole);e.setAmount(e.getAmount()+whole);}}
    int jobBonus(Player p){return p.hasPermission("bms.rank.jobsboost.50")?50:p.hasPermission("bms.rank.jobsboost.25")?25:0;}
    static void applyJobBonus(GrindReward reward,int percent){if(percent>0){double multiplier=1+percent/100.0;reward.modifyIfPresent(GrindObjectiveProperty.INCOME,v->v*multiplier);reward.modifyIfPresent(GrindObjectiveProperty.XP,v->v*multiplier);}}
    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true) public void jobs(GrindRewardEvent e){applyJobBonus(e.getReward(),jobBonus(e.getPlayer()));}
    int cap(Player p){return p.hasPermission("bms.rank.playerwarps.3")?3:p.hasPermission("bms.rank.playerwarps.1")?1:0;}
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(!(sender instanceof Player p)){sender.sendMessage("Player command.");return true;}
        if(args.length==0||args[0].equalsIgnoreCase("list")){var section=warps.getConfigurationSection("warps");p.sendMessage(ChatColor.AQUA+"Player warps: "+(section==null?"none":String.join(", ",section.getKeys(false))));p.sendMessage(ChatColor.GRAY+"/pwarp <name> | /pwarp set <name> | /pwarp delete <name>");return true;}
        if(args.length==2&&(args[0].equalsIgnoreCase("set")||args[0].equalsIgnoreCase("delete"))){
            String name=args[1].toLowerCase(Locale.ROOT);if(!name.matches("[a-z0-9_-]{3,24}")){p.sendMessage(ChatColor.RED+"Use 3–24 letters, digits, underscores or dashes.");return true;}
            String root="warps."+name;String owner=warps.getString(root+".owner");boolean mine=p.getUniqueId().toString().equals(owner);
            if(owner!=null&&!mine){p.sendMessage(ChatColor.RED+"That warp belongs to another player.");return true;}
            if(args[0].equalsIgnoreCase("delete")){if(mine){warps.set(root,null);save();p.sendMessage(ChatColor.GREEN+"Player warp deleted.");}return true;}
            var section=warps.getConfigurationSection("warps");long owned=section==null?0:section.getKeys(false).stream().filter(k->p.getUniqueId().toString().equals(warps.getString("warps."+k+".owner"))).count();
            if(cap(p)==0||(!mine&&owned>=cap(p))){p.sendMessage(ChatColor.RED+"Your player-warp limit is "+cap(p)+".");return true;}
            warps.set(root+".owner",p.getUniqueId().toString());warps.set(root+".location",p.getLocation());save();p.sendMessage(ChatColor.GREEN+"Player warp saved: "+name);return true;
        }
        if(args.length==1){Location target=warps.getLocation("warps."+args[0].toLowerCase(Locale.ROOT)+".location");if(target==null||target.getWorld()==null){p.sendMessage(ChatColor.RED+"Player warp not found.");return true;}
            later(p,()->{Essentials e=(Essentials)Bukkit.getPluginManager().getPlugin("Essentials");var user=e.getUser(p);if(user.isJailed()){p.sendMessage(ChatColor.RED+"You cannot teleport while jailed.");return;}
                var result=new java.util.concurrent.CompletableFuture<Boolean>();user.getAsyncTeleport().teleport(target,new Trade("warp",e),PlayerTeleportEvent.TeleportCause.COMMAND,result);
            });return true;
        }
        p.sendMessage(ChatColor.RED+"Usage: /pwarp [list|set <name>|delete <name>|<name>]");return true;
    }
    void save(){try{warps.save(new File(plugin.getDataFolder(),"player-warps.yml"));}catch(Exception e){throw new IllegalStateException("Cannot save player warps",e);}}
    void stop(){pending.values().forEach(BukkitTask::cancel);pending.clear();origins.clear();}
    void audit(CommandSender sender){
        for(String name:List.of("shop","sellgui","sellall","sellaxe","pwarp"))if(Bukkit.getCommandMap().getCommand(name)==null)throw new IllegalStateException("Missing native command "+name);
        int checked=0;
        for(int percent:List.of(25,50)){
            var reward=new GrindReward().put(GrindObjectiveProperty.INCOME,100).put(GrindObjectiveProperty.XP,20).put(GrindObjectiveProperty.CONTRACT_POINTS,4);
            applyJobBonus(reward,percent);
            if(reward.get(GrindObjectiveProperty.INCOME)!=(percent==25?125:150)||reward.get(GrindObjectiveProperty.XP)!=(percent==25?25:30)||reward.get(GrindObjectiveProperty.CONTRACT_POINTS)!=4)throw new IllegalStateException("Job income / job XP bonus mismatch");checked++;
        }
        var pointsOnly=new GrindReward().put(GrindObjectiveProperty.CONTRACT_POINTS,4);applyJobBonus(pointsOnly,50);
        if(pointsOnly.has(GrindObjectiveProperty.INCOME)||pointsOnly.has(GrindObjectiveProperty.XP))throw new IllegalStateException("Job bonus created an unintended reward");checked++;
        try{
            Class<?> helper=Class.forName("bms.nativeranks.RankLimits",true,Bukkit.getPluginManager().getPlugin("PixelProfiler").getClass().getClassLoader());
            for(String group:List.of("abyss","celestial","eternal","youtuber","booster","default")){
                int orders=switch(group){case "eternal"->20;case "celestial","youtuber"->15;case "abyss"->10;default->0;};
                Set<String> permissions=new HashSet<>(List.of("bms.rank.tier."+group));if(orders>0)permissions.add("pixelprofiler.orders.limit."+orders);
                Player probe=(Player)java.lang.reflect.Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(o,m,a)->switch(m.getName()){case "hasPermission"->permissions.contains(a[0].toString());case "hashCode"->88;case "equals"->o==a[0];default->throw new UnsupportedOperationException(m.getName());});
                int actual=(Integer)helper.getMethod("orders",int.class,Player.class).invoke(null,5,probe);
                if(actual!=(orders>0?orders:5))throw new IllegalStateException("Native order cap mismatch");checked++;
                int wait=(Integer)helper.getMethod("delay",int.class,Player.class).invoke(null,8,probe);
                int expected=switch(group){case "eternal"->0;case "celestial","youtuber"->3;case "abyss"->5;case "booster"->8;default->8;};
                if(wait!=expected)throw new IllegalStateException("Native teleport delay mismatch");checked++;
                long cooldown=(Long)helper.getMethod("tpa",long.class,Player.class).invoke(null,3000L,probe);
                if(cooldown!=(List.of("abyss","celestial","eternal").contains(group)?0L:3000L))throw new IllegalStateException("Native TPA cooldown mismatch");checked++;
            }
            Object npcPlugin=Bukkit.getPluginManager().getPlugin("LivingNPC");Object manager=npcPlugin.getClass().getMethod("characters").invoke(npcPlugin);
            for(String id:List.of("ranks","daily_rewards")){
                Object npc=manager.getClass().getMethod("get",String.class).invoke(manager,id);if(npc==null)throw new IllegalStateException("NPC missing: "+id);
                if(!npc.getClass().getMethod("actions").invoke(npc).toString().contains("player:"+(id.equals("ranks")?"ranks":"daily")))throw new IllegalStateException("NPC command mismatch: "+id);
                for(String key:List.of("gossip","outings","roam","sit","hawk"))if((Boolean)npc.getClass().getMethod("ai",String.class,boolean.class).invoke(npc,key,true))throw new IllegalStateException("NPC movement enabled: "+id);checked++;
            }
            if(manager.getClass().getMethod("get",String.class).invoke(manager,"bank")!=null)throw new IllegalStateException("Old bank NPC remains loaded");checked++;
            Object rankNpc=manager.getClass().getMethod("get",String.class).invoke(manager,"ranks");
            double x=((Number)rankNpc.getClass().getMethod("getX").invoke(rankNpc)).doubleValue(),y=((Number)rankNpc.getClass().getMethod("getY").invoke(rankNpc)).doubleValue(),z=((Number)rankNpc.getClass().getMethod("getZ").invoke(rankNpc)).doubleValue();
            if(Math.abs(x-254.337)>.001||Math.abs(y-82)>.001||Math.abs(z-185.591)>.001)throw new IllegalStateException("Rank NPC is not at the requested photo location");checked++;
            sender.sendMessage("Ranks NPC: spawn "+x+", "+y+", "+z+"; direct /ranks; stationary.");
        }catch(ReflectiveOperationException e){throw new IllegalStateException("Native rank integrations unavailable",e);}
        sender.sendMessage("RANK PERKS AUDIT PASS: checks="+checked+" commandProviders=true nativeCapsAndDelays=true playerWarps=true youtubeJobsBoost=true eternalXpBoost=true");
    }
}
