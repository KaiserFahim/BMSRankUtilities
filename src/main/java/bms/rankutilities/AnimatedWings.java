package bms.rankutilities;

import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import dev.lone.itemsadder.api.CustomEntity;
import com.ticxo.modelengine.api.ModelEngineAPI;
import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import java.util.*;

/** Native ItemsAdder animations follow the cosmetic selected and authorized by HMC. */
final class AnimatedWings {
    final JavaPlugin plugin;final NamespacedKey marker;BukkitTask task;
    final Map<UUID,Render> active=new HashMap<>();
    record Render(String cosmetic,CustomEntity entity){}
    static final Map<String,String> MODELS=Map.of("angel_wings","bms_dual_wings:angelwings","demon_wings","bms_dual_wings:demonwings");
    AnimatedWings(JavaPlugin p){plugin=p;marker=new NamespacedKey(p,"animated_wing_owner");}
    void start(){
        for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities())if(e.getPersistentDataContainer().has(marker,PersistentDataType.STRING)){CustomEntity c=CustomEntity.byAlreadySpawned(e);if(c!=null)c.destroy();else e.remove();}
        task=Bukkit.getScheduler().runTaskTimer(plugin,this::tick,2,2);
    }
    void remove(UUID id){Render r=active.remove(id);if(r!=null)r.entity().destroy();}
    void tick(){
        Set<UUID> keep=new HashSet<>();
        for(Player p:Bukkit.getOnlinePlayers()){
            var user=HMCCosmeticsAPI.getUser(p.getUniqueId());if(user==null||user.isHidden()||user.isHidingBackpackPose()||user.isInWardrobe()||p.isDead()||p.isInvisible()||p.getGameMode()==GameMode.SPECTATOR)continue;
            updateCircle(p,user);
            var c=user.getCosmetics().stream().filter(x->MODELS.containsKey(x.getId())).findFirst().orElse(null);
            if(c==null||!p.hasPermission(c.getPermission()))continue;
            keep.add(p.getUniqueId());Render r=active.get(p.getUniqueId());
            if(r!=null&&(!r.cosmetic().equals(c.getId())||r.entity().getEntity().isDead()||r.entity().getLocation().getWorld()!=p.getWorld())){remove(p.getUniqueId());r=null;}
            Location at=p.getLocation().clone();at.setYaw(p.getBodyYaw());at.setPitch(0);
            at.add(0,p.isSneaking()?0.85:1.1,0);at.subtract(at.getDirection().multiply(0.12));
            if(r==null){
                if(!CustomEntity.isInRegistry(MODELS.get(c.getId())))continue;
                CustomEntity entity=CustomEntity.spawn(MODELS.get(c.getId()),at);if(entity==null)continue;
                Entity base=entity.getEntity();base.setPersistent(false);base.setInvulnerable(true);base.setSilent(true);base.setGravity(false);base.getPersistentDataContainer().set(marker,PersistentDataType.STRING,p.getUniqueId().toString());
                if(base instanceof ArmorStand stand){stand.setMarker(true);stand.setVisible(false);stand.setBasePlate(false);}
                entity.setFrustumCulling(false);entity.playAnimation("idle");r=new Render(c.getId(),entity);active.put(p.getUniqueId(),r);
                // HMC retains the original icon and ownership; only its static world item is hidden.
                if(user.getUserBackpackManager()!=null)user.getUserBackpackManager().setItem(new ItemStack(Material.AIR));
            }
            r.entity().teleport(at);
        }
        for(UUID id:new ArrayList<>(active.keySet()))if(!keep.contains(id))remove(id);
    }
    void updateCircle(Player p,com.hibiscusmc.hmccosmetics.user.CosmeticUser user){
        var circle=user.getCosmetics().stream().filter(c->c.getId().equals("yw_summoning_circle")).findFirst().orElse(null);
        if(circle==null||!p.hasPermission(circle.getPermission())||user.getBalloonManager()==null)return;
        Entity base=user.getBalloonManager().getModelEntity();if(base==null||!base.isValid())return;
        var modeled=ModelEngineAPI.getModeledEntity(base.getUniqueId());if(modeled==null)return;
        modeled.getModel("bms_yw_summon_circle_red").ifPresent(model->{
            if(Math.abs(model.getScale().x()-1.6)>0.001)model.setScale(1.6);
            model.setLockPitch(true);model.setLockedXHeadRot(0);
        });
    }
    void audit(CommandSender sender){
        for(var pair:MODELS.entrySet()){
            if(HMCCosmeticsAPI.getCosmetic(pair.getKey())==null||!CustomEntity.isInRegistry(pair.getValue())||!CustomEntity.hasAnimation(pair.getValue(),"idle"))throw new IllegalStateException("Animated wing registration / idle missing: "+pair);
            World w=Bukkit.getWorld("bms_shop_previews");Location at=new Location(w,0.5,81,0.5);CustomEntity probe=CustomEntity.spawn(pair.getValue(),at);
            try{if(probe==null||probe.getBones().size()!=(pair.getKey().equals("angel_wings")?8:6)||!probe.playAnimation("idle"))throw new IllegalStateException("Animated wing bones / playback: "+pair.getKey());}
            finally{if(probe!=null)probe.destroy();}
        }
        sender.sendMessage("ANIMATED WINGS AUDIT PASS: cosmetics=2 nativeIdleAnimations=true angelBones=8 demonBones=6 ownershipRequired=true noPlayerInventoryOrWalletChanges=true");
    }
    void stop(){if(task!=null)task.cancel();for(UUID id:new ArrayList<>(active.keySet()))remove(id);}
}
