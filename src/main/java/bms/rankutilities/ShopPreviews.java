package bms.rankutilities;

import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import com.hibiscusmc.hmccosmetics.cosmetic.Cosmetic;
import com.hibiscusmc.hmccosmetics.config.WardrobeSettings;
import com.hibiscusmc.hmccosmetics.config.section.Wardrobe;
import com.hibiscusmc.hmccosmetics.config.section.WardrobeLocation;
import com.hibiscusmc.hmccosmetics.user.CosmeticUser;
import fr.nocsy.mcpets.api.MCPetsAPI;
import fr.nocsy.mcpets.data.Pet;
import io.lumine.mythic.bukkit.MythicBukkit;
import io.lumine.mythic.core.mobs.ActiveMob;
import com.ticxo.modelengine.api.ModelEngineAPI;
import com.ticxo.modelengine.api.model.ModeledEntity;
import com.ticxo.modelengine.api.model.ActiveModel;
import java.util.regex.*;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;

/** Temporary presentation objects only: no permissions, wallet, pet ownership or cosmetic database writes. */
final class ShopPreviews implements Listener,CommandExecutor {
    static final String WORLD="bms_shop_previews";
    final JavaPlugin plugin;final YamlConfiguration catalog,recovery;final File recoveryFile;
    final Map<UUID,Session> sessions=new HashMap<>();final Map<UUID,Long> clicks=new HashMap<>(),combat=new HashMap<>();
    final NamespacedKey previewTag;final Field transition;World world;boolean internal;Session spawning;
    boolean previewsEnabled;
    final Set<String> builtRooms=new HashSet<>();
    final Map<String,List<ModelSpec>> petModels=new HashMap<>();boolean auditingPets;PetRender auditRender;org.bukkit.scheduler.BukkitTask auditTask;
    record ModelSpec(String id,double scale){}
    record PetRender(ArmorStand base,ModeledEntity model,List<ModelSpec> specs){}
    record Entry(String ref,String kind,String id,String permission,String name){}
    static final class DisplayUser extends CosmeticUser {
        DisplayUser(UUID id){super(id);}
        @Override public boolean canEquipCosmetic(Cosmetic c,boolean ignored){return true;}
        @Override protected boolean canApplyCosmetic(Cosmetic c){return true;}
    }
    static final class Session {
        final Player player;final Location origin;final GameMode mode;final boolean invisible,allowFlight,flying;
        final Set<UUID> entities=new HashSet<>();final Entry entry;final Location stage;
        DisplayUser display;CosmeticUser original;boolean alreadyHidden;ActiveMob mob;PetRender petRender;int seconds=20;
        Session(Player p,Entry e,Location stage){player=p;entry=e;this.stage=stage;origin=p.getLocation().clone();mode=p.getGameMode();invisible=p.isInvisible();allowFlight=p.getAllowFlight();flying=p.isFlying();}
    }
    ShopPreviews(JavaPlugin plugin){
        this.plugin=plugin;catalog=YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(),"shop-preview-catalog.yml"));
        recoveryFile=new File(plugin.getDataFolder(),"preview-recovery.yml");recovery=YamlConfiguration.loadConfiguration(recoveryFile);
        previewTag=new NamespacedKey(plugin,"temporary_shop_preview");
        try{transition=WardrobeSettings.class.getDeclaredField("enabledTransition");transition.setAccessible(true);}catch(Exception e){throw new IllegalStateException("HMC wardrobe adapter unavailable",e);}
    }
    static String route(boolean enabled,String action){return action.equals("right")?(enabled?"preview":"equip"):action.equals("owned")?(enabled?"equip":"owned-message"):action.equals("preview")&&!enabled?"disabled":action;}
    void reloadMode(){
        var settings=YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(),"platform.yml"));
        previewsEnabled=settings.getBoolean("shop-previews.enabled",false);
        if(!previewsEnabled)for(Session session:new ArrayList<>(sessions.values()))finish(session.player);
        File shops=new File(plugin.getDataFolder().getParentFile(),"PixelProfiler/shops");int changed=0;
        try(var paths=java.nio.file.Files.walk(shops.toPath())){
            for(var path:paths.filter(p->p.toString().endsWith(".yml")).toList()){
                String original=java.nio.file.Files.readString(path);if(!original.contains("bmsshop "))continue;
                // Stable handlers read the switch at click time; native purchase requirements stay intact.
                String text=original.replace("[player] bmsshop equip ","[player] bmsshop owned ").replace("[player] bmsshop preview ","[player] bmsshop right ");
                if(previewsEnabled)text=text.replace("or right-click it in the shop.","or left-click it in the shop.").replace("Left-click: purchase (owned: use right-click)","Left-click: buy / equip if owned").replace("Right-click: equip / summon owned","Right-click: temporary preview");
                else text=text.replace("or left-click it in the shop.","or right-click it in the shop.").replace("Left-click: buy / equip owned","Left-click: purchase (owned: use right-click)").replace("Left-click: buy / equip if owned","Left-click: purchase (owned: use right-click)").replace("Right-click: preview without unlocking","Right-click: equip / summon owned").replace("Right-click: temporary preview","Right-click: equip / summon owned");
                if(text.equals(original))continue;
                var backup=plugin.getDataFolder().toPath().resolve("preview-mode-backups").resolve(Long.toString(System.currentTimeMillis())).resolve(shops.toPath().relativize(path));
                java.nio.file.Files.createDirectories(backup.getParent());java.nio.file.Files.copy(path,backup);
                java.nio.file.Files.writeString(path,text);changed++;
            }
            if(changed>0){var pixel=Bukkit.getPluginManager().getPlugin("PixelProfiler");Field field=pixel.getClass().getDeclaredField("shopManager");field.setAccessible(true);((org.illustro.pixelprofile.shop.ShopManager)field.get(pixel)).load();}
        }catch(Exception error){throw new IllegalStateException("Could not apply preview click mode",error);}
        plugin.getLogger().info("Shop previews enabled="+previewsEnabled+"; updated shop files="+changed);
    }
    void start(){
        reloadMode();
        plugin.getCommand("bmsshop").setExecutor(this);Bukkit.getPluginManager().registerEvents(this,plugin);
        // Generate no terrain, structures, mobs or resources in the presentation-only world.
        world=Bukkit.createWorld(new WorldCreator(WORLD).generator(new ChunkGenerator(){
            @Override public boolean shouldGenerateNoise(){return false;}
            @Override public boolean shouldGenerateSurface(){return false;}
            @Override public boolean shouldGenerateBedrock(){return false;}
            @Override public boolean shouldGenerateCaves(){return false;}
            @Override public boolean shouldGenerateDecorations(){return false;}
            @Override public boolean shouldGenerateMobs(){return false;}
            @Override public boolean shouldGenerateStructures(){return false;}
        }).generateStructures(false));
        if(world==null)throw new IllegalStateException("Could not create preview room");
        world.setAutoSave(false);world.setTime(6000);world.setStorm(false);
        for(Entity entity:world.getEntities())if(marked(entity))entity.remove();
        buildRoom(new Location(world,0.5,81,0.5));builtRooms.add("0:0");
        for(Player p:Bukkit.getOnlinePlayers())restoreAfterRestart(p);
        Bukkit.getScheduler().runTaskTimer(plugin,()->{
            for(Session s:new ArrayList<>(sessions.values())){
                if(!s.player.isOnline()||s.player.isDead()||s.player.getWorld()!=world||--s.seconds<=0){finish(s.player);continue;}
                s.player.sendActionBar(Component.text("Preview only · "+s.seconds+"s · /bmsshop stop"));
                if(s.mob!=null){s.mob.resetTarget();Entity e=s.mob.getEntity().getBukkitEntity();if(e instanceof Mob m)m.setTarget(null);}
            }
        },20,20);
        plugin.getLogger().info("Shop previews ready: raised quartz platform, lit teal gallery backdrop, temporary cosmetic mannequins and pet models; no preview ownership grants.");
    }
    Entry entry(String ref){var c=catalog.getConfigurationSection("items."+ref);return c==null?null:new Entry(ref,c.getString("kind"),c.getString("id"),c.getString("permission"),c.getString("name"));}
    Pet pet(Entry e){
        Pet found=MCPetsAPI.getObjectPet(e.id());if(found!=null&&e.permission().equalsIgnoreCase(found.getPermission()))return found;
        return MCPetsAPI.getObjectPets().stream().filter(p->e.permission().equalsIgnoreCase(p.getPermission())).findFirst().orElse(null);
    }
    List<ModelSpec> models(Pet pet){
        return petModels.computeIfAbsent(pet.getMythicMobName(),id->{
            LinkedHashMap<String,ModelSpec> found=new LinkedHashMap<>();collectMobModels(id,new HashSet<>(),found);
            if(found.isEmpty())throw new IllegalStateException("No explicit preview model resolved for "+id);
            for(ModelSpec spec:found.values())if(ModelEngineAPI.getBlueprint(spec.id())==null)throw new IllegalStateException("Missing ModelEngine blueprint "+spec.id()+" for "+id);
            return List.copyOf(found.values());
        });
    }
    void collectMobModels(String id,Set<String> seen,Map<String,ModelSpec> found){
        if(!seen.add("mob:"+id))return;
        var mob=MythicBukkit.inst().getMobManager().getMythicMob(id).orElseThrow(()->new IllegalStateException("Missing pet mob "+id));
        var config=mob.getConfig();List<String> parents=new ArrayList<>(config.getStringList("Template"));
        if(parents.isEmpty()){String parent=config.getString("Template","");if(!parent.isBlank())parents.addAll(Arrays.asList(parent.split(",")));}
        for(String parent:parents)if(!parent.isBlank())collectMobModels(parent.trim(),seen,found);
        for(String line:config.getStringList("Skills"))if(line.toLowerCase(Locale.ROOT).contains("~onspawn")||line.toLowerCase(Locale.ROOT).contains("~onload"))collectModelLine(line,seen,found);
    }
    void collectModelLine(String line,Set<String> seen,Map<String,ModelSpec> found){
        Matcher model=Pattern.compile("(?i)(?:^|[\\s:])(?:model|meg:model)\\s*\\{([^}]+)}").matcher(line);
        while(model.find()){
            Map<String,String> args=new HashMap<>();for(String arg:model.group(1).split(";")){String[] pair=arg.split("=",2);if(pair.length==2)args.put(pair[0].trim().toLowerCase(Locale.ROOT),pair[1].trim().replace("\"","").replace("'",""));}
            String id=args.getOrDefault("mid",args.getOrDefault("modelid",args.get("m")));
            if(id==null||!id.matches("[A-Za-z0-9_./-]+"))throw new IllegalStateException("Dynamic model ID is not previewable: "+line);
            double scale=Double.parseDouble(args.getOrDefault("scale",args.getOrDefault("s","1")));
            if(!Double.isFinite(scale)||scale<=0)throw new IllegalStateException("Invalid model scale: "+line);
            found.put(id,new ModelSpec(id,scale));
        }
        Matcher skill=Pattern.compile("(?i)(?:^|\\s)(?:skill|metaskill)\\s*\\{[^}]*?(?:s|skill)=([^;}]+)").matcher(line);
        while(skill.find()){
            String name=skill.group(1).trim();if(!seen.add("skill:"+name))continue;
            var meta=MythicBukkit.inst().getSkillManager().getSkill(name);
            if(meta.isPresent())for(String nested:meta.get().getConfig().getStringList("Skills"))collectModelLine(nested,seen,found);
        }
    }
    PetRender renderPet(Pet template,Location location,Session session){
        List<ModelSpec> specs=models(template); // Resolve before spawning: never display an underlying wolf as a fallback.
        ArmorStand base=world.spawn(location,ArmorStand.class,a->{a.setMarker(true);a.setGravity(false);a.setInvulnerable(true);a.setSilent(true);a.setPersistent(false);});
        ModeledEntity modeled=null;
        try{
            if(session!=null)mark(base,session);else base.getPersistentDataContainer().set(previewTag,PersistentDataType.STRING,"audit");
            modeled=ModelEngineAPI.createModeledEntity(base);modeled.setBaseEntityVisible(false);
            for(ModelSpec spec:specs){
                ActiveModel active=ModelEngineAPI.createActiveModel(spec.id());active.setScale(spec.scale());active.setCanHurt(false);active.setBlockLight(15);active.setSkyLight(15);
                modeled.addModel(active,true);
                var animations=active.getBlueprint().getAnimations();String idle=animations.containsKey("idle")?"idle":animations.containsKey("idle_fly")?"idle_fly":animations.keySet().stream().filter(x->x.startsWith("idle")).findFirst().orElse(null);
                if(idle!=null)active.getAnimationHandler().playAnimation(idle,0,0,1,true);
            }
            return new PetRender(base,modeled,specs);
        }catch(Exception error){if(modeled!=null)modeled.destroy();ModelEngineAPI.removeModeledEntity(base);base.remove();throw error;}
    }
    void removeRender(PetRender render){
        if(render==null)return;
        cleanup(render.model()::destroy);ModelEngineAPI.removeModeledEntity(render.base());render.base().remove();
    }
    boolean owned(Player p,Entry e){return p.hasPermission(e.permission());}
    void equip(Player p,Entry e){
        if(!owned(p,e)){p.sendMessage(ChatColor.YELLOW+"Purchase this item first with left-click in the shop.");return;}
        finish(p);
        if(e.kind().equals("cosmetic")){
            Cosmetic c=HMCCosmeticsAPI.getCosmetic(e.id());CosmeticUser u=HMCCosmeticsAPI.getUser(p.getUniqueId());
            if(c==null||u==null){p.sendMessage(ChatColor.RED+"Cosmetics are still loading. Try again shortly.");return;}
            if(!e.permission().equalsIgnoreCase(c.getPermission()))throw new IllegalStateException("Cosmetic permission mismatch");
            HMCCosmeticsAPI.equipCosmetic(u,c);p.sendMessage(ChatColor.GREEN+"Equipped "+e.name()+".");
        }else{
            Pet template=pet(e);if(template==null)throw new IllegalStateException("Pet unavailable: "+e.id());
            template.copy().spawnWithMessage(p);
        }
    }
    void immediate(Runnable operation){
        // The native wardrobe otherwise schedules a delayed camera start. Scope this to one
        // synchronous call so ending/disconnecting cannot leave a queued preview camera behind.
        if(!Bukkit.isPrimaryThread())throw new IllegalStateException("Wardrobe must run on server thread");
        try{boolean old=transition.getBoolean(null);try{transition.setBoolean(null,false);operation.run();}finally{transition.setBoolean(null,old);}}catch(IllegalAccessException e){throw new IllegalStateException(e);}
    }
    Location stage(Player p){
        Set<String> occupied=new HashSet<>();for(Session s:sessions.values())occupied.add(s.stage.getBlockX()+":"+s.stage.getBlockZ());
        int index=0;while(occupied.contains((index%32)*96+":"+(index/32)*96))index++;
        Location center=new Location(world,(index%32)*96+0.5,81,(index/32)*96+0.5);
        world.setTime(6000);world.setStorm(false);
        if(builtRooms.add(center.getBlockX()+":"+center.getBlockZ()))buildRoom(center);
        return center;
    }
    void block(Location center,int x,int y,int z,Material material){
        var block=world.getBlockAt(center.getBlockX()+x,y,center.getBlockZ()+z);
        if(block.getType()!=material)block.setType(material,false);
    }
    void buildRoom(Location center){
        // The model and camera retain their original coordinates. Surrounding flooring is
        // one block lower, making the display visibly raised without changing the preview.
        for(int x=-15;x<=15;x++)for(int z=-15;z<=15;z++){
            int radius=x*x+z*z;
            Material floor=(Math.abs(x)==15||Math.abs(z)==15)?Material.POLISHED_DEEPSLATE:Material.DARK_PRISMARINE;
            if((x%5==0&&z%5==0)&&Math.abs(x)<14&&Math.abs(z)<14)floor=Material.OXIDIZED_COPPER;
            block(center,x,79,z,floor);
            boolean platform=radius<=25,walkway=Math.abs(x)<=1&&z>=0&&z<=7;
            Material top=Material.AIR;
            if(platform)top=radius>=17?Material.POLISHED_DIORITE:Material.SMOOTH_QUARTZ;
            if(walkway)top=Material.SMOOTH_QUARTZ;
            if(platform&&radius>=17&&((x==0||z==0)||Math.abs(x)==Math.abs(z)))top=Material.SEA_LANTERN;
            block(center,x,80,z,top);
        }
        // A quiet dark center keeps both bright and pale cosmetics legible. The frame,
        // illuminated side panels and staggered cornice provide depth around the subject.
        for(int x=-13;x<=13;x++)for(int y=80;y<=91;y++){
            Material wall=y<=81?Material.POLISHED_DEEPSLATE:Material.CYAN_TERRACOTTA;
            if(Math.abs(x)<=7&&y>=82&&y<=89)wall=Material.GRAY_CONCRETE;
            if(Math.abs(x)<=5&&y>=82&&y<=88)wall=Material.BLACK_CONCRETE;
            if(Math.abs(x)==8||y==90)wall=Material.SMOOTH_QUARTZ;
            if(Math.abs(x)>=10&&y>=83&&y<=88)wall=(Math.abs(x)==11?Material.SEA_LANTERN:Material.DARK_PRISMARINE);
            block(center,x,y,-12,wall);
        }
        for(int x=-14;x<=14;x++)for(int z=-13;z<=-10;z++)block(center,x,92,z,Material.DARK_PRISMARINE);
        for(int x=-13;x<=13;x++)block(center,x,91,-11,Math.abs(x)%4==0?Material.SEA_LANTERN:Material.QUARTZ_SLAB);
        for(int side:new int[]{-1,1}){
            for(int z=-11;z<=10;z++){
                block(center,side*15,80,z,Material.POLISHED_DEEPSLATE);
                block(center,side*15,81,z,Material.CYAN_STAINED_GLASS);
                block(center,side*15,82,z,Material.CYAN_STAINED_GLASS);
                block(center,side*15,83,z,Material.QUARTZ_SLAB);
            }
            for(int z:new int[]{-9,7}){
                for(int y=80;y<=87;y++)block(center,side*12,y,z,(y==80||y==86)?Material.CHISELED_QUARTZ_BLOCK:Material.QUARTZ_PILLAR);
                block(center,side*12,87,z,Material.SEA_LANTERN);
                block(center,side*12,88,z,Material.QUARTZ_SLAB);
            }
            for(int z:new int[]{-7,5}){
                for(int x=side*9-1;x<=side*9+1;x++)for(int dz=z-1;dz<=z+1;dz++)block(center,x,80,dz,Material.POLISHED_DEEPSLATE);
                block(center,side*9,81,z,Material.DARK_OAK_LOG);
                for(int y=82;y<=84;y++)for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
                    if(y==84&&Math.abs(dx)+Math.abs(dz)>1)continue;
                    block(center,side*9+dx,y,z+dz,y==83?Material.FLOWERING_AZALEA_LEAVES:Material.AZALEA_LEAVES);
                    var leaf=world.getBlockAt(center.getBlockX()+side*9+dx,y,center.getBlockZ()+z+dz);
                    if(leaf.getBlockData() instanceof org.bukkit.block.data.type.Leaves data){data.setPersistent(true);leaf.setBlockData(data,false);}
                }
            }
        }
    }
    void preview(Player p,Entry e){
        if(!previewsEnabled){p.sendMessage(ChatColor.YELLOW+"Shop previews are currently disabled.");return;}
        if(p.isDead()||p.isInsideVehicle()||p.getGameMode()==GameMode.SPECTATOR||p.getFireTicks()>0||p.getFallDistance()>3||System.currentTimeMillis()-combat.getOrDefault(p.getUniqueId(),0L)<30000){p.sendMessage(ChatColor.YELLOW+"Stand safely on foot and leave combat before previewing.");return;}
        Cosmetic cosmetic=e.kind().equals("cosmetic")?HMCCosmeticsAPI.getCosmetic(e.id()):null;
        Pet template=e.kind().equals("pet")?pet(e):null;
        if((e.kind().equals("cosmetic")&&cosmetic==null)||(e.kind().equals("pet")&&template==null)){p.sendMessage(ChatColor.RED+"This preview is still loading. Try again shortly.");return;}
        CosmeticUser real=HMCCosmeticsAPI.getUser(p.getUniqueId());if(real!=null&&real.isInWardrobe()){p.sendMessage(ChatColor.YELLOW+"Leave the current wardrobe first.");return;}
        finish(p);Session s=new Session(p,e,stage(p));sessions.put(p.getUniqueId(),s);
        String root=p.getUniqueId().toString();recovery.set(root+".location",s.origin);recovery.set(root+".mode",s.mode.name());recovery.set(root+".invisible",s.invisible);recovery.set(root+".allow-flight",s.allowFlight);recovery.set(root+".flying",s.flying);saveRecovery();
        try{
            p.closeInventory();Location viewer=s.stage.clone().add(0,0,5);viewer.setYaw(180);viewer.setPitch(0);
            internal=true;try{if(!p.teleport(viewer))throw new IllegalStateException("Preview room teleport was blocked");}finally{internal=false;}
            if(cosmetic!=null){
                s.original=real;if(real!=null){s.alreadyHidden=real.isHidden(CosmeticUser.HiddenReason.PLUGIN);if(!s.alreadyHidden)real.hideCosmetics(CosmeticUser.HiddenReason.PLUGIN);}
                s.display=new DisplayUser(p.getUniqueId());Location npc=s.stage.clone();npc.setYaw(0);
                Wardrobe wardrobe=new Wardrobe("shop_preview_"+p.getUniqueId(),new WardrobeLocation(npc,viewer,s.origin.clone()),"",-1,null,null);
                immediate(()->s.display.enterWardrobe(wardrobe,true,true));
                if(!s.display.isInWardrobe())throw new IllegalStateException("Native preview wardrobe did not open");
                if(real!=null)for(Cosmetic existing:real.getCosmetics())if(!existing.getSlot().equals(cosmetic.getSlot()))s.display.addCosmetic(existing,real.getCosmeticColor(existing.getSlot()));
                s.display.addCosmetic(cosmetic,null);s.display.updateCosmetic();
            }else{
                s.petRender=renderPet(template,s.stage.clone(),s);
            }
            p.sendMessage(Component.text("Previewing "+e.name()+" for 20 seconds. No purchase or unlock. ").append(Component.text("[END PREVIEW]").clickEvent(ClickEvent.runCommand("/bmsshop stop"))));
        }catch(Exception error){finish(p);throw error;}
    }
    void mark(Entity e,Session s){e.getPersistentDataContainer().set(previewTag,PersistentDataType.STRING,s.player.getUniqueId().toString());e.setPersistent(false);s.entities.add(e.getUniqueId());}
    boolean marked(Entity e){return e!=null&&e.getPersistentDataContainer().has(previewTag,PersistentDataType.STRING);}
    void saveRecovery(){try{recovery.save(recoveryFile);}catch(IOException e){throw new IllegalStateException("Could not save preview return location",e);}}
    void finish(Player p){
        Session s=sessions.remove(p.getUniqueId());if(s==null)return;
        internal=true;
        try{
            if(s.display!=null)cleanup(()->{for(var slot:new ArrayList<>(s.display.getSlotsWithCosmetics()))s.display.removeCosmeticSlot(slot);immediate(()->s.display.leaveWardrobe(true));if(s.display.isInWardrobe())s.display.getWardrobeManager().end();s.display.destroy();});
            if(s.mob!=null)cleanup(s.mob::remove);
            removeRender(s.petRender);
            for(UUID id:s.entities){Entity entity=Bukkit.getEntity(id);if(entity!=null)cleanup(entity::remove);}
            if(s.original!=null&&!s.alreadyHidden)s.original.showCosmetics(CosmeticUser.HiddenReason.PLUGIN);
            p.setInvisible(s.invisible);if(p.getGameMode()!=s.mode)p.setGameMode(s.mode);p.setAllowFlight(s.allowFlight);if(s.allowFlight)p.setFlying(s.flying);
            boolean returned=false;
            if(p.isOnline()&&!p.isDead()){returned=(p.getWorld()==s.origin.getWorld()&&p.getLocation().distanceSquared(s.origin)<1)||p.teleport(s.origin);p.updateInventory();if(s.original!=null)s.original.updateCosmetic();}
            if(returned){recovery.set(p.getUniqueId().toString(),null);saveRecovery();}
        }finally{internal=false;}
    }
    void cleanup(Runnable action){try{action.run();}catch(Exception e){plugin.getLogger().log(java.util.logging.Level.WARNING,"Preview object cleanup failed",e);}}
    void restoreAfterRestart(Player p){
        String id=p.getUniqueId().toString();if(!recovery.contains(id))return;
        Location origin=recovery.getLocation(id+".location");internal=true;
        try{p.setInvisible(recovery.getBoolean(id+".invisible"));p.setGameMode(GameMode.valueOf(recovery.getString(id+".mode","SURVIVAL")));p.setAllowFlight(recovery.getBoolean(id+".allow-flight"));if(p.getAllowFlight())p.setFlying(recovery.getBoolean(id+".flying"));if(origin!=null&&p.teleport(origin)){recovery.set(id,null);saveRecovery();}}finally{internal=false;}
    }
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        if(args.length==1&&args[0].equalsIgnoreCase("auditpets")){
            if(sender.hasPermission("bms.utilities.admin"))auditPetModels(sender);
            return true;
        }
        if(!(sender instanceof Player p))return true;
        if(args.length==1&&args[0].equalsIgnoreCase("stop")){finish(p);restoreAfterRestart(p);return true;}
        if(args.length!=2||!Set.of("preview","equip","owned","right").contains(args[0]))return true;
        String action=route(previewsEnabled,args[0]);
        if(action.equals("disabled")){p.sendMessage(ChatColor.YELLOW+"Shop previews are currently disabled.");return true;}
        if(action.equals("owned-message")){p.sendMessage(ChatColor.YELLOW+"You already own this item. Right-click it in the shop to equip or summon it.");return true;}
        Entry e=entry(args[1]);if(e==null){p.sendMessage(ChatColor.RED+"Unknown shop item.");return true;}
        long now=System.currentTimeMillis();if(now-clicks.getOrDefault(p.getUniqueId(),0L)<350)return true;clicks.put(p.getUniqueId(),now);
        try{if(action.equals("equip"))equip(p,e);else preview(p,e);}catch(Exception error){plugin.getLogger().log(java.util.logging.Level.SEVERE,"Shop preview/equip failed for "+e.ref(),error);p.sendMessage(ChatColor.RED+"This preview could not start. Your ownership and Shards were not changed.");}
        return true;
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void move(PlayerMoveEvent e){if(sessions.containsKey(e.getPlayer().getUniqueId())&&!internal&&e.hasChangedPosition())e.setTo(e.getFrom());}
    @EventHandler(priority=EventPriority.HIGHEST) public void teleport(PlayerTeleportEvent e){if(sessions.containsKey(e.getPlayer().getUniqueId())&&!internal)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void command(PlayerCommandPreprocessEvent e){if(sessions.containsKey(e.getPlayer().getUniqueId())&&!e.getMessage().toLowerCase(Locale.ROOT).matches("/(bmsrankutilities:)?bmsshop stop\\s*")){e.setCancelled(true);e.getPlayer().sendMessage(Component.text("End the preview first: ").append(Component.text("[END PREVIEW]").clickEvent(ClickEvent.runCommand("/bmsshop stop"))));}}
    @EventHandler(priority=EventPriority.HIGHEST) public void open(InventoryOpenEvent e){if(sessions.containsKey(e.getPlayer().getUniqueId())&&!internal)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void interact(PlayerInteractEvent e){if(sessions.containsKey(e.getPlayer().getUniqueId()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void inventoryClick(org.bukkit.event.inventory.InventoryClickEvent e){if(sessions.containsKey(e.getWhoClicked().getUniqueId()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void inventoryDrag(org.bukkit.event.inventory.InventoryDragEvent e){if(sessions.containsKey(e.getWhoClicked().getUniqueId()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void drop(PlayerDropItemEvent e){if(sessions.containsKey(e.getPlayer().getUniqueId()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void swap(PlayerSwapHandItemsEvent e){if(sessions.containsKey(e.getPlayer().getUniqueId()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void pickup(EntityPickupItemEvent e){if(marked(e.getItem())||e.getEntity() instanceof Player p&&sessions.containsKey(p.getUniqueId()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void entityInteract(PlayerInteractEntityEvent e){if(sessions.containsKey(e.getPlayer().getUniqueId())||marked(e.getRightClicked()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void sneak(PlayerToggleSneakEvent e){if(e.isSneaking()&&sessions.containsKey(e.getPlayer().getUniqueId())){e.setCancelled(true);Bukkit.getScheduler().runTask(plugin,()->finish(e.getPlayer()));}}
    @EventHandler(priority=EventPriority.HIGHEST) public void damage(EntityDamageEvent e){if(marked(e.getEntity())||e.getEntity() instanceof Player p&&sessions.containsKey(p.getUniqueId()))e.setCancelled(true);if(e instanceof EntityDamageByEntityEvent d&&(marked(d.getDamager())||d.getDamager() instanceof Player p&&sessions.containsKey(p.getUniqueId())))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void recordCombat(EntityDamageEvent e){if(e.getEntity() instanceof Player p)combat.put(p.getUniqueId(),System.currentTimeMillis());if(e instanceof EntityDamageByEntityEvent d&&d.getDamager() instanceof Player p)combat.put(p.getUniqueId(),System.currentTimeMillis());}
    @EventHandler public void spawn(EntitySpawnEvent e){if(spawning!=null&&e.getLocation().getWorld()==world)mark(e.getEntity(),spawning);}
    @EventHandler(priority=EventPriority.HIGHEST) public void drops(EntityDeathEvent e){if(marked(e.getEntity())){e.getDrops().clear();e.setDroppedExp(0);}}
    @EventHandler(priority=EventPriority.HIGHEST) public void target(EntityTargetEvent e){if(marked(e.getEntity()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void breakBlock(BlockBreakEvent e){if(e.getBlock().getWorld()==world)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void place(BlockPlaceEvent e){if(e.getBlock().getWorld()==world)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void explode(EntityExplodeEvent e){if(e.getLocation().getWorld()==world)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void quit(PlayerQuitEvent e){finish(e.getPlayer());clicks.remove(e.getPlayer().getUniqueId());}
    @EventHandler public void join(PlayerJoinEvent e){restoreAfterRestart(e.getPlayer());}
    void stop(){for(Session s:new ArrayList<>(sessions.values()))finish(s.player);if(auditTask!=null)auditTask.cancel();removeRender(auditRender);auditRender=null;}
    void auditPetModels(CommandSender sender){
        if(auditingPets){sender.sendMessage("Pet render audit is already running.");return;}
        auditingPets=true;List<Entry> entries=new ArrayList<>();for(String ref:catalog.getConfigurationSection("items").getKeys(false)){Entry e=entry(ref);if(e.kind().equals("pet"))entries.add(e);}
        YamlConfiguration report=new YamlConfiguration();List<String> failures=new ArrayList<>();
        sender.sendMessage("PET RENDER AUDIT START: "+entries.size()+" entries; spawning and checking each actual model without player ownership or currency changes.");
        auditTask=new org.bukkit.scheduler.BukkitRunnable(){
            int index;Entry current;
            @Override public void run(){
                if(current!=null){
                    String path="pets."+current.ref()+".";
                    try{
                        if(auditRender==null||!auditRender.base().isValid()||auditRender.model().isBaseEntityVisible())throw new IllegalStateException("Preview base not hidden / valid");
                        int bones=0;List<String> rendered=new ArrayList<>();
                        for(ModelSpec spec:auditRender.specs()){
                            ActiveModel active=auditRender.model().getModel(spec.id()).orElseThrow(()->new IllegalStateException("Expected model not attached: "+spec.id()));
                            if(!active.getBlueprint().getName().equals(spec.id())||!active.getModelRenderer().isInitialized()||active.getBones().isEmpty())throw new IllegalStateException("Model renderer / bones not initialized: "+spec.id());
                            bones+=active.getBones().size();rendered.add(active.getBlueprint().getName());
                        }
                        if(Pet.getFromEntity(auditRender.base())!=null)throw new IllegalStateException("Preview unexpectedly registered as an owned pet");
                        report.set(path+"models",rendered);report.set(path+"bones",bones);report.set(path+"pass",true);
                    }catch(Exception error){failures.add(current.ref()+": "+error);report.set(path+"error",error.toString());}
                    finally{removeRender(auditRender);auditRender=null;current=null;}
                }
                while(index<entries.size()){
                    current=entries.get(index++);
                    try{auditRender=renderPet(pet(current),new Location(world,6144.5,81,-96.5),null);return;}
                    catch(Exception error){failures.add(current.ref()+": "+error);report.set("pets."+current.ref()+".error",error.toString());removeRender(auditRender);auditRender=null;current=null;}
                }
                report.set("checked",entries.size());report.set("passed",entries.size()-failures.size());report.set("failures",failures);
                try{report.save(new File(plugin.getDataFolder(),"pet-render-audit.yml"));}catch(IOException e){plugin.getLogger().log(java.util.logging.Level.SEVERE,"Could not save pet render audit",e);}
                sender.sendMessage("PET RENDER AUDIT "+(failures.isEmpty()?"PASS":"FAILED")+": checked="+entries.size()+" passed="+(entries.size()-failures.size())+" failed="+failures.size()+" actualRenderersAndBones=true baseHidden=true noOwnedPetsCreated=true");
                for(String failure:failures)sender.sendMessage(failure);
                auditingPets=false;auditTask=null;cancel();
            }
        }.runTaskTimer(plugin,1,8);
    }
    void audit(CommandSender sender){
        if(!route(false,"right").equals("equip")||!route(false,"owned").equals("owned-message")||!route(false,"preview").equals("disabled")||!route(true,"right").equals("preview")||!route(true,"owned").equals("equip"))throw new IllegalStateException("Preview switch click routing");
        int cosmetics=0,pets=0;var section=catalog.getConfigurationSection("items");if(section==null)throw new IllegalStateException("Preview catalog missing");
        for(String ref:section.getKeys(false)){Entry e=entry(ref);if(e.kind().equals("cosmetic")){Cosmetic c=HMCCosmeticsAPI.getCosmetic(e.id());if(c==null||!e.permission().equalsIgnoreCase(c.getPermission()))throw new IllegalStateException("Cosmetic preview mismatch: "+ref);cosmetics++;}else{Pet pet=pet(e);if(pet==null||!MythicBukkit.inst().getMobManager().getMythicMob(pet.getMythicMobName()).isPresent())throw new IllegalStateException("Pet preview mismatch: "+ref);models(pet);pets++;}}
        UUID id=UUID.randomUUID();DisplayUser fake=new DisplayUser(id);if(HMCCosmeticsAPI.getUser(id)!=null||!fake.getCosmetics().isEmpty())throw new IllegalStateException("Preview user unexpectedly registered");
        for(boolean allow:List.of(false,true)){
            Player probe=(Player)java.lang.reflect.Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(o,m,a)->{if(m.getName().equals("hasPermission"))return allow;throw new UnsupportedOperationException(m.getName());});
            for(String ref:section.getKeys(false))if(owned(probe,entry(ref))!=allow)throw new IllegalStateException("Owned / locked equip routing mismatch");
        }
        Cosmetic c=HMCCosmeticsAPI.getAllCosmetics().getFirst();if(!fake.canEquipCosmetic(c,false)||!fake.getCosmetics().isEmpty()||HMCCosmeticsAPI.getUser(id)!=null)throw new IllegalStateException("Detached preview permission leaked");
        boolean before=WardrobeSettings.isEnabledTransition();immediate(()->{if(WardrobeSettings.isEnabledTransition())throw new IllegalStateException("Delayed camera not disabled");});if(before!=WardrobeSettings.isEnabledTransition())throw new IllegalStateException("Global wardrobe settings changed");
        if(cosmetics==0||pets==0||world==null)throw new IllegalStateException("Empty preview catalog");
        sender.sendMessage("SHOP PREVIEW AUDIT PASS: cosmetics="+cosmetics+" pets="+pets+" detachedCosmeticUsers=true noPermissionGrants=true noWalletWrites=true timerAndDisconnectCleanup=true previewSwitchRouting=true previewsEnabled="+previewsEnabled+"");
    }
}
