/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.bukkit.Bukkit
 *  org.bukkit.ChatColor
 *  org.bukkit.Material
 *  org.bukkit.command.CommandSender
 *  org.bukkit.entity.Player
 *  org.bukkit.inventory.Inventory
 *  org.bukkit.inventory.ItemStack
 *  org.bukkit.inventory.meta.ItemMeta
 */
package bms.rankutilities;

import bms.rankutilities.RankPlatform;
import java.util.Arrays;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

final class RankBattlePassHub {
    RankBattlePassHub() {
    }

    static ItemStack icon(Material material, String string2, String ... stringArray) {
        ItemStack itemStack = new ItemStack(material);
        ItemMeta itemMeta = itemStack.getItemMeta();
        itemMeta.setDisplayName(ChatColor.translateAlternateColorCodes((char)'&', (String)string2));
        itemMeta.setLore(Arrays.stream(stringArray).map(string -> ChatColor.translateAlternateColorCodes((char)'&', (String)string)).toList());
        itemStack.setItemMeta(itemMeta);
        return itemStack;
    }

    static void decorate(Inventory inventory) {
        ItemStack rankChoices=inventory.getItem(48);
        ItemStack blank=icon(Material.BLACK_STAINED_GLASS_PANE," ");
        for(int slot:new int[]{39,41,43,48})inventory.setItem(slot,blank);
        // One horizontal divider separates ranks from the choice/reward actions.
        for(int slot=18;slot<=26;slot++)inventory.setItem(slot,icon(Material.GRAY_STAINED_GLASS_PANE," "));
        inventory.setItem(4,icon(Material.NETHER_STAR,"&b&lRanks & Rewards","&7View rank perks, purchases and reward choices."));
        inventory.setItem(22,icon(Material.EXPERIENCE_BOTTLE,"&6Battle Pass Store","&7Purchase or upgrade your Battle Pass.","&7Browse the available reward tracks.","","&eClick to open the store"));
        if(rankChoices==null)rankChoices=icon(Material.CHEST,"&dRank Cosmetic Choices","&7Use cosmetic choices included with your rank.","&7No Shards are charged when claiming.","","&eClick to view rank choices");
        else {
            rankChoices=rankChoices.clone();ItemMeta meta=rankChoices.getItemMeta();
            meta.setDisplayName(ChatColor.translateAlternateColorCodes('&',"&dRank Cosmetic Choices"));rankChoices.setItemMeta(meta);
        }
        inventory.setItem(39,rankChoices);
        inventory.setItem(41,icon(Material.ENDER_CHEST,"&bBattle Pass Cosmetic Choices","&7View all your Battle Pass reward choices.","&7Cosmetics, pets, mounts, tags and name colours.","&7Availability depends on your track and progress.","&7No Shards are charged when claiming.","","&eClick to view Battle Pass choices"));
    }

    static String command(int slot) {
        return switch(slot){case 22 -> "shop market premiums battlepass";case 39 -> "rankrewards";case 41 -> "bpchoices";default -> null;};
    }

    static boolean route(Player player, RankPlatform.Menu menu, int n) {
        if (!(player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == menu && menu.kind.equals("ranks") && menu.owner.equals(player.getUniqueId()))) {
            return false;
        }
        if(n==43||n==48)return true; // Removed shortcuts must not activate the old handler.
        String string = RankBattlePassHub.command(n);
        if (string == null) {
            return false;
        }
        player.closeInventory();
        player.performCommand(string);
        return true;
    }

    static void audit(CommandSender sender){
        Inventory inv=Bukkit.createInventory(null,54);
        inv.setItem(48,icon(Material.CHEST,"&dOriginal choices","&7Available choices: 3"));decorate(inv);
        for(int slot:new int[]{4,22,39,41})if(inv.getItem(slot)==null)throw new IllegalStateException("Missing hub item");
        if(!"rankrewards".equals(command(39))||!"bpchoices".equals(command(41))||!"shop market premiums battlepass".equals(command(22))||command(43)!=null||command(48)!=null)throw new IllegalStateException("Hub route mismatch");
        if(inv.getItem(43).getType()!=Material.BLACK_STAINED_GLASS_PANE||inv.getItem(48).getType()!=Material.BLACK_STAINED_GLASS_PANE)throw new IllegalStateException("Duplicate shortcuts remain");
        if(!inv.getItem(39).getItemMeta().getLore().getFirst().contains("Available choices: 3"))throw new IllegalStateException("Rank allowance label lost");
        long bpButtons=java.util.stream.IntStream.range(0,54).filter(i->"bpchoices".equals(command(i))).count();
        long rankButtons=java.util.stream.IntStream.range(0,54).filter(i->"rankrewards".equals(command(i))).count();
        if(bpButtons!=1||rankButtons!=1)throw new IllegalStateException("Duplicate choice routes");
        sender.sendMessage("RANK BATTLE PASS HUB AUDIT PASS: rankChoiceButtons=1 battlePassChoiceButtons=1 duplicateShortcutsRemoved=true allowancePreserved=true purchasesPreserved=true");
    }
}
