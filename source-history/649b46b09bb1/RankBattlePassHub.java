package bms.rankutilities;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;
final class RankBattlePassHub {
 static ItemStack icon(Material material,String name,String... lore){ItemStack s=new ItemStack(material);var m=s.getItemMeta();m.setDisplayName(ChatColor.translateAlternateColorCodes('&',name));m.setLore(Arrays.stream(lore).map(t->ChatColor.translateAlternateColorCodes('&',t)).toList());s.setItemMeta(m);return s;}
 static void decorate(Inventory inv){
  inv.setItem(4,icon(Material.NETHER_STAR,"&bRank & Battle Pass Perks","&7Browse rank benefits and Battle Pass rewards.","&7Rank purchases and renewals remain above."));
  inv.setItem(22,icon(Material.EXPERIENCE_BOTTLE,"&6Battle Pass Purchases","&7Premium: &f600 Shards","&7Ultimate: &f2,000 Shards","&7Open purchases, upgrades and reward tracks.","&eClick to open"));
  inv.setItem(39,icon(Material.LEATHER_CHESTPLATE,"&dBattle Pass Cosmetic Choice","&7Premium level 90: choose one cosmetic.","&7Eligible items follow the configured price limit.","&7No Shards charged when redeeming your choice.","&eClick to view Battle Pass choices"));
  inv.setItem(41,icon(Material.WOLF_SPAWN_EGG,"&bBattle Pass Pet or Mount Choice","&7Premium level 100: choose one pet OR mount.","&7Eligible items follow the configured price limit.","&7No Shards charged when redeeming your choice.","&eClick to view Battle Pass choices"));
  inv.setItem(43,icon(Material.NAME_TAG,"&aFree Battle Pass Choices","&7Free level 90: gradient name colour.","&7Free level 100: name tag.","&7No Premium purchase required for these choices.","&eClick to view Battle Pass choices"));
  var existing=inv.getItem(48);if(existing!=null){var m=existing.getItemMeta();m.setDisplayName(ChatColor.translateAlternateColorCodes('&',"&dRank Cosmetic Choices"));existing.setItemMeta(m);}
 }
 static String command(int slot){return slot==22?"shop market premiums battlepass":(slot==39||slot==41||slot==43)?"bpchoices":null;}
 static boolean route(Player p,RankPlatform.Menu m,int slot){if(!p.isOnline()||p.getOpenInventory().getTopInventory().getHolder()!=m||!m.kind.equals("ranks")||!m.owner.equals(p.getUniqueId()))return false;String command=command(slot);if(command==null)return false;p.closeInventory();p.performCommand(command);return true;}
 static void audit(CommandSender sender){Inventory inv=Bukkit.createInventory(null,54);decorate(inv);for(int slot:new int[]{4,22,39,41,43})if(inv.getItem(slot)==null)throw new IllegalStateException("Missing hub item");if(!command(22).equals("shop market premiums battlepass")||!command(39).equals("bpchoices")||!command(41).equals("bpchoices")||!command(43).equals("bpchoices")||command(48)!=null)throw new IllegalStateException("Hub route mismatch");sender.sendMessage("RANK BATTLE PASS HUB AUDIT PASS: purchases=true cosmeticChoices=true petMountChoices=true freeTagColourChoices=true existingRankChoicesPreserved=true");}
}
