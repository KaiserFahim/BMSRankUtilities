/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import bms.rankutilities.RankPlatform;
import java.util.Arrays;
import java.util.stream.IntStream;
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
        ItemStack itemStack = inventory.getItem(48);
        ItemStack itemStack2 = RankBattlePassHub.icon(Material.BLACK_STAINED_GLASS_PANE, " ", new String[0]);
        for (int n : new int[]{39, 41, 43, 48}) {
            inventory.setItem(n, itemStack2);
        }
        for (int i = 18; i <= 26; ++i) {
            inventory.setItem(i, RankBattlePassHub.icon(Material.GRAY_STAINED_GLASS_PANE, " ", new String[0]));
        }
        inventory.setItem(4, RankBattlePassHub.icon(Material.NETHER_STAR, "&b&lRanks & Rewards", "&7View rank perks, purchases and reward choices."));
        inventory.setItem(22, RankBattlePassHub.icon(Material.EXPERIENCE_BOTTLE, "&6Battle Pass Store", "&7Purchase or upgrade your Battle Pass.", "&7Browse the available reward tracks.", "", "&eClick to open the store"));
        if (itemStack == null) {
            itemStack = RankBattlePassHub.icon(Material.CHEST, "&dRank Cosmetic Choices", "&7Use cosmetic choices included with your rank.", "&7No Shards are charged when claiming.", "", "&eClick to view rank choices");
        } else {
            itemStack = itemStack.clone();
            ItemMeta itemMeta = itemStack.getItemMeta();
            itemMeta.setDisplayName(ChatColor.translateAlternateColorCodes((char)'&', (String)"&dRank Cosmetic Choices"));
            itemStack.setItemMeta(itemMeta);
        }
        inventory.setItem(39, itemStack);
        inventory.setItem(41, RankBattlePassHub.icon(Material.ENDER_CHEST, "&bBattle Pass Cosmetic Choices", "&7View all your Battle Pass reward choices.", "&7Cosmetics, pets, mounts, tags and name colours.", "&7Availability depends on your track and progress.", "&7No Shards are charged when claiming.", "", "&eClick to view Battle Pass choices"));
    }

    static String command(int n) {
        return switch (n) {
            case 22 -> "shop market premiums battlepass";
            case 39 -> "rankrewards";
            case 41 -> "bpchoices";
            default -> null;
        };
    }

    static boolean route(Player player, RankPlatform.Menu menu, int n) {
        if (!(player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == menu && menu.kind.equals("ranks") && menu.owner.equals(player.getUniqueId()))) {
            return false;
        }
        if (n == 43 || n == 48) {
            return true;
        }
        String string = RankBattlePassHub.command(n);
        if (string == null) {
            return false;
        }
        player.closeInventory();
        player.performCommand(string);
        return true;
    }

    static void audit(CommandSender commandSender) {
        Inventory inventory = Bukkit.createInventory(null, (int)54);
        inventory.setItem(48, RankBattlePassHub.icon(Material.CHEST, "&dOriginal choices", "&7Available choices: 3"));
        RankBattlePassHub.decorate(inventory);
        for (int n2 : new int[]{4, 22, 39, 41}) {
            if (inventory.getItem(n2) != null) continue;
            throw new IllegalStateException("Missing hub item");
        }
        if (!("rankrewards".equals(RankBattlePassHub.command(39)) && "bpchoices".equals(RankBattlePassHub.command(41)) && "shop market premiums battlepass".equals(RankBattlePassHub.command(22)) && RankBattlePassHub.command(43) == null && RankBattlePassHub.command(48) == null)) {
            throw new IllegalStateException("Hub route mismatch");
        }
        if (inventory.getItem(43).getType() != Material.BLACK_STAINED_GLASS_PANE || inventory.getItem(48).getType() != Material.BLACK_STAINED_GLASS_PANE) {
            throw new IllegalStateException("Duplicate shortcuts remain");
        }
        if (!((String)inventory.getItem(39).getItemMeta().getLore().getFirst()).contains("Available choices: 3")) {
            throw new IllegalStateException("Rank allowance label lost");
        }
        long l = IntStream.range(0, 54).filter(n -> "bpchoices".equals(RankBattlePassHub.command(n))).count();
        long l2 = IntStream.range(0, 54).filter(n -> "rankrewards".equals(RankBattlePassHub.command(n))).count();
        if (l != 1L || l2 != 1L) {
            throw new IllegalStateException("Duplicate choice routes");
        }
        commandSender.sendMessage("RANK BATTLE PASS HUB AUDIT PASS: rankChoiceButtons=1 battlePassChoiceButtons=1 duplicateShortcutsRemoved=true allowancePreserved=true purchasesPreserved=true");
    }
}

