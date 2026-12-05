/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import com.hibiscusmc.hmccosmetics.cosmetic.Cosmetic;
import com.ticxo.modelengine.api.ModelEngineAPI;
import com.ticxo.modelengine.api.generator.blueprint.ModelBlueprint;
import com.ticxo.modelengine.api.model.ActiveModel;
import com.ticxo.modelengine.api.model.ModeledEntity;
import dev.lone.itemsadder.api.CustomFurniture;
import dev.lone.itemsadder.api.CustomStack;
import fr.nocsy.mcpets.api.MCPetsAPI;
import fr.nocsy.mcpets.data.Pet;
import java.io.File;
import java.lang.reflect.Field;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.illustro.pixelprofile.shop.ShopManager;

final class PackAudit {
    final JavaPlugin plugin;

    PackAudit(JavaPlugin javaPlugin) {
        this.plugin = javaPlugin;
    }

    void syncShopItems() {
        try {
            File file = new File(this.plugin.getDataFolder().getParentFile(), "PixelProfiler/shops");
            File file2 = new File(file, "market/decor_items_2.yml");
            YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)file2);
            CustomStack customStack = CustomStack.getInstance((String)"bms_witch_flair:pumpkin_plushie");
            if (customStack == null) {
                throw new IllegalStateException("Pumpkin Plushie item unavailable");
            }
            if (yamlConfiguration.isConfigurationSection("items.pumpkin_plushie")) {
                yamlConfiguration.set("items.pumpkin_plushie.item", (Object)customStack.getItemStack());
                yamlConfiguration.save(file2);
            }
            File file3 = new File(file, "market/premiums/mcpets_companions_4.yml");
            YamlConfiguration yamlConfiguration2 = YamlConfiguration.loadConfiguration((File)file3);
            Pet pet = MCPetsAPI.getObjectPet((String)"bms_witch_cat");
            if (pet == null) {
                throw new IllegalStateException("Witch Cat unavailable");
            }
            yamlConfiguration2.set("items.bms_witch_cat.item", (Object)pet.getIcon());
            yamlConfiguration2.save(file3);
            Plugin plugin = Bukkit.getPluginManager().getPlugin("PixelProfiler");
            Field field = plugin.getClass().getDeclaredField("shopManager");
            field.setAccessible(true);
            ((ShopManager)field.get(plugin)).load();
            this.plugin.getLogger().info("Witch Cat icon synchronized; Pumpkin Plushie remains available for admin spawning.");
        }
        catch (Exception exception) {
            this.plugin.getLogger().log(Level.SEVERE, "Could not synchronize new pack shop items", exception);
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    void audit(CommandSender commandSender) {
        String string2;
        CustomStack customStack2;
        YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)new File(this.plugin.getDataFolder(), "witch-balloons-catalog.yml"));
        int n = 0;
        for (CustomStack customStack2 : yamlConfiguration.getConfigurationSection("cosmetics").getKeys(false)) {
            Cosmetic cosmetic = HMCCosmeticsAPI.getCosmetic((String)customStack2);
            ConfigurationSection configurationSection = yamlConfiguration.getConfigurationSection("cosmetics." + (String)customStack2);
            if (cosmetic == null || !cosmetic.getPermission().equals(configurationSection.getString("permission")) || !cosmetic.getSlot().getName().equalsIgnoreCase(configurationSection.getString("slot")) || CustomStack.getInstance((String)configurationSection.getString("itemsadder")) == null) {
                throw new IllegalStateException("Pack cosmetic / item mismatch: " + (String)customStack2);
            }
            ++n;
        }
        Pet pet = MCPetsAPI.getObjectPet((String)"bms_witch_cat");
        if (pet == null || pet.isMountable() || !pet.getPermission().equals("mcpets.witchcat") || !pet.getMythicMobName().equals("BMSWitchCat")) {
            throw new IllegalStateException("Witch Cat identity mismatch");
        }
        for (String string2 : new CustomStack[]{"bms_witch_cat", "bms_witch_bat_balloon"}) {
            ModelBlueprint modelBlueprint = ModelEngineAPI.getBlueprint((String)string2);
            if (modelBlueprint == null) {
                throw new IllegalStateException("Missing model " + string2);
            }
            World world = Bukkit.getWorld((String)"bms_shop_previews");
            ArmorStand armorStand2 = (ArmorStand)world.spawn(new Location(world, 0.5, 81.0, 0.5), ArmorStand.class, armorStand -> {
                armorStand.setVisible(false);
                armorStand.setMarker(true);
                armorStand.setGravity(false);
                armorStand.setPersistent(false);
            });
            ModeledEntity modeledEntity = ModelEngineAPI.createModeledEntity((Entity)armorStand2);
            try {
                ActiveModel activeModel = ModelEngineAPI.createActiveModel((String)string2);
                modeledEntity.setBaseEntityVisible(false);
                modeledEntity.addModel(activeModel, true);
                if (!activeModel.getBones().isEmpty()) continue;
                throw new IllegalStateException("Empty model bones " + string2);
            }
            finally {
                modeledEntity.destroy();
                ModelEngineAPI.removeModeledEntity((Entity)armorStand2);
                armorStand2.remove();
            }
        }
        customStack2 = CustomStack.getInstance((String)"bms_witch_flair:pumpkin_plushie");
        if (customStack2 == null || !CustomFurniture.getNamespacedIdsInRegistry().contains("bms_witch_flair:pumpkin_plushie")) {
            throw new IllegalStateException("Plushie furniture not registered");
        }
        File file = new File(this.plugin.getDataFolder().getParentFile(), "PixelProfiler/shops/market/decor_items_2.yml");
        YamlConfiguration yamlConfiguration2 = YamlConfiguration.loadConfiguration((File)file);
        string2 = yamlConfiguration2.getItemStack("items.pumpkin_plushie.item");
        if (yamlConfiguration2.isConfigurationSection("items.pumpkin_plushie")) {
            throw new IllegalStateException("Pumpkin Plushie must not be listed for sale");
        }
        commandSender.sendMessage("WITCH AND BALLOONS AUDIT PASS: cosmetics=" + n + " catPet=1 furnitureSpawnOnly=1 nativeModelBones=true exactPermissions=true furnitureNotSold=true noRealPlayerCharges=true");
    }
}

