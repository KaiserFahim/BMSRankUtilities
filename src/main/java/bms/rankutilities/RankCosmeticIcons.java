package bms.rankutilities;
import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;
import java.util.Objects;
final class RankCosmeticIcons {
 static ItemStack render(ItemStack menu,ConfigurationSection config){
  String permission=config.getString("permission","");
  for(var cosmetic:HMCCosmeticsAPI.getAllCosmetics())if(permission.equalsIgnoreCase(cosmetic.getPermission())){
   ItemStack source=cosmetic.getItem();if(source==null||source.getType().isAir())return menu;
   ItemStack result=source.clone();result.setAmount(1);var label=menu.getItemMeta();var meta=result.getItemMeta();
   meta.displayName(label.displayName());meta.lore(label.lore());result.setItemMeta(meta);return result;
  }
  return menu;
 }
 static void audit(RankPlatform platform){
  int tested=0;var section=platform.config.getConfigurationSection("cosmetics");
  for(String id:section.getKeys(false)){
   var cfg=section.getConfigurationSection(id);String permission=cfg.getString("permission","");
   for(var cosmetic:HMCCosmeticsAPI.getAllCosmetics())if(permission.equalsIgnoreCase(cosmetic.getPermission())){
    var nativeItem=cosmetic.getItem();if(nativeItem==null||nativeItem.getType().isAir())throw new IllegalStateException("Missing native icon: "+id);
    ItemStack label=platform.item(org.bukkit.Material.PAPER,"&bIcon audit",java.util.List.of("&7Rank reward lore"));
    ItemStack icon=render(label,cfg),expected=nativeItem.clone();expected.setAmount(1);
    var em=expected.getItemMeta();em.displayName(label.getItemMeta().displayName());em.lore(label.getItemMeta().lore());expected.setItemMeta(em);
    if(!icon.isSimilar(expected)||!Objects.equals(icon.getItemMeta().lore(),label.getItemMeta().lore()))throw new IllegalStateException("Native cosmetic icon data lost: "+id);
    tested++;break;
   }
  }
  if(tested!=section.getKeys(false).size())throw new IllegalStateException("Unresolved cosmetic icons");
  platform.plugin.getLogger().info("RANK COSMETIC ICON AUDIT PASS: nativeIcons="+tested+" itemModelsPreserved=true menuLorePreserved=true");
 }
}
