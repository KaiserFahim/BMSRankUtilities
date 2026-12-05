/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import bms.rankutilities.RankPlatform;
import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import com.hibiscusmc.hmccosmetics.cosmetic.Cosmetic;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.meta.ItemMeta;

final class RankRewardCatalog {
    final RankPlatform platform;
    Map<String, Double> prices = Map.of();
    List<String> all = List.of();
    static final Pattern DEBIT = Pattern.compile("(?i)\\bpicurrency\\s+take\\s+\\S+\\s+shard\\s+([0-9]+(?:\\.[0-9]+)?)(?:\\s|$)");

    RankRewardCatalog(RankPlatform rankPlatform) {
        this.platform = rankPlatform;
    }

    static double parseLimit(Object object) {
        if (object != null && object.toString().equalsIgnoreCase("ALL")) {
            return Double.POSITIVE_INFINITY;
        }
        try {
            double d = Double.parseDouble(Objects.toString(object, "ALL"));
            if (!Double.isFinite(d) || d < 0.0) {
                throw new IllegalArgumentException();
            }
            return d;
        }
        catch (RuntimeException runtimeException) {
            throw new IllegalArgumentException("rank-cosmetics.price-limit-shards must be ALL or a non-negative number");
        }
    }

    double limit() {
        return RankRewardCatalog.parseLimit(this.platform.config.get("rank-cosmetics.price-limit-shards", (Object)"ALL"));
    }

    static boolean permits(Double d, double d2) {
        return d2 == Double.POSITIVE_INFINITY || d != null && Double.isFinite(d) && d >= 0.0 && d < d2;
    }

    static double priceOf(List<String> list) {
        double d = 0.0;
        boolean bl = false;
        for (String string : list) {
            Matcher matcher = DEBIT.matcher(string);
            if (!matcher.find()) continue;
            d += Double.parseDouble(matcher.group(1));
            bl = true;
        }
        return bl ? d : Double.NaN;
    }

    void reload() {
        Object object;
        YamlConfiguration yamlConfiguration;
        Object object2;
        this.limit();
        HashMap<String, Double> hashMap = new HashMap<String, Double>();
        File file2 = new File(this.platform.plugin.getDataFolder().getParentFile(), "PixelProfiler/shops/market/premiums/cosmetics");
        File[] fileArray = file2.listFiles((file, string) -> string.endsWith(".yml"));
        if (fileArray == null) {
            throw new IllegalStateException("Cosmetic shop folder is unavailable");
        }
        Object object3 = fileArray;
        int n = ((File[])object3).length;
        for (int i = 0; i < n; ++i) {
            object2 = object3[i];
            yamlConfiguration = YamlConfiguration.loadConfiguration((File)object2);
            object = yamlConfiguration.getConfigurationSection("items");
            if (object == null) continue;
            for (String string2 : object.getKeys(false)) {
                double d;
                String string3;
                ConfigurationSection configurationSection = object.getConfigurationSection(string2);
                if (configurationSection == null || (string3 = configurationSection.getString("left_click_requirement.requirements.not_already_owned.output")) == null || string3.isBlank() || !Double.isFinite(d = RankRewardCatalog.priceOf(configurationSection.getStringList("left_click_commands")))) continue;
                hashMap.merge(string3.toLowerCase(Locale.ROOT), d, Math::min);
            }
        }
        this.prices = Map.copyOf(hashMap);
        if (this.platform.config.getBoolean("rank-cosmetics.include-shop-cosmetics", false)) {
            object3 = HMCCosmeticsAPI.getAllCosmetics().iterator();
            while (object3.hasNext()) {
                Cosmetic cosmetic = (Cosmetic)object3.next();
                String string4 = cosmetic.getPermission();
                if (string4 == null || !this.prices.containsKey(string4.toLowerCase(Locale.ROOT)) || this.platform.config.isConfigurationSection((String)(object2 = "cosmetics." + cosmetic.getId())) || (yamlConfiguration = cosmetic.getItem()) == null || yamlConfiguration.getType().isAir()) continue;
                object = cosmetic.getId().replace('_', ' ');
                ItemMeta itemMeta = yamlConfiguration.getItemMeta();
                if (itemMeta != null && itemMeta.displayName() != null) {
                    object = PlainTextComponentSerializer.plainText().serialize(itemMeta.displayName());
                }
                this.platform.config.set((String)object2 + ".name", (Object)("&f" + (String)object));
                this.platform.config.set((String)object2 + ".material", (Object)yamlConfiguration.getType().name());
                this.platform.config.set((String)object2 + ".permission", (Object)string4);
                if (itemMeta == null || !itemMeta.hasCustomModelData()) continue;
                this.platform.config.set((String)object2 + ".model-data", (Object)itemMeta.getCustomModelData());
            }
        }
        this.all = (object3 = this.platform.config.getConfigurationSection("cosmetics")) == null ? List.of() : List.copyOf(object3.getKeys(false));
        this.platform.plugin.getLogger().info("Rank cosmetic catalog: total=" + this.all.size() + ", eligible=" + this.eligible().size() + ", price limit=" + (String)(Double.isInfinite(this.limit()) ? "ALL" : "strictly below " + this.limit() + " Shards"));
    }

    List<String> all() {
        return new ArrayList<String>(this.all);
    }

    List<String> eligible() {
        double d = this.limit();
        return this.all.stream().filter(string -> {
            String string2 = this.platform.config.getString("cosmetics." + string + ".permission", "");
            return RankRewardCatalog.permits(this.prices.get(string2.toLowerCase(Locale.ROOT)), d);
        }).toList();
    }

    boolean canSelect(String string) {
        return this.eligible().contains(string);
    }

    void decorate(RankPlatform.Menu menu) {
        double d = this.limit();
        String string = Double.isInfinite(d) ? "&aAll reward cosmetics" : "&eStrictly below &b" + (d == Math.rint(d) ? Long.toString((long)d) : Double.toString(d)) + " Shards";
        menu.inv.setItem(8, this.platform.item(Material.GOLD_NUGGET, "&bRank Reward Price Limit", List.of(string, "&7Eligible cosmetics: &f" + this.eligible().size(), "&7This applies to new choices and replacements.")));
        if (this.eligible().isEmpty()) {
            menu.inv.setItem(22, this.platform.item(Material.BARRIER, "&eNo cosmetics match this limit", List.of("&7No reward choices have been spent.", "&7Your existing selections remain available.")));
        }
    }

    int audit() {
        if (!RankRewardCatalog.permits(399.0, 400.0) || RankRewardCatalog.permits(400.0, 400.0) || RankRewardCatalog.permits(401.0, 400.0) || RankRewardCatalog.permits(null, 400.0) || !RankRewardCatalog.permits(null, RankRewardCatalog.parseLimit("ALL")) || RankRewardCatalog.permits(0.0, 0.0) || !RankRewardCatalog.permits(249.5, 250.0)) {
            throw new IllegalStateException("Strict reward price boundary / ALL / missing-price rule");
        }
        try {
            RankRewardCatalog.parseLimit("invalid");
            throw new AssertionError((Object)"Invalid limit accepted");
        }
        catch (IllegalArgumentException illegalArgumentException) {
            if (!Double.isInfinite(RankRewardCatalog.parseLimit("all")) || RankRewardCatalog.parseLimit(400) != 400.0) {
                throw new IllegalStateException("Configurable reward limit parsing");
            }
            for (String string : this.eligible()) {
                String string2 = this.platform.config.getString("cosmetics." + string + ".permission");
                if (RankRewardCatalog.permits(this.prices.get(string2.toLowerCase(Locale.ROOT)), this.limit())) continue;
                throw new IllegalStateException("Filtered cosmetic exceeded price limit");
            }
            if (RankRewardCatalog.priceOf(List.of("[console] picurrency take %player_name% shard 200", "[console] picurrency take %player_name% shard 200")) != 400.0 || !Double.isNaN(RankRewardCatalog.priceOf(List.of("[message] Nothing charged")))) {
                throw new IllegalStateException("Total Shard debit parsing");
            }
            return 12;
        }
    }
}

