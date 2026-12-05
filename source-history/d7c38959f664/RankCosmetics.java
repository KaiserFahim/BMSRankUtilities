package bms.rankutilities;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.context.*;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.InheritanceNode;
import net.luckperms.api.node.types.PermissionNode;
import net.luckperms.api.event.node.NodeAddEvent;
import net.luckperms.api.event.node.NodeRemoveEvent;
import net.luckperms.api.event.EventSubscription;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;

/** Keeps rank-issued permissions separate from ordinary permanent shop purchases. */
final class RankCosmetics implements ContextCalculator<Player> {
    static final String CONTEXT="bms-rank-cosmetic";
    enum Mode { RANK_LINKED, PERMANENT }
    final RankPlatform platform;
    record Cycles(String paid,String youtube,String paidExpiry,String youtubeExpiry){Cycles(String paid,String youtube){this(paid,youtube,null,null);}}
    final Map<UUID,Cycles> contexts=new ConcurrentHashMap<>();
    final List<EventSubscription<?>> subscriptions=new ArrayList<>();
    RankCosmetics(RankPlatform p){
        platform=p;var api=LuckPermsProvider.get();
        var players=p.data.getConfigurationSection("players");if(players!=null)for(String key:players.getKeys(false))try{UUID id=UUID.fromString(key);String paid=p.data.getString(root(id)+".paid-cycle"),youtube=p.data.getString(root(id)+".youtube-cycle");contexts.put(id,snapshot(id,paid,youtube));}catch(IllegalArgumentException ignored){}
        api.getContextManager().registerCalculator(this);
        subscriptions.add(api.getEventBus().subscribe(p.plugin,NodeAddEvent.class,e->{if(e.getTarget() instanceof User u)changed(u.getUniqueId());}));
        subscriptions.add(api.getEventBus().subscribe(p.plugin,NodeRemoveEvent.class,e->{if(e.getTarget() instanceof User u)changed(u.getUniqueId());}));
    }
    void changed(UUID id){if(platform.plugin.isEnabled())Bukkit.getScheduler().runTask(platform.plugin,()->{Player p=Bukkit.getPlayer(id);if(p!=null)sync(p);});}
    String root(UUID id){return platform.root(id)+".rank-cosmetics";}
    String cycleRoot(UUID id,String cycle){return root(id)+".cycles."+cycle;}
    static boolean qualifies(String required,Collection<? extends Node> nodes,Instant now){
        int minimum=RankPlatform.RANKS.indexOf(required);
        for(Node node:nodes)if(node instanceof InheritanceNode group&&group.getValue()&&group.getContexts().isEmpty()&&(!group.hasExpiry()||group.getExpiry().isAfter(now))){
            String rank=group.getGroupName();int index=RankPlatform.RANKS.indexOf(rank);
            if(minimum>=0&&minimum<3&&index>=minimum&&index<3)return true;
            if(required.equals("youtuber")&&rank.equals(required))return true;
        }
        return false;
    }
    static String context(String cycle,String rank){return cycle+"_"+rank;}
    static boolean live(String expiry,Instant now){return expiry!=null&&(expiry.equals("permanent")||Instant.parse(expiry).isAfter(now));}
    Cycles snapshot(UUID id,String paid,String youtube){return new Cycles(paid,youtube,paid==null?null:platform.data.getString(cycleRoot(id,paid)+".expiry"),youtube==null?null:platform.data.getString(cycleRoot(id,youtube)+".expiry"));}
    @Override public void calculate(Player player,ContextConsumer consumer){
        Cycles cycles=contexts.get(player.getUniqueId());if(cycles==null)return;
        User user=LuckPermsProvider.get().getUserManager().getUser(player.getUniqueId());if(user==null)return;
        Instant now=Instant.now();var nodes=user.getNodes();
        if(cycles.paid()!=null&&live(cycles.paidExpiry(),now))for(String rank:RankPlatform.RANKS.subList(0,3))if(qualifies(rank,nodes,now))consumer.accept(CONTEXT,context(cycles.paid(),rank));
        if(cycles.youtube()!=null&&live(cycles.youtubeExpiry(),now)&&qualifies("youtuber",nodes,now))consumer.accept(CONTEXT,context(cycles.youtube(),"youtuber"));
    }
    Mode mode(String rank){
        String fallback=platform.config.getString("rank-cosmetics.default-mode","RANK_LINKED");
        String configured=platform.rank(rank).getString("cosmetic-rewards-mode","INHERIT");
        return Mode.valueOf((configured.equalsIgnoreCase("INHERIT")?fallback:configured).toUpperCase(Locale.ROOT));
    }
    void validate(){Mode.valueOf(platform.config.getString("rank-cosmetics.default-mode","RANK_LINKED").toUpperCase(Locale.ROOT));for(String rank:RankPlatform.RANKS)mode(rank);}
    String expiry(Instant expiry){return expiry==null?"permanent":expiry.toString();}
    boolean unexpired(String value){return value.equals("permanent")||Instant.parse(value).isAfter(Instant.now());}
    String create(UUID player,String rank,Instant expiry){
        String cycle=UUID.randomUUID().toString(),path=cycleRoot(player,cycle);
        platform.data.set(path+".rank",rank);platform.data.set(path+".expiry",expiry(expiry));platform.data.set(path+".mode",mode(rank).name());
        platform.data.set(path+".allowance",platform.rank(rank).getInt("gifts"));platform.data.set(path+".spent",0);platform.dirty=true;return cycle;
    }
    void membership(Player player,String rank,Instant expiry,boolean continuing){
        UUID id=player.getUniqueId();String key=root(id)+".paid-cycle",cycle=platform.data.getString(key);
        if(!continuing||cycle==null||!platform.data.contains(cycleRoot(id,cycle)))cycle=create(id,rank,expiry);
        String path=cycleRoot(id,cycle);platform.data.set(key,cycle);platform.data.set(path+".rank",rank);platform.data.set(path+".expiry",expiry(expiry));platform.data.set(path+".mode",mode(rank).name());
        platform.data.set(path+".allowance",platform.rank(rank).getInt("gifts"));platform.dirty=true;platform.saveRequired();sync(player);
    }
    void sync(Player player){
        if(platform.pending(player.getUniqueId())){refreshAccess(player);return;}
        UUID id=player.getUniqueId();User user=LuckPermsProvider.get().getUserManager().getUser(id);if(user==null)return;
        String root=root(id);
        if(!platform.data.getBoolean(root+".legacy-imported")){
            int credits=platform.data.getInt(platform.root(id)+".credits");
            if(credits>0){String legacy=cycleRoot(id,UUID.randomUUID().toString());platform.data.set(legacy+".rank","legacy");platform.data.set(legacy+".expiry","permanent");platform.data.set(legacy+".mode","PERMANENT");platform.data.set(legacy+".allowance",credits);platform.data.set(legacy+".spent",0);}
            platform.data.set(platform.root(id)+".credits",0);platform.data.set(root+".legacy-imported",true);platform.dirty=true;
        }
        var active=platform.activeRank(player);String paid=platform.data.getString(root+".paid-cycle");
        if(active!=null){
            String path=paid==null?"":cycleRoot(id,paid);
            boolean same=paid!=null&&platform.data.contains(path)&&unexpired(platform.data.getString(path+".expiry","1970-01-01T00:00:00Z"));
            if(!same){paid=create(id,active.id(),active.expiry());platform.data.set(root+".paid-cycle",paid);path=cycleRoot(id,paid);}
            update(path+".rank",active.id());update(path+".expiry",expiry(active.expiry()));update(path+".mode",mode(active.id()).name());update(path+".allowance",platform.rank(active.id()).getInt("gifts"));
        }else paid=null;
        String youtube=null;
        for(Node node:user.getNodes())if(node instanceof InheritanceNode group&&group.getValue()&&group.getGroupName().equals("youtuber")&&group.getContexts().isEmpty()&&!group.hasExpired()){
            youtube=platform.data.getString(root+".youtube-cycle");String path=youtube==null?"":cycleRoot(id,youtube);
            if(youtube==null||!platform.data.contains(path)||!unexpired(platform.data.getString(path+".expiry","1970-01-01T00:00:00Z"))){youtube=create(id,"youtuber",group.hasExpiry()?group.getExpiry():null);platform.data.set(root+".youtube-cycle",youtube);platform.dirty=true;path=cycleRoot(id,youtube);}
            update(path+".expiry",expiry(group.hasExpiry()?group.getExpiry():null));update(path+".mode",mode("youtuber").name());break;
        }
        contexts.put(id,snapshot(id,paid,youtube));refreshAccess(player);
    }
    void refreshAccess(Player player){
        UUID id=player.getUniqueId();LuckPermsProvider.get().getContextManager().signalContextUpdate(player);
        // Only remove a visual when a recorded rank reward no longer has ANY access.
        // A separate permanent purchase of the same cosmetic remains valid.
        var cosmeticUser=HMCCosmeticsAPI.getUser(id);
        if(cosmeticUser!=null)for(var cosmetic:new ArrayList<>(cosmeticUser.getCosmetics()))if(recordedLinkedPermission(id,cosmetic.getPermission())&&!player.hasPermission(cosmetic.getPermission()))cosmeticUser.removeCosmeticSlot(cosmetic.getSlot());
    }
    void update(String path,Object value){if(!Objects.equals(platform.data.get(path),value)){platform.data.set(path,value);platform.dirty=true;}}
    boolean recordedLinkedPermission(UUID player,String permission){
        if(permission==null)return false;
        var cycles=platform.data.getConfigurationSection(root(player)+".cycles");if(cycles==null)return false;
        for(String cycle:cycles.getKeys(false)){var grants=cycles.getConfigurationSection(cycle+".grants");if(grants!=null)for(String grant:grants.getKeys(false))if(permission.equalsIgnoreCase(grants.getString(grant+".permission",""))&&"RANK_LINKED".equals(grants.getString(grant+".mode")))return true;}
        return false;
    }
    String availableCycle(Player player){
        UUID id=player.getUniqueId();var cycles=platform.data.getConfigurationSection(root(id)+".cycles");if(cycles==null)return null;
        Cycles active=contexts.get(id);
        // Spend expiring choices first; permanent legacy choices remain available afterwards.
        for(boolean linked:new boolean[]{true,false})for(String cycle:cycles.getKeys(false)){
            var c=cycles.getConfigurationSection(cycle);boolean isLinked=c.getString("mode").equals("RANK_LINKED");if(isLinked!=linked||c.getInt("spent")>=c.getInt("allowance"))continue;
            if(!linked)return cycle;
            if(active!=null&&(cycle.equals(active.paid())||cycle.equals(active.youtube()))&&unexpired(c.getString("expiry")))return cycle;
        }
        return null;
    }
    int available(Player player){
        UUID id=player.getUniqueId();var cycles=platform.data.getConfigurationSection(root(id)+".cycles");if(cycles==null)return 0;Cycles active=contexts.get(id);int count=0;
        for(String cycle:cycles.getKeys(false)){var c=cycles.getConfigurationSection(cycle);boolean linked=c.getString("mode").equals("RANK_LINKED");if(!linked||(active!=null&&(cycle.equals(active.paid())||cycle.equals(active.youtube()))&&unexpired(c.getString("expiry"))))count+=Math.max(0,c.getInt("allowance")-c.getInt("spent"));}
        return count;
    }
    PermissionNode grant(Player player,String cosmetic,String permission,String cycle){
        String path=cycleRoot(player.getUniqueId(),cycle);String rank=platform.data.getString(path+".rank");Mode mode=Mode.valueOf(platform.data.getString(path+".mode"));
        platform.data.set(path+".spent",platform.data.getInt(path+".spent")+1);platform.data.set(path+".grants."+cosmetic+".permission",permission);platform.data.set(path+".grants."+cosmetic+".mode",mode.name());
        platform.dirty=true;platform.saveRequired();return permissionNode(permission,mode,cycle,rank);
    }
    static PermissionNode permissionNode(String permission,Mode mode,String cycle,String rank){var builder=PermissionNode.builder(permission).value(true);if(mode==Mode.RANK_LINKED)builder.withContext(CONTEXT,context(cycle,rank));return builder.build();}
    int audit(){
        int checks=0;Instant now=Instant.now(),future=now.plusSeconds(3600);var abyss=InheritanceNode.builder("abyss").expiry(future).build();var celestial=InheritanceNode.builder("celestial").expiry(future).build();var eternal=InheritanceNode.builder("eternal").expiry(future).build();
        for(String required:RankPlatform.RANKS.subList(0,3))for(var group:List.of(abyss,celestial,eternal)){
            if(qualifies(required,List.of(group),now)!=(RankPlatform.RANKS.indexOf(group.getGroupName())>=RankPlatform.RANKS.indexOf(required)))throw new IllegalStateException("Rank cosmetic tier qualification");checks++;
        }
        if(qualifies("abyss",List.of(),now)||qualifies("abyss",List.of(InheritanceNode.builder("abyss").expiry(now.minusSeconds(1)).build()),now)||qualifies("abyss",List.of(InheritanceNode.builder("abyss").withContext("server","elsewhere").build()),now))throw new IllegalStateException("Expired / removed / contextual rank still qualifies");checks+=3;
        if(qualifies("youtuber",List.of(eternal),now)||!qualifies("youtuber",List.of(InheritanceNode.builder("youtuber").build()),now)||qualifies("abyss",List.of(InheritanceNode.builder("youtuber").build()),now))throw new IllegalStateException("Special rank cosmetic isolation");checks+=3;
        if(live(now.minusSeconds(1).toString(),now)||!live(future.toString(),now)||!live("permanent",now))throw new IllegalStateException("Cosmetic cycle expiry boundary");checks+=3;
        String cycle=UUID.randomUUID().toString();PermissionNode linked=permissionNode("test.cosmetic",Mode.RANK_LINKED,cycle,"abyss"),permanent=permissionNode("test.cosmetic",Mode.PERMANENT,cycle,"abyss");
        if(linked.getContexts().isEmpty()||!linked.getContexts().contains(CONTEXT,context(cycle,"abyss"))||!permanent.getContexts().isEmpty())throw new IllegalStateException("Permanent purchase and linked reward were mixed");checks+=3;
        UUID id=UUID.randomUUID();Player fake=(Player)java.lang.reflect.Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(o,m,a)->{if(m.getName().equals("getUniqueId"))return id;throw new UnsupportedOperationException(m.getName());});
        try{
            String path=cycleRoot(id,cycle);platform.data.set(path+".rank","abyss");platform.data.set(path+".expiry",future.toString());platform.data.set(path+".mode","RANK_LINKED");platform.data.set(path+".allowance",1);platform.data.set(path+".spent",0);contexts.put(id,new Cycles(cycle,null));
            if(available(fake)!=1||!cycle.equals(availableCycle(fake)))throw new IllegalStateException("Rank cosmetic allowance");checks++;
            PermissionNode issued=grant(fake,"test_cosmetic","test.cosmetic",cycle);if(available(fake)!=0||!issued.getContexts().contains(CONTEXT,context(cycle,"abyss")))throw new IllegalStateException("Rank cosmetic selection provenance");checks++;
            platform.data.set(path+".expiry",future.plusSeconds(30*86400L).toString());if(available(fake)!=0||platform.data.getInt(path+".spent")!=1)throw new IllegalStateException("Renewal duplicated cosmetic choices");checks++;
            platform.data.set(path+".allowance",3);platform.data.set(path+".rank","celestial");if(available(fake)!=2)throw new IllegalStateException("Upgrade allowance difference");checks++;
            contexts.put(id,new Cycles(null,null));if(available(fake)!=0||availableCycle(fake)!=null)throw new IllegalStateException("Removed rank retained choices");checks++;
            contexts.put(id,new Cycles(cycle,null));platform.data.set(path+".expiry",now.minusSeconds(1).toString());if(available(fake)!=0)throw new IllegalStateException("Expired rank retained choices");checks++;
            platform.data.set(path+".mode","PERMANENT");contexts.put(id,new Cycles(null,null));if(available(fake)!=2||!cycle.equals(availableCycle(fake)))throw new IllegalStateException("Permanent mode lost unused choices");checks++;
            if(!recordedLinkedPermission(id,"test.cosmetic"))throw new IllegalStateException("Rank-issued cosmetic provenance lost");checks++;
            if(recordedLinkedPermission(id,"unrelated.purchased.cosmetic"))throw new IllegalStateException("Separate purchase marked as rank reward");checks++;
        }finally{platform.data.set(platform.root(id),null);contexts.remove(id);platform.dirty=true;platform.saveRequired();}
        return checks;
    }
    void close(){for(var subscription:subscriptions)subscription.close();LuckPermsProvider.get().getContextManager().unregisterCalculator(this);contexts.clear();}
}
