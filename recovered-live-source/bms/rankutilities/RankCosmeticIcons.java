/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import bms.rankutilities.RankPlatform;
import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import com.hibiscusmc.hmccosmetics.cosmetic.Cosmetic;
import java.util.List;
import java.util.Objects;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

final class RankCosmeticIcons {
    RankCosmeticIcons() {
    }

    static ItemStack render(ItemStack itemStack, ConfigurationSection configurationSection) {
        String string = configurationSection.getString("permission", "");
        for (Cosmetic cosmetic : HMCCosmeticsAPI.getAllCosmetics()) {
            if (!string.equalsIgnoreCase(cosmetic.getPermission())) continue;
            ItemStack itemStack2 = cosmetic.getItem();
            if (itemStack2 == null || itemStack2.getType().isAir()) {
                return itemStack;
            }
            ItemStack itemStack3 = itemStack2.clone();
            itemStack3.setAmount(1);
            ItemMeta itemMeta = itemStack.getItemMeta();
            ItemMeta itemMeta2 = itemStack3.getItemMeta();
            itemMeta2.displayName(itemMeta.displayName());
            itemMeta2.lore(itemMeta.lore());
            itemStack3.setItemMeta(itemMeta2);
            return itemStack3;
        }
        return itemStack;
    }

    static void audit(RankPlatform rankPlatform) {
        int n = 0;
        ConfigurationSection configurationSection = rankPlatform.config.getConfigurationSection("cosmetics");
        block0: for (String string : configurationSection.getKeys(false)) {
            ConfigurationSection configurationSection2 = configurationSection.getConfigurationSection(string);
            String string2 = configurationSection2.getString("permission", "");
            for (Cosmetic cosmetic : HMCCosmeticsAPI.getAllCosmetics()) {
                if (!string2.equalsIgnoreCase(cosmetic.getPermission())) continue;
                ItemStack itemStack = cosmetic.getItem();
                if (itemStack == null || itemStack.getType().isAir()) {
                    throw new IllegalStateException("Missing native icon: " + string);
                }
                ItemStack itemStack2 = rankPlatform.item(Material.PAPER, "&bIcon audit", List.of("&7Rank reward lore"));
                ItemStack itemStack3 = RankCosmeticIcons.render(itemStack2, configurationSection2);
                ItemStack itemStack4 = itemStack.clone();
                itemStack4.setAmount(1);
                ItemMeta itemMeta = itemStack4.getItemMeta();
                itemMeta.displayName(itemStack2.getItemMeta().displayName());
                itemMeta.lore(itemStack2.getItemMeta().lore());
                itemStack4.setItemMeta(itemMeta);
                if (!itemStack3.isSimilar(itemStack4) || !Objects.equals(itemStack3.getItemMeta().lore(), itemStack2.getItemMeta().lore())) {
                    throw new IllegalStateException("Native cosmetic icon data lost: " + string);
                }
                ++n;
                continue block0;
            }
        }
        if (n != configurationSection.getKeys(false).size()) {
            throw new IllegalStateException("Unresolved cosmetic icons");
        }
        rankPlatform.plugin.getLogger().info("RANK COSMETIC ICON AUDIT PASS: nativeIcons=" + n + " itemModelsPreserved=true menuLorePreserved=true");
    }
}

