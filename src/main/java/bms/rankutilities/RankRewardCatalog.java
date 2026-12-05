package bms.rankutilities;

import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import java.io.File;
import java.util.*;
import java.util.regex.*;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/** Restricts new rank choices using the actual Shard debit in the shop definition. */
final class RankRewardCatalog {
    final RankPlatform platform;
    Map<String,Double> prices=Map.of();List<String> all=List.of();
    static final Pattern DEBIT=Pattern.compile("(?i)\\bpicurrency\\s+take\\s+\\S+\\s+shard\\s+([0-9]+(?:\\.[0-9]+)?)(?:\\s|$)");
    RankRewardCatalog(RankPlatform p){platform=p;}
    static double parseLimit(Object value){
        if(value!=null&&value.toString().equalsIgnoreCase("ALL"))return Double.POSITIVE_INFINITY;
        try{double limit=Double.parseDouble(Objects.toString(value,"ALL"));if(!Double.isFinite(limit)||limit<0)throw new IllegalArgumentException();return limit;}
        catch(RuntimeException error){throw new IllegalArgumentException("rank-cosmetics.price-limit-shards must be ALL or a non-negative number");}
    }
    double limit(){return parseLimit(platform.config.get("rank-cosmetics.price-limit-shards","ALL"));}
    static boolean permits(Double price,double limit){return limit==Double.POSITIVE_INFINITY||(price!=null&&Double.isFinite(price)&&price>=0&&price<limit);}
    static double priceOf(List<String> commands){double total=0;boolean found=false;for(String command:commands){Matcher m=DEBIT.matcher(command);if(m.find()){total+=Double.parseDouble(m.group(1));found=true;}}return found?total:Double.NaN;}
    void reload(){
        limit();Map<String,Double> found=new HashMap<>();File root=new File(platform.plugin.getDataFolder().getParentFile(),"PixelProfiler/shops/market/premiums/cosmetics");
        File[] files=root.listFiles((dir,name)->name.endsWith(".yml"));if(files==null)throw new IllegalStateException("Cosmetic shop folder is unavailable");
        for(File file:files){var cfg=YamlConfiguration.loadConfiguration(file);var items=cfg.getConfigurationSection("items");if(items==null)continue;
            for(String id:items.getKeys(false)){var item=items.getConfigurationSection(id);if(item==null)continue;
                String permission=item.getString("left_click_requirement.requirements.not_already_owned.output");if(permission==null||permission.isBlank())continue;
                double price=priceOf(item.getStringList("left_click_commands"));if(Double.isFinite(price))found.merge(permission.toLowerCase(Locale.ROOT),price,Math::min);
            }
        }
        prices=Map.copyOf(found);
        if(platform.config.getBoolean("rank-cosmetics.include-shop-cosmetics",false)){
            for(var cosmetic:HMCCosmeticsAPI.getAllCosmetics()){
                String permission=cosmetic.getPermission();if(permission==null||!prices.containsKey(permission.toLowerCase(Locale.ROOT)))continue;
                String path="cosmetics."+cosmetic.getId();if(platform.config.isConfigurationSection(path))continue;
                var item=cosmetic.getItem();if(item==null||item.getType().isAir())continue;
                String name=cosmetic.getId().replace('_',' ');var meta=item.getItemMeta();
                if(meta!=null&&meta.displayName()!=null)name=PlainTextComponentSerializer.plainText().serialize(meta.displayName());
                platform.config.set(path+".name","&f"+name);platform.config.set(path+".material",item.getType().name());platform.config.set(path+".permission",permission);
                if(meta!=null&&meta.hasCustomModelData())platform.config.set(path+".model-data",meta.getCustomModelData());
            }
        }
        var section=platform.config.getConfigurationSection("cosmetics");all=section==null?List.of():List.copyOf(section.getKeys(false));
        platform.plugin.getLogger().info("Rank cosmetic catalog: total="+all.size()+", eligible="+eligible().size()+", price limit="+(Double.isInfinite(limit())?"ALL":"strictly below "+limit()+" Shards"));
    }
    List<String> all(){return new ArrayList<>(all);}
    List<String> eligible(){double cutoff=limit();return all.stream().filter(id->{String permission=platform.config.getString("cosmetics."+id+".permission","");return permits(prices.get(permission.toLowerCase(Locale.ROOT)),cutoff);}).toList();}
    boolean canSelect(String id){return eligible().contains(id);}
    void decorate(RankPlatform.Menu menu){
        double cutoff=limit();String rule=Double.isInfinite(cutoff)?"&aAll reward cosmetics":"&eStrictly below &b"+(cutoff==Math.rint(cutoff)?Long.toString((long)cutoff):Double.toString(cutoff))+" Shards";
        menu.inv.setItem(8,platform.item(Material.GOLD_NUGGET,"&bRank Reward Price Limit",List.of(rule,"&7Eligible cosmetics: &f"+eligible().size(),"&7This applies to new choices and replacements.")));
        if(eligible().isEmpty())menu.inv.setItem(22,platform.item(Material.BARRIER,"&eNo cosmetics match this limit",List.of("&7No reward choices have been spent.","&7Your existing selections remain available.")));
    }
    int audit(){
        if(!permits(399.0,400)||permits(400.0,400)||permits(401.0,400)||permits(null,400)||!permits(null,parseLimit("ALL"))||permits(0.0,0)||!permits(249.5,250))throw new IllegalStateException("Strict reward price boundary / ALL / missing-price rule");
        try{parseLimit("invalid");throw new AssertionError("Invalid limit accepted");}catch(IllegalArgumentException expected){}
        if(!Double.isInfinite(parseLimit("all"))||parseLimit(400)!=400)throw new IllegalStateException("Configurable reward limit parsing");
        for(String id:eligible()){String permission=platform.config.getString("cosmetics."+id+".permission");if(!permits(prices.get(permission.toLowerCase(Locale.ROOT)),limit()))throw new IllegalStateException("Filtered cosmetic exceeded price limit");}
        if(priceOf(List.of("[console] picurrency take %player_name% shard 200","[console] picurrency take %player_name% shard 200"))!=400||!Double.isNaN(priceOf(List.of("[message] Nothing charged"))))throw new IllegalStateException("Total Shard debit parsing");
        return 12;
    }
}
