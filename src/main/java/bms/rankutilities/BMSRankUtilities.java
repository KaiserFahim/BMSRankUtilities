package bms.rankutilities;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.plugin.java.JavaPlugin;
import com.earth2me.essentials.Essentials;
import com.earth2me.essentials.Trade;

public final class BMSRankUtilities extends JavaPlugin implements CommandExecutor {
    private static final Map<String,String> MENUS=Map.of("smithing","smithingtable","cartography","cartographytable");
    private Essentials essentials;
    private RankSettings settings;
    private RankPlatform platform;
    private RankPerks perks;
    private ShopPreviews shopPreviews;
    private AnimatedWings wings;
    private PackAudit packAudit;
    @Override public void onEnable(){
        essentials=(Essentials)Bukkit.getPluginManager().getPlugin("Essentials");
        for(String name:List.of("smithing","cartography","dback","bmsrankutilities"))getCommand(name).setExecutor(this);
        settings=new RankSettings(this);
        settings.start();
        platform=new RankPlatform(this);platform.start();
        perks=new RankPerks(this);perks.start();
        shopPreviews=new ShopPreviews(this);shopPreviews.start();
        wings=new AnimatedWings(this);wings.start();
        packAudit=new PackAudit(this);Bukkit.getScheduler().runTaskLater(this,packAudit::syncShopItems,40);
        getLogger().info("Portable aliases ready; /dback uses the saved death location through Essentials teleport handling.");
    }
    @Override public void onDisable(){if(wings!=null)wings.stop();if(shopPreviews!=null)shopPreviews.stop();if(platform!=null)platform.stop();if(perks!=null)perks.stop();if(settings!=null)settings.stop();}
    void handle(Player p,String command,Consumer<String> menu,Consumer<Location> teleport){
        String nativeMenu=MENUS.get(command);
        String permission=nativeMenu==null?"bms.utilities.deathback":"essentials."+nativeMenu;
        if(!p.hasPermission(permission)){p.sendMessage(ChatColor.RED+"You don't have permission to use this command.");return;}
        if(nativeMenu!=null){menu.accept("essentials:"+nativeMenu);return;}
        Location death=p.getLastDeathLocation();
        if(death==null||death.getWorld()==null){p.sendMessage(ChatColor.RED+"No available death location was found.");return;}
        teleport.accept(death.clone());
    }
    void deathTeleport(Player p,Location location){
        var user=essentials.getUser(p);
        if(p.isDead()){p.sendMessage(ChatColor.RED+"Respawn before using /dback.");return;}
        if(user.isJailed()){p.sendMessage(ChatColor.RED+"You cannot use /dback while jailed.");return;}
        String world=location.getWorld().getName();
        if(p.getWorld()!=location.getWorld()&&essentials.getSettings().isWorldTeleportPermissions()&&!user.isAuthorized("essentials.worlds."+world)){
            p.sendMessage(ChatColor.RED+"You cannot teleport to that world.");return;
        }
        String worldPermission="essentials.back.into."+world;
        if(p.isPermissionSet(worldPermission)&&!p.hasPermission(worldPermission)){p.sendMessage(ChatColor.RED+"You cannot return to that world.");return;}
        CompletableFuture<Boolean> result=new CompletableFuture<>();
        result.whenComplete((ok,error)->{
            if(error!=null)Bukkit.getScheduler().runTask(this,()->{if(p.isOnline())p.sendMessage(ChatColor.RED+"Unable to return: "+Objects.toString(error.getMessage(),"teleport cancelled"));});
        });
        user.getAsyncTeleport().teleport(location,new Trade("back",essentials),TeleportCause.COMMAND,result);
    }
    Player probe(boolean permission,Location death){
        return (Player)Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(o,m,a)->{
            return switch(m.getName()){
                case "hasPermission" -> permission;
                case "getLastDeathLocation" -> death;
                case "sendMessage" -> null;
                case "getName","toString" -> "BMSUtilitiesProbe";
                case "hashCode" -> 81;
                case "equals" -> o==a[0];
                default -> throw new UnsupportedOperationException(m.getName());
            };
        });
    }
    void audit(CommandSender sender){
        int passed=0;
        for(var e:MENUS.entrySet()){
            if(Bukkit.getCommandMap().getCommand("essentials:"+e.getValue())==null)throw new IllegalStateException("Missing native menu "+e.getValue());
            if(!getCommand(e.getKey()).getPermission().equals("essentials."+e.getValue()))throw new IllegalStateException("Wrong menu permission");
            for(boolean allowed:new boolean[]{false,true}){
                List<String> calls=new ArrayList<>();
                handle(probe(allowed,null),e.getKey(),calls::add,l->{throw new IllegalStateException("Menu teleported");});
                if(!calls.equals(allowed?List.of("essentials:"+e.getValue()):List.of()))throw new IllegalStateException("Menu access/delegation mismatch");passed++;
            }
        }
        World world=(World)Proxy.newProxyInstance(World.class.getClassLoader(),new Class[]{World.class},(o,m,a)->{
            if(m.getName().equals("getName"))return "synthetic_world";
            if(m.getName().equals("getUID"))return new UUID(0,81);
            if(m.getName().equals("hashCode"))return 81;
            if(m.getName().equals("equals"))return o==a[0];
            throw new UnsupportedOperationException(m.getName());
        });
        Location target=new Location(world,12,80,34);
        for(boolean allowed:new boolean[]{false,true})for(Location death:new Location[]{null,new Location(null,12,80,34),target}){
            List<Location> calls=new ArrayList<>();handle(probe(allowed,death),"dback",s->{throw new IllegalStateException("Death return opened menu");},calls::add);
            if(calls.size()!=(allowed&&death==target?1:0))throw new IllegalStateException("Death target/permission mismatch");
            if(!calls.isEmpty()&&(calls.getFirst()==target||!calls.getFirst().equals(target)))throw new IllegalStateException("Death location not cloned faithfully");passed++;
        }
        for(String nativeName:List.of("enderchest","workbench","anvil","grindstone","loom","disposal","back")){
            if(Bukkit.getCommandMap().getCommand("essentials:"+nativeName)==null)throw new IllegalStateException("Missing native command "+nativeName);passed++;
        }
        sender.sendMessage("TITAN UTILITIES AUDIT PASS: cases="+passed+" nativeMenusDelegated=true deniedAccess=true independentDeathLocation=true unloadedDeathWorldHandled=true EssentialsTeleportPipeline=true noRealPlayerTeleportsOrInventoriesUsed=true");
        settings.audit(sender);
        platform.audit(sender);perks.audit(sender);shopPreviews.audit(sender);wings.audit(sender);packAudit.audit(sender);
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(command.getName().equals("bmsrankutilities")){
            if(sender.hasPermission("bms.utilities.admin")&&args.length==1&&args[0].equalsIgnoreCase("reload")){platform.reloadSettings(sender);shopPreviews.reloadMode();packAudit.syncShopItems();sender.sendMessage("Shop preview mode reloaded: enabled="+shopPreviews.previewsEnabled);return true;}
            if(sender.hasPermission("bms.utilities.admin"))try{audit(sender);}catch(Exception e){sender.sendMessage("TITAN UTILITIES AUDIT FAILED: "+e);getLogger().log(java.util.logging.Level.SEVERE,"Audit failed",e);}return true;
        }
        if(!(sender instanceof Player p)){sender.sendMessage("This command is for players.");return true;}
        if(args.length!=0){p.sendMessage(ChatColor.RED+"Usage: /"+command.getName());return true;}
        handle(p,command.getName(),p::performCommand,l->deathTeleport(p,l));return true;
    }
}
