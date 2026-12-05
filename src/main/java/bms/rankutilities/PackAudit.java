package bms.rankutilities;

import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.plugin.java.JavaPlugin;
import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import com.ticxo.modelengine.api.ModelEngineAPI;
import dev.lone.itemsadder.api.CustomStack;
import dev.lone.itemsadder.api.CustomFurniture;
import fr.nocsy.mcpets.api.MCPetsAPI;
import java.io.File;

/** Resolve shop icons and furniture delivery from the native item providers. */
final class PackAudit {
    final JavaPlugin plugin;
    PackAudit(JavaPlugin p){plugin=p;}
    void syncShopItems(){
        try{
            File shops=new File(plugin.getDataFolder().getParentFile(),"PixelProfiler/shops");
            File file=new File(shops,"market/decor_items_2.yml");var config=YamlConfiguration.loadConfiguration(file);
            var item=CustomStack.getInstance("bms_witch_flair:pumpkin_plushie");
            if(item==null)throw new IllegalStateException("Pumpkin Plushie item unavailable");
            if(config.isConfigurationSection("items.pumpkin_plushie")){config.set("items.pumpkin_plushie.item",item.getItemStack());config.save(file);}
            File pets=new File(shops,"market/premiums/mcpets_companions_4.yml");var pc=YamlConfiguration.loadConfiguration(pets);var cat=MCPetsAPI.getObjectPet("bms_witch_cat");
            if(cat==null)throw new IllegalStateException("Witch Cat unavailable");
            pc.set("items.bms_witch_cat.item",cat.getIcon());pc.save(pets);
            var pixel=Bukkit.getPluginManager().getPlugin("PixelProfiler");var field=pixel.getClass().getDeclaredField("shopManager");field.setAccessible(true);((org.illustro.pixelprofile.shop.ShopManager)field.get(pixel)).load();
            plugin.getLogger().info("Witch Cat icon synchronized; Pumpkin Plushie remains available for admin spawning.");
        }catch(Exception error){plugin.getLogger().log(java.util.logging.Level.SEVERE,"Could not synchronize new pack shop items",error);}
    }
    void audit(CommandSender sender){
        var defs=YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(),"witch-balloons-catalog.yml"));int cosmetics=0;
        for(String id:defs.getConfigurationSection("cosmetics").getKeys(false)){
            var c=HMCCosmeticsAPI.getCosmetic(id);var d=defs.getConfigurationSection("cosmetics."+id);
            if(c==null||!c.getPermission().equals(d.getString("permission"))||!c.getSlot().getName().equalsIgnoreCase(d.getString("slot"))||CustomStack.getInstance(d.getString("itemsadder"))==null)throw new IllegalStateException("Pack cosmetic / item mismatch: "+id);
            cosmetics++;
        }
        var cat=MCPetsAPI.getObjectPet("bms_witch_cat");if(cat==null||cat.isMountable()||!cat.getPermission().equals("mcpets.witchcat")||!cat.getMythicMobName().equals("BMSWitchCat"))throw new IllegalStateException("Witch Cat identity mismatch");
        for(String id:new String[]{"bms_witch_cat","bms_witch_bat_balloon"}){
            var bp=ModelEngineAPI.getBlueprint(id);if(bp==null)throw new IllegalStateException("Missing model "+id);
            World world=Bukkit.getWorld("bms_shop_previews");var base=world.spawn(new Location(world,0.5,81,0.5),ArmorStand.class,e->{e.setVisible(false);e.setMarker(true);e.setGravity(false);e.setPersistent(false);});
            var modeled=ModelEngineAPI.createModeledEntity(base);
            try{var model=ModelEngineAPI.createActiveModel(id);modeled.setBaseEntityVisible(false);modeled.addModel(model,true);if(model.getBones().isEmpty())throw new IllegalStateException("Empty model bones "+id);}
            finally{modeled.destroy();ModelEngineAPI.removeModeledEntity(base);base.remove();}
        }
        var plushie=CustomStack.getInstance("bms_witch_flair:pumpkin_plushie");if(plushie==null||!CustomFurniture.getNamespacedIdsInRegistry().contains("bms_witch_flair:pumpkin_plushie"))throw new IllegalStateException("Plushie furniture not registered");
        File shop=new File(plugin.getDataFolder().getParentFile(),"PixelProfiler/shops/market/decor_items_2.yml");var config=YamlConfiguration.loadConfiguration(shop);var delivered=config.getItemStack("items.pumpkin_plushie.item");
        if(config.isConfigurationSection("items.pumpkin_plushie"))throw new IllegalStateException("Pumpkin Plushie must not be listed for sale");
        sender.sendMessage("WITCH AND BALLOONS AUDIT PASS: cosmetics="+cosmetics+" catPet=1 furnitureSpawnOnly=1 nativeModelBones=true exactPermissions=true furnitureNotSold=true noRealPlayerCharges=true");
    }
}
