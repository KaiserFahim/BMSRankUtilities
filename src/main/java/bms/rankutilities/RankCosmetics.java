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
    static final long PERIOD_SECONDS=30L*86400;
    record Selection(String cycle,int slot,String cosmetic,boolean ready,Instant next){}
    static int window(Instant start,Instant now){return (int)Math.max(0,java.time.Duration.between(start,now).getSeconds()/PERIOD_SECONDS);}
    static Instant nextWindow(Instant start,Instant now){return start.plusSeconds((window(start,now)+1L)*PERIOD_SECONDS);}
    final RankPlatform platform;final RankRewardCatalog rewardCatalog;
    record Cycles(String paid,String youtube,String paidExpiry,String youtubeExpiry){Cycles(String paid,String youtube){this(paid,youtube,null,null);}}
    final Map<UUID,Cycles> contexts=new ConcurrentHashMap<>();
    final List<EventSubscription<?>> subscriptions=new ArrayList<>();
    RankCosmetics(RankPlatform p){
        platform=p;rewardCatalog=new RankRewardCatalog(p);var api=LuckPermsProvider.get();
        // Native ItemsAdder icons may become available after this plugin enables.
        // Refresh once all plugins finish loading so restarts retain the complete shop catalog.
        Bukkit.getPluginManager().registerEvents(new org.bukkit.event.Listener(){
            @org.bukkit.event.EventHandler public void loaded(org.bukkit.event.server.ServerLoadEvent event){rewardCatalog.reload();}
        },p.plugin);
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
    void validate(){Mode.valueOf(platform.config.getString("rank-cosmetics.default-mode","RANK_LINKED").toUpperCase(Locale.ROOT));for(String rank:RankPlatform.RANKS)mode(rank);rewardCatalog.reload();}
    String expiry(Instant expiry){return expiry==null?"permanent":expiry.toString();}
    boolean unexpired(String value){return value.equals("permanent")||Instant.parse(value).isAfter(Instant.now());}
    String create(UUID player,String rank,Instant expiry){
        String cycle=UUID.randomUUID().toString(),path=cycleRoot(player,cycle);
        platform.data.set(path+".rank",rank);platform.data.set(path+".expiry",expiry(expiry));platform.data.set(path+".mode",mode(rank).name());
        platform.data.set(path+".started",Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString());platform.data.set(path+".allowance",platform.rank(rank).getInt("gifts"));platform.data.set(path+".spent",0);platform.dirty=true;return cycle;
    }
    void membership(Player player,String rank,Instant expiry,boolean continuing){
        UUID id=player.getUniqueId();String key=root(id)+".paid-cycle",cycle=platform.data.getString(key);
        if(!continuing||cycle==null||!platform.data.contains(cycleRoot(id,cycle)))cycle=create(id,rank,expiry);
        String path=cycleRoot(id,cycle);platform.data.set(key,cycle);platform.data.set(path+".rank",rank);platform.data.set(path+".expiry",expiry(expiry));platform.data.set(path+".mode",mode(rank).name());
        platform.data.set(path+".allowance",platform.rank(rank).getInt("gifts"));platform.dirty=true;platform.saveRequired();contexts.put(id,snapshot(id,cycle,platform.data.getString(root(id)+".youtube-cycle")));sync(player);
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
        migrateSelections(id);contexts.put(id,snapshot(id,paid,youtube));refreshAccess(player);
    }
    void migrateSelections(UUID id){
        var cycles=platform.data.getConfigurationSection(root(id)+".cycles");if(cycles==null)return;
        for(String cycle:cycles.getKeys(false)){
            String path=cycleRoot(id,cycle);if(!platform.data.contains(path+".started")){platform.data.set(path+".started",Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString());platform.dirty=true;}
            var grants=platform.data.getConfigurationSection(path+".grants");int slot=0;
            if(grants!=null)for(String cosmetic:grants.getKeys(false)){String grant=path+".grants."+cosmetic;if(!platform.data.contains(grant+".slot")){platform.data.set(grant+".slot",slot);platform.data.set(grant+".window",0);platform.dirty=true;}slot++;}
        }
    }
    Instant started(UUID id,String cycle){return Instant.parse(platform.data.getString(cycleRoot(id,cycle)+".started"));}
    List<Selection> selections(Player player){
        UUID id=player.getUniqueId();var cycles=platform.data.getConfigurationSection(root(id)+".cycles");List<Selection> choices=new ArrayList<>();if(cycles==null)return choices;
        Cycles active=contexts.get(id);if(active==null)return choices;Instant now=Instant.now();
        for(String cycle:cycles.getKeys(false)){
            if(!cycle.equals(active.paid())&&!cycle.equals(active.youtube()))continue;
            String path=cycleRoot(id,cycle);if(!unexpired(platform.data.getString(path+".expiry")))continue;
            var grants=platform.data.getConfigurationSection(path+".grants");if(grants==null)continue;Instant start=started(id,cycle);int current=window(start,now);
            for(String cosmetic:grants.getKeys(false)){
                String grant=path+".grants."+cosmetic;int slot=platform.data.getInt(grant+".slot");
                if(!"RANK_LINKED".equals(platform.data.getString(grant+".mode"))||slot>=platform.data.getInt(path+".allowance"))continue;
                choices.add(new Selection(cycle,slot,cosmetic,current>platform.data.getInt(grant+".window"),nextWindow(start,now)));
            }
        }
        return choices;
    }
    Selection selection(Player player,String cycle,int slot){return selections(player).stream().filter(x->x.cycle().equals(cycle)&&x.slot()==slot).findFirst().orElse(null);}
    String changeStatus(Selection choice){
        if(choice.ready())return "Available now";long seconds=Math.max(0,java.time.Duration.between(Instant.now(),choice.next()).getSeconds());
        return "Available in "+seconds/86400+"d "+seconds%86400/3600+"h "+seconds%3600/60+"m";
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
        for(String cycle:cycles.getKeys(false)){if(cycles.getStringList(cycle+".retired-permissions").stream().anyMatch(permission::equalsIgnoreCase))return true;var grants=cycles.getConfigurationSection(cycle+".grants");if(grants!=null)for(String grant:grants.getKeys(false))if(permission.equalsIgnoreCase(grants.getString(grant+".permission",""))&&"RANK_LINKED".equals(grants.getString(grant+".mode")))return true;}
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
        int slot=platform.data.getInt(path+".spent");platform.data.set(path+".spent",slot+1);platform.data.set(path+".grants."+cosmetic+".permission",permission);platform.data.set(path+".grants."+cosmetic+".mode",mode.name());platform.data.set(path+".grants."+cosmetic+".slot",slot);platform.data.set(path+".grants."+cosmetic+".window",window(started(player.getUniqueId(),cycle),Instant.now()));
        platform.dirty=true;platform.saveRequired();return permissionNode(permission,mode,cycle,rank);
    }
    PermissionNode replace(Player player,User user,Selection choice,String cosmetic,String permission){
        Selection current=selection(player,choice.cycle(),choice.slot());if(current==null||!current.ready())throw new IllegalStateException(current==null?"This rank selection is no longer active":changeStatus(current));
        String path=cycleRoot(player.getUniqueId(),choice.cycle()),old=path+".grants."+current.cosmetic(),oldPermission=platform.data.getString(old+".permission");
        for(Node node:new ArrayList<>(user.getNodes()))if(rankIssued(node,oldPermission,choice.cycle()))user.data().remove(node);
        List<String> retired=new ArrayList<>(platform.data.getStringList(path+".retired-permissions"));if(!retired.contains(oldPermission))retired.add(oldPermission);platform.data.set(path+".retired-permissions",retired);platform.data.set(old,null);
        String grant=path+".grants."+cosmetic;Mode mode=Mode.valueOf(platform.data.getString(path+".mode"));String rank=platform.data.getString(path+".rank");
        platform.data.set(grant+".permission",permission);platform.data.set(grant+".mode",mode.name());platform.data.set(grant+".slot",choice.slot());platform.data.set(grant+".window",window(started(player.getUniqueId(),choice.cycle()),Instant.now()));
        platform.dirty=true;platform.saveRequired();return permissionNode(permission,mode,choice.cycle(),rank);
    }
    static boolean rankIssued(Node node,String permission,String cycle){return node instanceof PermissionNode&&node.getValue()&&node.getKey().equalsIgnoreCase(permission)&&node.getContexts().getValues(CONTEXT).stream().anyMatch(value->value.startsWith(cycle+"_"));}
    static PermissionNode permissionNode(String permission,Mode mode,String cycle,String rank){var builder=PermissionNode.builder(permission).value(true);if(mode==Mode.RANK_LINKED)builder.withContext(CONTEXT,context(cycle,rank));return builder.build();}
    List<String> filteredCatalog(){return rewardCatalog.eligible();}
    List<String> allCatalog(){return rewardCatalog.all();}
    boolean canSelect(String id){return rewardCatalog.canSelect(id);}
    void decorateCatalog(RankPlatform.Menu menu){rewardCatalog.decorate(menu);}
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
        if(!rankIssued(linked,"test.cosmetic",cycle)||rankIssued(permanent,"test.cosmetic",cycle)||rankIssued(linked,"other.cosmetic",cycle)||rankIssued(linked,"test.cosmetic","other-cycle"))throw new IllegalStateException("Replacement revoked unrelated or permanent access");checks+=4;
        for(int period=0;period<4;period++){Instant boundary=now.plusSeconds(period*PERIOD_SECONDS);if(window(now,boundary)!=period||!nextWindow(now,boundary).equals(now.plusSeconds((period+1L)*PERIOD_SECONDS)))throw new IllegalStateException("Monthly cosmetic change boundary");checks++;}
        if(window(now,now.plusSeconds(PERIOD_SECONDS-1))!=0)throw new IllegalStateException("Cosmetic change unlocked early");checks++;
        UUID id=UUID.randomUUID();Player fake=(Player)java.lang.reflect.Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(o,m,a)->{if(m.getName().equals("getUniqueId"))return id;throw new UnsupportedOperationException(m.getName());});
        try{
            String path=cycleRoot(id,cycle);platform.data.set(path+".started",now.toString());platform.data.set(path+".rank","abyss");platform.data.set(path+".expiry",future.toString());platform.data.set(path+".mode","RANK_LINKED");platform.data.set(path+".allowance",1);platform.data.set(path+".spent",0);contexts.put(id,new Cycles(cycle,null));
            if(available(fake)!=1||!cycle.equals(availableCycle(fake)))throw new IllegalStateException("Rank cosmetic allowance");checks++;
            PermissionNode issued=grant(fake,"test_cosmetic","test.cosmetic",cycle);if(available(fake)!=0||!issued.getContexts().contains(CONTEXT,context(cycle,"abyss")))throw new IllegalStateException("Rank cosmetic selection provenance");checks++;
            if(selections(fake).size()!=1||selections(fake).getFirst().ready())throw new IllegalStateException("Initial selection change cooldown");checks++;
            platform.data.set(path+".started",now.minusSeconds(PERIOD_SECONDS+5).toString());if(!selections(fake).getFirst().ready())throw new IllegalStateException("Next monthly change unavailable");checks++;
            platform.data.set(path+".grants.test_cosmetic.window",1);if(selections(fake).getFirst().ready())throw new IllegalStateException("Same-period cosmetic change allowed twice");checks++;
            platform.data.set(path+".expiry",future.plusSeconds(30*86400L).toString());if(available(fake)!=0||platform.data.getInt(path+".spent")!=1)throw new IllegalStateException("Renewal duplicated cosmetic choices");checks++;
            platform.data.set(path+".allowance",3);platform.data.set(path+".rank","celestial");if(available(fake)!=2)throw new IllegalStateException("Upgrade allowance difference");checks++;
            contexts.put(id,new Cycles(null,null));if(available(fake)!=0||availableCycle(fake)!=null)throw new IllegalStateException("Removed rank retained choices");checks++;
            contexts.put(id,new Cycles(cycle,null));platform.data.set(path+".expiry",now.minusSeconds(1).toString());if(available(fake)!=0)throw new IllegalStateException("Expired rank retained choices");checks++;
            platform.data.set(path+".mode","PERMANENT");contexts.put(id,new Cycles(null,null));if(available(fake)!=2||!cycle.equals(availableCycle(fake)))throw new IllegalStateException("Permanent mode lost unused choices");checks++;
            if(!recordedLinkedPermission(id,"test.cosmetic"))throw new IllegalStateException("Rank-issued cosmetic provenance lost");checks++;
            if(recordedLinkedPermission(id,"unrelated.purchased.cosmetic"))throw new IllegalStateException("Separate purchase marked as rank reward");checks++;
        }finally{platform.data.set(platform.root(id),null);contexts.remove(id);platform.dirty=true;platform.saveRequired();}
        Instant oldEnd=now.minusSeconds(1),extendedEnd=now.plusSeconds(PERIOD_SECONDS);
        if(live(oldEnd.toString(),now)||!live(extendedEnd.toString(),now)||!qualifies("abyss",List.of(InheritanceNode.builder("eternal").expiry(extendedEnd).build()),now))throw new IllegalStateException("Expiry / renewed access / upgrade continuity");checks+=3;
        return checks+rewardCatalog.audit();
    }
    void close(){for(var subscription:subscriptions)subscription.close();LuckPermsProvider.get().getContextManager().unregisterCalculator(this);contexts.clear();}
}
