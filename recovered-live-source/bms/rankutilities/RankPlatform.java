/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import bms.rankutilities.RankBattlePassHub;
import bms.rankutilities.RankCosmeticIcons;
import bms.rankutilities.RankCosmetics;
import bms.rankutilities.RankSettings;
import com.earth2me.essentials.Essentials;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.io.File;
import java.io.IOException;
import java.lang.invoke.CallSite;
import java.lang.reflect.Proxy;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.InheritanceNode;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.illustro.pixelprofile.PixelProfiler;
import org.illustro.pixelprofile.afk.AfkManager;
import org.illustro.pixelprofile.currency.CurrencyManager;
import org.illustro.pixelprofile.kits.Kit;
import org.illustro.pixelprofile.kits.KitManager;
import org.illustro.pixelprofile.statics;

final class RankPlatform
implements Listener,
CommandExecutor {
    static final List<String> RANKS = List.of("abyss", "celestial", "eternal", "booster", "youtuber");
    static final int[] RANK_SLOTS = new int[]{11, 13, 15, 29, 33};
    final JavaPlugin plugin;
    final PixelProfiler pixel;
    final CurrencyManager currency;
    final Essentials essentials;
    final Economy economy;
    final YamlConfiguration config;
    YamlConfiguration data;
    final Map<UUID, String> timerStatus = new HashMap<UUID, String>();
    final Map<UUID, Long> activity = new ConcurrentHashMap<UUID, Long>();
    final Map<UUID, Long> clicks = new HashMap<UUID, Long>();
    final Set<UUID> busy = new HashSet<UUID>();
    final Map<String, Boolean> receiptPlans = new HashMap<String, Boolean>();
    RankCosmetics benefits;
    KitManager kits;
    boolean dirty;
    long previousTick = System.nanoTime();
    AfkManager afk;

    RankPlatform(JavaPlugin javaPlugin) {
        File[] fileArray;
        this.plugin = javaPlugin;
        this.pixel = (PixelProfiler)Bukkit.getPluginManager().getPlugin("PixelProfiler");
        try {
            fileArray = PixelProfiler.class.getDeclaredField("currencyManager");
            fileArray.setAccessible(true);
            this.currency = (CurrencyManager)fileArray.get(this.pixel);
        }
        catch (Exception exception) {
            throw new IllegalStateException("Cannot connect native Shards wallet", exception);
        }
        this.essentials = (Essentials)Bukkit.getPluginManager().getPlugin("Essentials");
        this.economy = (Economy)Objects.requireNonNull(Bukkit.getServicesManager().getRegistration(Economy.class)).getProvider();
        this.config = YamlConfiguration.loadConfiguration((File)new File(javaPlugin.getDataFolder(), "platform.yml"));
        this.data = YamlConfiguration.loadConfiguration((File)new File(javaPlugin.getDataFolder(), "platform-data.yml"));
        fileArray = new File(javaPlugin.getDataFolder(), "receipts").listFiles((file, string) -> string.endsWith(".yml"));
        if (fileArray != null) {
            Arrays.sort(fileArray, Comparator.comparingLong(File::lastModified));
            for (File file2 : fileArray) {
                YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)file2);
                if (!"purchase".equals(yamlConfiguration.getString("transaction.kind")) || !"COMPLETE".equals(yamlConfiguration.getString("transaction.state"))) continue;
                this.receiptPlans.put(yamlConfiguration.getString("transaction.player") + ":" + yamlConfiguration.getString("transaction.rank"), yamlConfiguration.getBoolean("transaction.seasonal"));
            }
        }
    }

    void start() {
        this.benefits = new RankCosmetics(this);
        this.benefits.validate();
        if (this.config.getConfigurationSection("daily") == null || this.config.getConfigurationSection("ranks") == null) {
            throw new IllegalStateException("platform.yml is missing");
        }
        for (String string : List.of("ranks", "rankrewards", "daily", "bmsrankshop")) {
            this.plugin.getCommand(string).setExecutor((CommandExecutor)this);
        }
        this.claimCommand("daily");
        this.claimCommand("ranks");
        try {
            this.kits = statics.getKitManager();
        }
        catch (Exception exception) {
            throw new IllegalStateException("Cannot connect rank kit previews to PixelProfiler", exception);
        }
        Bukkit.getPluginManager().registerEvents((Listener)this, (Plugin)this.plugin);
        for (String string : HandlerList.getRegisteredListeners((Plugin)this.pixel)) {
            AfkManager afkManager;
            Listener listener = string.getListener();
            if (!(listener instanceof AfkManager)) continue;
            this.afk = afkManager = (AfkManager)listener;
            break;
        }
        Bukkit.getScheduler().runTaskTimer((Plugin)this.plugin, this::tick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer((Plugin)this.plugin, () -> {
            this.save();
            for (Player player : Bukkit.getOnlinePlayers()) {
                this.entitlement(player);
            }
        }, 100L, 100L);
        this.plugin.getLogger().info("Five-rank platform and repeatable 30-day active-play rewards ready; timezone Asia/Dhaka.");
    }

    void claimCommand(String string) {
        CommandMap commandMap = Bukkit.getCommandMap();
        PluginCommand pluginCommand = this.plugin.getCommand(string);
        commandMap.getKnownCommands().put(string, pluginCommand);
    }

    static String rewardDate(Instant instant, ZoneId zoneId, int n) {
        return instant.atZone(zoneId).minusHours(n).toLocalDate().toString();
    }

    String today() {
        return RankPlatform.rewardDate(Instant.now(), ZoneId.of(this.config.getString("timezone", "Asia/Dhaka")), this.config.getInt("daily-reset-hour", 6));
    }

    static boolean claimedPeriod(String string, String string2) {
        return string != null && !string.isBlank() && string.compareTo(string2) >= 0;
    }

    String root(UUID uUID) {
        return "players." + String.valueOf(uUID);
    }

    String c(String string) {
        return ChatColor.translateAlternateColorCodes((char)'&', (String)string);
    }

    ConfigurationSection rank(String string) {
        return Objects.requireNonNull(this.config.getConfigurationSection("ranks." + string));
    }

    void message(Player player, String string) {
        player.sendMessage(this.c(string));
    }

    void touch(Player player) {
        this.activity.put(player.getUniqueId(), System.nanoTime());
    }

    static boolean countable(boolean bl, boolean bl2, boolean bl3, long l, long l2) {
        return !bl && bl2 && bl3 && l <= 120000000000L && l2 > 0L && l2 <= 5000000000L;
    }

    static double migratedSeconds(double d, int n, boolean bl, int n2) {
        return n < 2 && bl ? 0.0 : Math.max(0.0, Math.min((double)n2, d));
    }

    void normalizeTimer(UUID uUID) {
        String string = this.root(uUID);
        int n = this.data.getInt(string + ".timer-version");
        boolean bl = this.data.getString(string + ".last") != null && Objects.equals(this.data.getString(string + ".date"), this.data.getString(string + ".last"));
        double d = this.data.getDouble(string + ".seconds");
        double d2 = RankPlatform.migratedSeconds(d, n, bl, this.requiredSeconds());
        if (n < 2 || d != d2) {
            this.data.set(string + ".seconds", (Object)d2);
            this.data.set(string + ".timer-version", (Object)2);
            this.dirty = true;
        }
    }

    void tick() {
        long l = System.nanoTime();
        long l2 = l - this.previousTick;
        this.previousTick = l;
        for (Player player : Bukkit.getOnlinePlayers()) {
            InventoryHolder inventoryHolder;
            UUID uUID = player.getUniqueId();
            String string = this.root(uUID);
            String string2 = this.today();
            this.normalizeTimer(uUID);
            if (!string2.equals(this.data.getString(string + ".date"))) {
                this.data.set(string + ".date", (Object)string2);
                this.dirty = true;
            }
            boolean bl = this.essentials.getUser(player).isAfk() || this.afk != null && this.afk.isAfk(uUID.toString());
            boolean bl2 = player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE;
            this.activity.putIfAbsent(uUID, l);
            long l3 = l - this.activity.get(uUID);
            boolean bl3 = RankPlatform.claimedPeriod(this.data.getString(string + ".last"), string2);
            String string3 = bl3 ? "Claimed today \u2014 resumes at 6am" : (bl ? "Paused: AFK status" : (!bl2 ? "Paused: switch to Survival / Adventure" : (player.isDead() ? "Paused: respawn to continue" : (l3 > 120000000000L ? "Paused: idle \u2014 move or interact" : (l2 > 5000000000L ? "Paused: server catching up" : "Counting active play")))));
            this.timerStatus.put(uUID, string3);
            if (!bl3 && RankPlatform.countable(bl, !player.isDead(), bl2, l3, l2)) {
                double d = Math.min((double)this.requiredSeconds(), this.data.getDouble(string + ".seconds") + (double)l2 / 1.0E9);
                this.data.set(string + ".seconds", (Object)d);
                this.dirty = true;
            }
            if (!((inventoryHolder = player.getOpenInventory().getTopInventory().getHolder()) instanceof Menu)) continue;
            Menu menu = (Menu)inventoryHolder;
            if (!menu.kind.equals("daily")) continue;
            this.renderDaily(player, menu, true);
        }
    }

    @EventHandler(ignoreCancelled=true)
    public void move(PlayerMoveEvent playerMoveEvent) {
        if (playerMoveEvent.getTo() != null && (playerMoveEvent.getFrom().getWorld() != playerMoveEvent.getTo().getWorld() || playerMoveEvent.getFrom().distanceSquared(playerMoveEvent.getTo()) > 1.0E-6 || (double)Math.abs(playerMoveEvent.getFrom().getYaw() - playerMoveEvent.getTo().getYaw()) > 0.01 || (double)Math.abs(playerMoveEvent.getFrom().getPitch() - playerMoveEvent.getTo().getPitch()) > 0.01)) {
            this.touch(playerMoveEvent.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled=true)
    public void interact(PlayerInteractEvent playerInteractEvent) {
        this.touch(playerInteractEvent.getPlayer());
    }

    @EventHandler
    public void joined(PlayerJoinEvent playerJoinEvent) {
        this.touch(playerJoinEvent.getPlayer());
        Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> {
            if (playerJoinEvent.getPlayer().isOnline()) {
                this.entitlement(playerJoinEvent.getPlayer());
            }
        });
    }

    @EventHandler
    public void quit(PlayerQuitEvent playerQuitEvent) {
        this.activity.remove(playerQuitEvent.getPlayer().getUniqueId());
        this.clicks.remove(playerQuitEvent.getPlayer().getUniqueId());
        this.timerStatus.remove(playerQuitEvent.getPlayer().getUniqueId());
        this.save();
    }

    @EventHandler
    public void inventoryActivity(InventoryClickEvent inventoryClickEvent) {
        HumanEntity humanEntity = inventoryClickEvent.getWhoClicked();
        if (humanEntity instanceof Player) {
            Player player = (Player)humanEntity;
            this.touch(player);
        }
    }

    @EventHandler
    public void inventoryDragActivity(InventoryDragEvent inventoryDragEvent) {
        HumanEntity humanEntity = inventoryDragEvent.getWhoClicked();
        if (humanEntity instanceof Player) {
            Player player = (Player)humanEntity;
            this.touch(player);
        }
    }

    @EventHandler(ignoreCancelled=true)
    public void blockActivity(BlockBreakEvent blockBreakEvent) {
        this.touch(blockBreakEvent.getPlayer());
    }

    @EventHandler(ignoreCancelled=true)
    public void placeActivity(BlockPlaceEvent blockPlaceEvent) {
        this.touch(blockPlaceEvent.getPlayer());
    }

    @EventHandler(ignoreCancelled=true)
    public void combatActivity(EntityDamageByEntityEvent entityDamageByEntityEvent) {
        Entity entity = entityDamageByEntityEvent.getDamager();
        if (entity instanceof Player) {
            Player player = (Player)entity;
            this.touch(player);
        }
    }

    Menu menu(Player player, String string, String string2, boolean bl, int n, int n2, String string3) {
        Menu menu = new Menu(player, string, string2, bl, n);
        menu.inv = Bukkit.createInventory((InventoryHolder)menu, (int)n2, (String)this.c(string3));
        ItemStack itemStack = RankSettings.item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < n2; ++i) {
            menu.inv.setItem(i, itemStack);
        }
        return menu;
    }

    ItemStack item(Material material, String string, List<String> list) {
        ItemStack itemStack = RankSettings.item(material, this.c(string), list.stream().map(this::c).toList());
        ItemMeta itemMeta = itemStack.getItemMeta();
        itemMeta.addItemFlags(new ItemFlag[]{ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS});
        itemStack.setItemMeta(itemMeta);
        if (material.name().endsWith("BUNDLE")) {
            itemStack.setData(DataComponentTypes.TOOLTIP_DISPLAY, (Object)((TooltipDisplay)TooltipDisplay.tooltipDisplay().addHiddenComponents(new DataComponentType[]{DataComponentTypes.BUNDLE_CONTENTS}).build()));
        }
        return itemStack;
    }

    void showRanks(Player player, boolean bl) {
        this.entitlement(player);
        ActiveRank activeRank = this.activeRank(player);
        Menu menu = this.menu(player, "ranks", "", bl, 0, 54, "&8Rank & Battle Pass Perks");
        menu.inv.setItem(4, this.item(Material.NETHER_STAR, "&bRanks", List.of("&7Shards: &b" + Math.round(this.currency.get(player, "shard")), "&7Select a rank to inspect its perks.")));
        menu.inv.setItem(2, this.item(Material.CLOCK, "&bMonthly", List.of(!bl ? "&aSelected" : "&eClick to select")));
        menu.inv.setItem(6, this.item(Material.AMETHYST_SHARD, "&dSeasonal", List.of(bl ? "&aSelected" : "&eClick to select")));
        for (int i = 0; i < RANKS.size(); ++i) {
            String string = RANKS.get(i);
            ConfigurationSection configurationSection = this.rank(string);
            ArrayList<String> arrayList = new ArrayList<String>();
            Quote quote = configurationSection.getBoolean("purchasable") ? this.quote(string, bl, activeRank) : null;
            String string2 = configurationSection.getString("badge", configurationSection.getString("name"));
            arrayList.add("&7Prefix: &f" + string2);
            arrayList.add("&7Discord role: &f" + configurationSection.getString("discord-role-name", configurationSection.getString("name")));
            arrayList.add("&7Homes: &f1 free &8| &7Maximum: &f" + configurationSection.getInt("homes"));
            arrayList.add("&7Extra home slots: &f10,000 money each");
            arrayList.add("&7Vaults: &f" + configurationSection.getInt("vaults"));
            arrayList.add("&7Auction slots: &f" + configurationSection.getInt("auction") + " &8| &7Orders: &f" + configurationSection.getInt("orders"));
            arrayList.add("&7Job limit: &f" + configurationSection.getInt("jobs"));
            if (configurationSection.getInt("warps") > 0) {
                arrayList.add("&7Player warps: &f" + configurationSection.getInt("warps"));
            }
            arrayList.add("&7Teleport delay: &f" + configurationSection.getInt("delay") + "s");
            if (configurationSection.getInt("job-boost") > 0) {
                arrayList.add("&7Job income & job XP: &a+" + configurationSection.getInt("job-boost") + "%");
            }
            if (string.equals("eternal")) {
                arrayList.add("&7Minecraft XP: &a+30%");
                arrayList.add("&8Extra enchanting and anvil experience.");
            }
            if (configurationSection.getInt("gifts") > 0) {
                arrayList.add("&7Included cosmetic choices: &d" + configurationSection.getInt("gifts"));
                arrayList.add(this.benefits.mode(string) == RankCosmetics.Mode.RANK_LINKED ? "&eNew cosmetic choices require this rank." : "&aNew cosmetic choices stay permanently.");
            }
            if (configurationSection.getBoolean("purchasable") && quote.allowed() && quote.renewal()) {
                arrayList.add("&7Renewal keeps your cosmetic selections.");
                arrayList.add("&8One-time purchase bonuses are not repeated.");
            } else if (configurationSection.getBoolean("purchasable")) {
                int n;
                boolean bl2 = quote.allowed() && quote.upgrade();
                String string3 = bl2 ? "Additional " : "";
                UUID uUID = player.getUniqueId();
                arrayList.add("&7" + (bl2 ? "Additional claim blocks" : "Bonus claim blocks") + ": &f" + (bl2 ? this.bonusDifference(quote, bl ? "seasonal-claims" : "monthly-claims", uUID) : configurationSection.getInt(bl ? "seasonal-claims" : "monthly-claims")));
                int n2 = n = bl ? 4 : 1;
                if (configurationSection.getInt("umbral") > 0) {
                    arrayList.add("&7" + string3 + "Umbral Forge keys: &f" + (bl2 ? this.bonusDifference(quote, "umbral", uUID) : configurationSection.getInt("umbral")) * n);
                }
                if (configurationSection.getInt("wyrmrest") > 0) {
                    arrayList.add("&7" + string3 + "Wyrmrest keys: &f" + (bl2 ? this.bonusDifference(quote, "wyrmrest", uUID) : configurationSection.getInt("wyrmrest")) * n);
                }
            } else if (configurationSection.getInt("claim-bonus") > 0) {
                arrayList.add("&7Starting claim allowance: &f" + configurationSection.getInt("claim-total") + " total");
            }
            arrayList.add(" ");
            arrayList.add("&7Command access:");
            for (String string3 : configurationSection.getStringList("commands")) {
                arrayList.add("&a" + string3);
            }
            if (i < 3) {
                arrayList.add("&7No TPA cooldown");
            }
            if (string.equals("celestial") || string.equals("eternal")) {
                arrayList.add("&7No RTP cooldown");
            }
            arrayList.add(" ");
            if (configurationSection.getBoolean("purchasable")) {
                if (!quote.allowed()) {
                    arrayList.add("&8" + quote.reason());
                } else {
                    arrayList.add("&7" + (quote.renewal() ? "Renewal cost: &b" : (quote.upgrade() ? "Upgrade cost: &b" : "Price: &b")) + quote.price() + " Shards");
                    if (quote.upgrade()) {
                        arrayList.add("&7From: &f" + this.rank(quote.source()).getString("name"));
                        arrayList.add("&7Keeps your current expiry date.");
                        arrayList.add("&8Only the additional purchase bonuses are granted.");
                    }
                    if (quote.renewal()) {
                        arrayList.add("&7Adds &f" + this.termDays(string, bl) + " days &7to your existing expiry.");
                        arrayList.add("&7New expiry: &a" + this.expiryLabel(this.resultingExpiry(quote, Instant.now())));
                    }
                    arrayList.add(quote.renewal() ? "&eLeft-click to renew" : (quote.upgrade() ? "&eLeft-click to upgrade" : "&eLeft-click to purchase"));
                }
            } else {
                arrayList.add("&6" + configurationSection.getString("note"));
            }
            arrayList.add("&bRight-click to preview items and rewards");
            menu.inv.setItem(RANK_SLOTS[i], this.item(Material.valueOf((String)configurationSection.getString("icon")), "&f" + string2 + " &7" + configurationSection.getString("name"), arrayList));
        }
        menu.inv.setItem(48, this.item(Material.CHEST, "&dFree Cosmetic Choices", List.of("&7Available choices: &f" + this.benefits.available(player), "&7No Shards needed.", "&eClick to choose")));
        if (activeRank != null && activeRank.expiry() != null) {
            menu.inv.setItem(46, this.item(Material.CLOCK, "&aRenew Current Rank", List.of("&f" + this.rank(activeRank.id()).getString("name") + " \u2014 " + (activeRank.seasonal() ? "Seasonal" : "Monthly"), "&7Price: &b" + this.rank(activeRank.id()).getInt(activeRank.seasonal() ? "seasonal-price" : "monthly-price") + " Shards", "&7Adds " + this.termDays(activeRank.id(), activeRank.seasonal()) + " days to the remaining time.", "&7Keeps your rank cosmetic selections.", "&eClick to review renewal")));
        }
        menu.inv.setItem(50, this.item(Material.CLOCK, "&eDaily Rewards", List.of("&7Play 120 active minutes to claim the next day.", "&eClick to open")));
        player.openInventory(menu.inv);
        RankBattlePassHub.decorate(menu.inv);
    }

    void preview(Player player, String string, boolean bl) {
        int n;
        Kit kit;
        ConfigurationSection configurationSection = this.rank(string);
        Menu menu = this.menu(player, "preview", string, bl, 0, 54, "&8" + configurationSection.getString("name") + " Rewards");
        if (configurationSection.contains("kit")) {
            kit = this.kits.kit(configurationSection.getString("kit"));
            if (kit == null) {
                this.message(player, "&cRank kit is unavailable. Please contact staff.");
                return;
            }
            n = 10;
            for (ItemStack itemStack : kit.items.values()) {
                if (n > 43) break;
                menu.inv.setItem(n, itemStack.clone());
                if (++n % 9 != 8) continue;
                n += 2;
            }
            menu.inv.setItem(45, this.item(Material.CHEST, "&eClaim Rank Kit", List.of("&7Requires this rank. Once every 30 days.", "&eClick to claim")));
        }
        kit = new ArrayList();
        if (configurationSection.getBoolean("purchasable")) {
            n = bl ? 4 : 1;
            kit.add("&7Claim blocks: &f" + configurationSection.getInt(bl ? "seasonal-claims" : "monthly-claims"));
            if (configurationSection.getInt("umbral") > 0) {
                kit.add("&7Umbral Forge keys: &f" + configurationSection.getInt("umbral") * n);
            }
            if (configurationSection.getInt("wyrmrest") > 0) {
                kit.add("&7Wyrmrest keys: &f" + configurationSection.getInt("wyrmrest") * n);
            }
        } else {
            kit.add("&7" + configurationSection.getString("note"));
            if (configurationSection.getInt("claim-bonus") > 0) {
                kit.add("&7Starting claim allowance: &f" + configurationSection.getInt("claim-total") + " total");
            }
        }
        if (!configurationSection.contains("kit")) {
            kit.add("&7No equipment kit included.");
        }
        kit.add("&7Free cosmetic choices: &f" + configurationSection.getInt("gifts"));
        kit.add("&8Preview only \u2014 these icons cannot be taken.");
        menu.inv.setItem(4, this.item(Material.BOOK, "&dIncluded Rewards", (List<String>)kit));
        menu.inv.setItem(49, this.item(Material.ARROW, "&cBack", List.of()));
        player.openInventory(menu.inv);
    }

    int day(UUID uUID) {
        return this.data.getInt(this.root(uUID) + ".next", 1);
    }

    static int following(int n) {
        return n == 30 ? 1 : n + 1;
    }

    boolean eligible(int n, int n2, String string, String string2, double d, boolean bl) {
        return n == n2 && !RankPlatform.claimedPeriod(string, string2) && d >= (double)this.requiredSeconds() && !bl;
    }

    int requiredSeconds() {
        return Math.max(1, this.config.getInt("active-seconds-required", 7200));
    }

    boolean pending(UUID uUID) {
        return this.data.contains(this.root(uUID) + ".pending") || this.busy.contains(uUID);
    }

    void daily(Player player) {
        Menu menu = this.menu(player, "daily", "", false, 0, 54, "&8Daily Rewards");
        this.renderDaily(player, menu);
        player.openInventory(menu.inv);
    }

    int daySlot(int n) {
        return 10 + (n - 1) / 6 * 9 + (n - 1) % 6;
    }

    int dayAt(int n) {
        for (int i = 1; i <= 30; ++i) {
            if (this.daySlot(i) != n) continue;
            return i;
        }
        return -1;
    }

    List<ItemStack> rewardItems(int n) {
        ArrayList<ItemStack> arrayList = new ArrayList<ItemStack>();
        for (Map map : this.config.getMapList("daily." + n + ".items")) {
            arrayList.add(new ItemStack(Material.valueOf((String)map.get("material").toString()), ((Number)map.get("amount")).intValue()));
        }
        return arrayList;
    }

    void renderDaily(Player player, Menu menu) {
        this.renderDaily(player, menu, false);
    }

    void renderDaily(Player player, Menu menu, boolean bl) {
        UUID uUID = player.getUniqueId();
        this.normalizeTimer(uUID);
        int n = this.day(uUID);
        String string = this.root(uUID);
        String string2 = this.today();
        boolean bl2 = RankPlatform.claimedPeriod(this.data.getString(string + ".last"), string2);
        double d = this.data.getDouble(string + ".seconds");
        for (int i = 1; i <= 30; ++i) {
            Object object;
            if (bl && i != n) continue;
            ConfigurationSection configurationSection = this.config.getConfigurationSection("daily." + i);
            List<String> list = this.rewardLore(i);
            Material material = Material.PURPLE_SHULKER_BOX;
            boolean bl3 = i < n || bl2 && n == 1;
            Object object2 = object = configurationSection.getBoolean("milestone") ? "&d&lDay " + i + " &7| &dMilestone" : "&b&lDay " + i;
            if (i == 30) {
                object = "&6&lDay 30 &7| &6Grand Finale";
            }
            list.add(" ");
            if (i == n && !bl2) {
                long l = (long)Math.ceil(Math.max(0.0, (double)this.requiredSeconds() - d));
                if (this.pending(uUID)) {
                    material = Material.PURPLE_SHULKER_BOX;
                    list.add("&6Delivery pending \u2014 contact staff if it persists.");
                } else if (l == 0L) {
                    material = Material.LIME_SHULKER_BOX;
                    object = "&a&lDay " + i + " &7| &aReady to Claim";
                    list.add("&a&lCLICK TO CLAIM");
                } else {
                    object = "&e&lDay " + i + " &7| &eYour Next Reward";
                    list.add("&ePlaytime left: &f" + this.remaining(l));
                    list.add("&7Active play: &f" + (int)(d / 60.0) + " / " + this.requiredSeconds() / 60 + " minutes");
                }
            } else if (i < n || bl2 && n == 1) {
                material = Material.PURPLE_SHULKER_BOX;
                object = "&aDay " + i + " &7| &aClaimed";
                list.add("&aAlready claimed in this cycle.");
            } else {
                list.add(bl2 && i == n ? "&eYour next reward \u2014 return after the 6am reset." : "&8Claim the earlier rewards to reach this day.");
            }
            ItemStack itemStack = this.item(material, (String)object, list);
            itemStack.setAmount(i);
            if (configurationSection.getBoolean("milestone") && !bl3) {
                ItemMeta itemMeta = itemStack.getItemMeta();
                itemMeta.setEnchantmentGlintOverride(Boolean.valueOf(true));
                itemStack.setItemMeta(itemMeta);
            }
            menu.inv.setItem(this.daySlot(i), itemStack);
        }
        long l = (long)Math.ceil(Math.max(0.0, (double)this.requiredSeconds() - d));
        boolean bl4 = !bl2 && !this.pending(uUID) && l == 0L;
        menu.inv.setItem(2, this.item(bl4 ? Material.LIME_SHULKER_BOX : Material.CLOCK, bl4 ? "&a&lClaim Day " + n : "&e&lNext Reward: Day " + n, List.of(bl2 ? "&aToday's reward is claimed." : (bl4 ? "&aYour reward is ready. Click to claim!" : "&7Active play left: &e" + this.remaining(l)), "&7Resets at 6am Bangladesh time.", "&7One reward per day. Your progress is saved.")));
        int n2 = (int)Math.min(20.0, d / (double)this.requiredSeconds() * 20.0);
        menu.inv.setItem(4, this.item(Material.EXPERIENCE_BOTTLE, "&b&lReward Playtime", List.of("&a" + "\u258c".repeat(n2) + "&8" + "\u258c".repeat(20 - n2), "&7Active play: &f" + (int)Math.min((double)(this.requiredSeconds() / 60), d / 60.0) + " / " + this.requiredSeconds() / 60 + " minutes", "&7AFK time does not count.", "&e" + this.timerStatus.getOrDefault(uUID, "Move or interact to start counting"), bl2 ? "&aClaimed today. Resets at 6am Bangladesh time." : "&7Complete the bar to unlock Day " + n)));
        if (!bl) {
            List<String> list = this.rewardLore(30);
            list.add(" ");
            list.add("&7Finish the cycle to collect these rewards.");
            menu.inv.setItem(6, this.item(Material.CHEST, "&6&lThe Day 30 Finale", list));
            menu.inv.setItem(16, this.item(Material.LIME_SHULKER_BOX, "&aReady", List.of("&7Green boxes are ready to claim.", "&7Click the reward or the claim button.")));
            menu.inv.setItem(25, this.item(Material.CLOCK, "&eIn Progress", List.of("&7Your next reward shows the playtime left.", "&7Play actively to fill today's bar.")));
            menu.inv.setItem(34, this.item(Material.PURPLE_SHULKER_BOX, "&dUnavailable", List.of("&7Purple boxes are not available yet.", "&7Hover to see the reward and its requirement.")));
            menu.inv.setItem(43, this.item(Material.AMETHYST_SHARD, "&dMilestones", List.of("&7Days &d7&7, &d14&7, &d21 &7and &630", "&7Checkpoints with upgraded supplies.", "&7Look for the glowing reward icons.")));
            menu.inv.setItem(52, this.item(Material.BOOK, "&bHow It Works", List.of("&7120 active minutes unlock one daily reward.", "&7Missing a day never skips or resets a reward.", "&7Your next visit continues from the same day.", "&7After Day 30, a new cycle starts.", "&7Shards rise from &b1 &7to &b30 &7each cycle.")));
            menu.inv.setItem(45, this.item(Material.ARROW, "&bRank Menu", List.of("&7View ranks, perks and cosmetic choices.")));
            menu.inv.setItem(53, this.item(Material.BARRIER, "&cClose", List.of()));
        }
    }

    String remaining(long l) {
        return l >= 3600L ? l / 3600L + "h " + l % 3600L / 60L + "m " + l % 60L + "s" : l / 60L + "m " + l % 60L + "s";
    }

    List<String> rewardLore(int n) {
        ConfigurationSection configurationSection = this.config.getConfigurationSection("daily." + n);
        ArrayList<String> arrayList = new ArrayList<String>();
        arrayList.add("&6&lREWARDS");
        arrayList.add("&8\u2022 &a$" + String.format(Locale.US, "%,d", configurationSection.getInt("money")) + " &7Money");
        arrayList.add("&8\u2022 &b" + configurationSection.getInt("shards") + " Shards");
        arrayList.add("&8\u2022 &e" + configurationSection.getInt("claims") + " Claim Blocks");
        for (ItemStack object : this.rewardItems(n)) {
            arrayList.add("&8\u2022 &f" + object.getAmount() + "x " + this.nice(object.getType().name()));
        }
        ConfigurationSection configurationSection2 = configurationSection.getConfigurationSection("keys");
        if (configurationSection2 != null) {
            for (String string : configurationSection2.getKeys(false)) {
                arrayList.add("&8\u2022 &d" + configurationSection2.getInt(string) + "x " + configurationSection.getString("key-names." + string, string));
            }
        }
        return arrayList;
    }

    String nice(String string) {
        StringJoiner stringJoiner = new StringJoiner(" ");
        for (String string2 : string.toLowerCase(Locale.ROOT).split("_")) {
            stringJoiner.add(Character.toUpperCase(string2.charAt(0)) + string2.substring(1));
        }
        return stringJoiner.toString();
    }

    boolean fits(Player player, List<ItemStack> list) {
        ItemStack[] itemStackArray = (ItemStack[])Arrays.stream(player.getInventory().getStorageContents()).map(itemStack -> itemStack == null ? null : itemStack.clone()).toArray(ItemStack[]::new);
        for (ItemStack itemStack2 : list) {
            int n = itemStack2.getAmount();
            for (ItemStack itemStack3 : itemStackArray) {
                if (itemStack3 == null || !itemStack3.isSimilar(itemStack2)) continue;
                int n2 = Math.min(n, itemStack3.getMaxStackSize() - itemStack3.getAmount());
                itemStack3.setAmount(itemStack3.getAmount() + n2);
                n -= n2;
            }
            for (int i = 0; i < itemStackArray.length && n > 0; ++i) {
                if (itemStackArray[i] != null && !itemStackArray[i].getType().isAir()) continue;
                itemStackArray[i] = itemStack2.clone();
                int n3 = Math.min(n, itemStack2.getMaxStackSize());
                itemStackArray[i].setAmount(n3);
                n -= n3;
            }
            if (n <= 0) continue;
            return false;
        }
        return true;
    }

    String reserve(Player player, String string, String string2, boolean bl) {
        UUID uUID = player.getUniqueId();
        if (this.pending(uUID)) {
            throw new IllegalStateException("Another delivery is pending");
        }
        String string3 = UUID.randomUUID().toString();
        this.data.set(this.root(uUID) + ".pending", (Object)string3);
        this.data.set("transactions." + string3 + ".player", (Object)uUID.toString());
        this.data.set("transactions." + string3 + ".kind", (Object)string);
        this.data.set("transactions." + string3 + ".rank", (Object)string2);
        this.data.set("transactions." + string3 + ".seasonal", (Object)bl);
        this.data.set("transactions." + string3 + ".state", (Object)"RESERVED");
        this.dirty = true;
        this.saveRequired();
        this.busy.add(uUID);
        return string3;
    }

    void step(String string, String string2, Runnable runnable) {
        String string3 = "transactions." + string + ".steps." + string2;
        String string4 = this.data.getString(string3, "");
        if (string4.equals("DONE")) {
            return;
        }
        if (string4.equals("STARTED")) {
            throw new IllegalStateException("Uncertain delivery step; manual review required: " + string2);
        }
        this.data.set(string3, (Object)"STARTED");
        this.dirty = true;
        this.saveRequired();
        runnable.run();
        this.data.set(string3, (Object)"DONE");
        this.dirty = true;
        this.saveRequired();
    }

    void finish(Player player, String string) {
        this.data.set("transactions." + string + ".state", (Object)"COMPLETE");
        try {
            Path path = this.plugin.getDataFolder().toPath().resolve("receipts");
            Files.createDirectories(path, new FileAttribute[0]);
            YamlConfiguration yamlConfiguration = new YamlConfiguration();
            yamlConfiguration.set("transaction", (Object)this.data.getConfigurationSection("transactions." + string).getValues(true));
            Files.writeString(path.resolve(string + ".yml"), (CharSequence)yamlConfiguration.saveToString(), new OpenOption[0]);
        }
        catch (IOException iOException) {
            throw new IllegalStateException("Cannot archive delivery receipt", iOException);
        }
        this.data.set("transactions." + string, null);
        this.data.set(this.root(player.getUniqueId()) + ".pending", null);
        this.busy.remove(player.getUniqueId());
        this.dirty = true;
        this.saveRequired();
    }

    void fail(Player player, String string, Throwable throwable) {
        this.busy.remove(player.getUniqueId());
        this.data.set("transactions." + string + ".error", (Object)throwable.toString());
        this.data.set("transactions." + string + ".state", (Object)"REVIEW");
        this.dirty = true;
        this.save();
        this.message(player, "&cThis delivery needs a staff check. Reference: " + string.substring(0, 8) + ". It will not be charged or delivered twice.");
        this.plugin.getLogger().log(Level.SEVERE, "Rank/reward delivery needs review: " + string, throwable);
    }

    void console(String string) {
        if (!Bukkit.dispatchCommand((CommandSender)Bukkit.getConsoleSender(), (String)string)) {
            throw new IllegalStateException("Command failed: " + string);
        }
    }

    void claim(Player player, int n) {
        this.normalizeTimer(player.getUniqueId());
        UUID uUID = player.getUniqueId();
        String string = this.root(uUID);
        double d = this.data.getDouble(string + ".seconds");
        if (!this.eligible(n, this.day(uUID), this.data.getString(string + ".last", ""), this.today(), d, this.pending(uUID))) {
            this.message(player, "&cClaim rewards in order after 120 active minutes. Only one reward can be claimed each day.");
            return;
        }
        List<ItemStack> list = this.rewardItems(n);
        if (!this.fits(player, list)) {
            this.message(player, "&cMake room in your inventory before claiming.");
            return;
        }
        String string2 = this.reserve(player, "daily", String.valueOf(n), false);
        ConfigurationSection configurationSection = this.config.getConfigurationSection("daily." + n);
        try {
            this.step(string2, "money", () -> {
                EconomyResponse economyResponse = this.economy.depositPlayer((OfflinePlayer)player, configurationSection.getDouble("money"));
                if (!economyResponse.transactionSuccess()) {
                    throw new IllegalStateException(economyResponse.errorMessage);
                }
            });
            this.step(string2, "shards", () -> {
                this.currency.give(player, "shard", configurationSection.getDouble("shards"), "daily-reward", string2);
                this.currency.flush();
            });
            this.step(string2, "claims", () -> this.console("adjustbonusclaimblocks " + player.getName() + " " + configurationSection.getInt("claims")));
            ConfigurationSection configurationSection2 = configurationSection.getConfigurationSection("keys");
            if (configurationSection2 != null) {
                for (String string3 : configurationSection2.getKeys(false)) {
                    if (!string3.matches("[a-z0-9_]+") || configurationSection2.getInt(string3) <= 0) {
                        throw new IllegalStateException("Invalid milestone key");
                    }
                    this.step(string2, "crate-" + string3, () -> this.console("cratekey give " + player.getName() + " " + string3 + " " + configurationSection2.getInt(string3)));
                }
            }
            this.step(string2, "items", () -> {
                if (!player.getInventory().addItem((ItemStack[])list.toArray(ItemStack[]::new)).isEmpty()) {
                    throw new IllegalStateException("Inventory changed during claim");
                }
                player.saveData();
            });
            this.data.set(string + ".last", (Object)this.today());
            this.data.set(string + ".seconds", (Object)0.0);
            this.data.set(string + ".date", (Object)this.today());
            this.data.set(string + ".timer-version", (Object)2);
            this.data.set(string + ".next", (Object)RankPlatform.following(n));
            if (n == 30) {
                this.data.set(string + ".cycles", (Object)(this.data.getInt(string + ".cycles") + 1));
            }
            this.finish(player, string2);
            this.message(player, "&aDaily reward " + n + " claimed!");
            this.daily(player);
        }
        catch (Exception exception) {
            this.fail(player, string2, exception);
        }
    }

    ActiveRank activeRank(Player player) {
        User user = LuckPermsProvider.get().getUserManager().getUser(player.getUniqueId());
        if (user == null) {
            throw new IllegalStateException("Permissions still loading");
        }
        return this.activeRank(player.getUniqueId(), user.getNodes(), Instant.now());
    }

    ActiveRank activeRank(UUID uUID, Collection<? extends Node> collection, Instant instant) {
        Boolean bl;
        Object object;
        Object object3 = null;
        for (Node object22 : collection) {
            if (!(object22 instanceof InheritanceNode) || !(object = (InheritanceNode)object22).getValue() || !object.getContexts().isEmpty() || !RANKS.subList(0, 3).contains(object.getGroupName()) || object.hasExpiry() && !object.getExpiry().isAfter(instant) || object3 != null && RANKS.indexOf(object.getGroupName()) <= RANKS.indexOf(object3.getGroupName()) && (!object.getGroupName().equals(object3.getGroupName()) || object.hasExpiry() && (!object3.hasExpiry() || !object.getExpiry().isAfter(object3.getExpiry())))) continue;
            object3 = object;
        }
        if (object3 == null) {
            return null;
        }
        Instant instant2 = object3.hasExpiry() ? object3.getExpiry() : null;
        String string = object3.getGroupName();
        boolean bl2 = string.equals(this.data.getString((String)(object = this.root(uUID) + ".rank-plan") + ".rank")) && RankPlatform.sameExpiry(instant2, this.data.getString((String)object + ".expiry")) ? this.data.getBoolean((String)object + ".seasonal") : ((bl = this.receiptPlans.get(String.valueOf(uUID) + ":" + string)) != null ? bl : instant2 != null && Duration.between(instant, instant2).compareTo(Duration.ofDays(30L)) > 0);
        return new ActiveRank(string, bl2, instant2);
    }

    Quote quote(String string, boolean bl, ActiveRank activeRank) {
        if (!RANKS.subList(0, 3).contains(string) || !this.rank(string).getBoolean("purchasable")) {
            return new Quote(string, bl, "", 0, null, false, "This special rank cannot be purchased.");
        }
        int n = this.rank(string).getInt(bl ? "seasonal-price" : "monthly-price");
        if (activeRank == null) {
            return new Quote(string, bl, "", n, null, true, "");
        }
        if (RANKS.indexOf(activeRank.id()) > RANKS.indexOf(string)) {
            return new Quote(string, bl, activeRank.id(), 0, activeRank.expiry(), false, "You already own this rank or a higher rank.");
        }
        if (activeRank.seasonal() != bl) {
            return new Quote(string, bl, activeRank.id(), 0, activeRank.expiry(), false, "Select " + (activeRank.seasonal() ? "Seasonal" : "Monthly") + " to renew or upgrade your current plan.");
        }
        if (activeRank.id().equals(string)) {
            if (activeRank.expiry() == null) {
                return new Quote(string, bl, activeRank.id(), 0, null, false, "This rank is permanent and does not need renewal.");
            }
            return new Quote(string, bl, activeRank.id(), n, activeRank.expiry(), true, "");
        }
        int n2 = n - this.rank(activeRank.id()).getInt(bl ? "seasonal-price" : "monthly-price");
        if (n2 <= 0) {
            return new Quote(string, bl, activeRank.id(), 0, activeRank.expiry(), false, "Upgrade pricing is unavailable. Contact staff.");
        }
        return new Quote(string, bl, activeRank.id(), n2, activeRank.expiry(), true, "");
    }

    int bonusDifference(Quote quote, String string) {
        return Math.max(0, this.rank(quote.target()).getInt(string) - (quote.upgrade() || quote.renewal() ? this.rank(quote.source()).getInt(string) : 0));
    }

    int previousBonus(Quote quote, String string, UUID uUID) {
        if (!quote.upgrade() && !quote.renewal()) {
            return 0;
        }
        String string2 = this.root(uUID) + ".rank-plan";
        int n = this.rank(quote.source()).getInt(string);
        if (quote.source().equals(this.data.getString(string2 + ".rank")) && RankPlatform.sameExpiry(quote.expiry(), this.data.getString(string2 + ".expiry")) && quote.seasonal() == this.data.getBoolean(string2 + ".seasonal")) {
            n = Math.max(n, this.data.getInt(string2 + ".reward-credit." + string));
        }
        return n;
    }

    int bonusDifference(Quote quote, String string, UUID uUID) {
        return Math.max(0, this.rank(quote.target()).getInt(string) - this.previousBonus(quote, string, uUID));
    }

    int termDays(String string, boolean bl) {
        return this.rank(string).getInt(bl ? "seasonal-days" : "monthly-days", bl ? 120 : 30);
    }

    static boolean sameExpiry(Instant instant, String string) {
        if (instant == null) {
            return "permanent".equals(string);
        }
        if (string == null || string.equals("permanent")) {
            return false;
        }
        try {
            return instant.getEpochSecond() == Instant.parse(string).getEpochSecond();
        }
        catch (Exception exception) {
            return false;
        }
    }

    Instant resultingExpiry(Quote quote, Instant instant) {
        return quote.renewal() ? quote.expiry().plus(Duration.ofDays(this.termDays(quote.target(), quote.seasonal()))) : (quote.upgrade() ? quote.expiry() : instant.truncatedTo(ChronoUnit.SECONDS).plus(Duration.ofDays(this.termDays(quote.target(), quote.seasonal()))));
    }

    String expiryLabel(Instant instant) {
        return instant == null ? "Permanent" : instant.atZone(ZoneId.of("Asia/Dhaka")).format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm"));
    }

    boolean paidMembership(Node node) {
        InheritanceNode inheritanceNode;
        return node instanceof InheritanceNode && (inheritanceNode = (InheritanceNode)node).getValue() && inheritanceNode.getContexts().isEmpty() && RANKS.subList(0, 3).contains(inheritanceNode.getGroupName());
    }

    void confirm(Player player, String string, boolean bl) {
        Quote quote;
        if (!string.equals("sellaxe") && !this.rank(string).getBoolean("purchasable")) {
            this.message(player, "&eThis special rank cannot be purchased.");
            return;
        }
        Quote quote2 = quote = string.equals("sellaxe") ? null : this.quote(string, bl, this.activeRank(player));
        if (quote != null && !quote.allowed()) {
            this.message(player, "&e" + quote.reason());
            return;
        }
        Menu menu = this.menu(player, "confirm", string, bl, 0, 27, quote != null && quote.renewal() ? "&8Confirm Rank Renewal" : (quote != null && quote.upgrade() ? "&8Confirm Rank Upgrade" : "&8Confirm Purchase"));
        int n = quote == null ? 100 : quote.price();
        String string2 = menu.quoteKey = quote == null ? "sellaxe" : quote.key();
        String string3 = string.equals("sellaxe") ? "Sell Axe \u2014 100 durability" : this.rank(string).getString("name") + " \u2014 " + (bl ? "Seasonal" : "Monthly");
        ArrayList<CallSite> arrayList = new ArrayList<CallSite>(List.of("&7Cost: &b" + n + " Shards", "&7Balance: &b" + Math.round(this.currency.get(player, "shard"))));
        if (quote != null && quote.upgrade()) {
            arrayList.add((CallSite)((Object)("&7Upgrade from: &f" + this.rank(quote.source()).getString("name"))));
            arrayList.add((CallSite)((Object)("&7Current rank credit: &b" + this.rank(quote.source()).getInt(bl ? "seasonal-price" : "monthly-price") + " Shards")));
            arrayList.add((CallSite)((Object)("&7Expiry: &f" + String.valueOf(quote.expiry() == null ? "Permanent" : quote.expiry().atZone(ZoneId.of("Asia/Dhaka")).toLocalDate()))));
            arrayList.add((CallSite)((Object)"&7Only additional bonuses are delivered."));
            UUID uUID = player.getUniqueId();
            int n2 = bl ? 4 : 1;
            arrayList.add((CallSite)((Object)("&7Additional claim blocks: &f" + this.bonusDifference(quote, bl ? "seasonal-claims" : "monthly-claims", uUID))));
            arrayList.add((CallSite)((Object)("&7Additional Umbral Forge keys: &f" + this.bonusDifference(quote, "umbral", uUID) * n2)));
            arrayList.add((CallSite)((Object)("&7Additional Wyrmrest keys: &f" + this.bonusDifference(quote, "wyrmrest", uUID) * n2)));
            arrayList.add((CallSite)((Object)("&7Additional cosmetic choices: &d" + this.bonusDifference(quote, "gifts", uUID))));
        }
        if (quote != null && quote.renewal()) {
            arrayList.add((CallSite)((Object)("&7Extends your current rank by &f" + this.termDays(string, bl) + " days")));
            arrayList.add((CallSite)((Object)("&7Current expiry: &f" + this.expiryLabel(quote.expiry()))));
            arrayList.add((CallSite)((Object)("&7New expiry: &a" + this.expiryLabel(this.resultingExpiry(quote, Instant.now())))));
            arrayList.add((CallSite)((Object)"&7Keeps your selected rank cosmetics."));
            arrayList.add((CallSite)((Object)"&8One-time purchase bonuses are not repeated."));
        }
        menu.inv.setItem(13, this.item(Material.BOOK, "&b" + string3, arrayList));
        menu.inv.setItem(11, this.item(Material.LIME_CONCRETE, quote != null && quote.renewal() ? "&aConfirm Renewal" : (quote != null && quote.upgrade() ? "&aConfirm Upgrade" : "&aConfirm Purchase"), List.of("&7Pay " + n + " Shards")));
        menu.inv.setItem(15, this.item(Material.RED_CONCRETE, "&cCancel", List.of()));
        player.openInventory(menu.inv);
    }

    void purchase(Player player, String string, boolean bl, String string2) {
        int n;
        Quote quote;
        boolean bl2 = string.equals("sellaxe");
        if (this.pending(player.getUniqueId())) {
            this.message(player, "&cYou already have a pending delivery.");
            return;
        }
        if (bl2 && player.getInventory().firstEmpty() < 0) {
            this.message(player, "&cMake one empty inventory slot before purchasing the Sell Axe.");
            return;
        }
        Quote quote2 = quote = bl2 ? null : this.quote(string, bl, this.activeRank(player));
        if (quote != null && !quote.allowed()) {
            this.message(player, "&c" + quote.reason());
            return;
        }
        if (!Objects.equals(string2, bl2 ? "sellaxe" : quote.key())) {
            this.message(player, "&eYour rank or upgrade price changed. Please review it again.");
            this.confirm(player, string, bl);
            return;
        }
        if (!this.currency.loaded(player.getUniqueId())) {
            this.message(player, "&cYour balance is still loading. Try again shortly.");
            return;
        }
        int n2 = n = bl2 ? 100 : quote.price();
        if (!this.currency.has(player.getUniqueId(), "shard", (double)n)) {
            this.message(player, "&cYou need " + n + " Shards.");
            return;
        }
        String string3 = this.reserve(player, "purchase", string, bl);
        player.closeInventory();
        try {
            this.step(string3, "payment", () -> {
                if (!this.currency.take(player, "shard", (double)n, "rank-platform", string3)) {
                    throw new IllegalStateException("Insufficient Shards");
                }
                this.currency.flush();
            });
            if (bl2) {
                this.step(string3, "sellaxe", () -> this.console("sellaxe give " + player.getName() + " 100"));
                this.finish(player, string3);
                this.message(player, "&aPurchased a Sell Axe with 100 durability for 100 Shards.");
                return;
            }
            User user = LuckPermsProvider.get().getUserManager().getUser(player.getUniqueId());
            if (user == null) {
                throw new IllegalStateException("Permissions still loading");
            }
            Instant instant = this.resultingExpiry(quote, Instant.now());
            InheritanceNode.Builder builder = InheritanceNode.builder((String)string);
            if (instant != null) {
                builder.expiry((TemporalAccessor)instant);
            }
            InheritanceNode inheritanceNode = (InheritanceNode)builder.build();
            this.data.set("transactions." + string3 + ".source", (Object)quote.source());
            this.data.set("transactions." + string3 + ".price", (Object)n);
            this.data.set("transactions." + string3 + ".expiry", (Object)(instant == null ? "permanent" : instant.toString()));
            this.data.set("transactions." + string3 + ".steps.membership", (Object)"STARTED");
            this.dirty = true;
            this.saveRequired();
            List<Node> list = user.getNodes().stream().filter(this::paidMembership).toList();
            String string4 = user.getPrimaryGroup();
            for (Node node : list) {
                user.data().remove(node);
            }
            user.data().add((Node)inheritanceNode);
            if (RANKS.subList(0, 3).contains(string4) || string4.equals("default")) {
                user.setPrimaryGroup(string);
            }
            LuckPermsProvider.get().getUserManager().saveUser(user).whenComplete((void_, throwable) -> Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> {
                if (throwable != null) {
                    user.data().remove((Node)inheritanceNode);
                    for (Node node : list) {
                        user.data().add(node);
                    }
                    user.setPrimaryGroup(string4);
                    LuckPermsProvider.get().getUserManager().saveUser(user);
                    this.fail(player, string3, (Throwable)throwable);
                    return;
                }
                try {
                    this.data.set("transactions." + string3 + ".steps.membership", (Object)"DONE");
                    this.dirty = true;
                    this.saveRequired();
                    ConfigurationSection configurationSection = this.rank(string);
                    int n2 = bl ? 4 : 1;
                    UUID uUID = player.getUniqueId();
                    String string4 = bl ? "seasonal-claims" : "monthly-claims";
                    HashMap<String, Integer> hashMap = new HashMap<String, Integer>();
                    for (String string5 : List.of(string4, "umbral", "wyrmrest", "gifts")) {
                        hashMap.put(string5, Math.max(this.previousBonus(quote, string5, uUID), configurationSection.getInt(string5)));
                    }
                    int n3 = this.bonusDifference(quote, string4, uUID);
                    int n4 = this.bonusDifference(quote, "umbral", uUID) * n2;
                    int n5 = this.bonusDifference(quote, "wyrmrest", uUID) * n2;
                    if (!quote.renewal() && n3 > 0) {
                        this.step(string3, "claims", () -> this.console("adjustbonusclaimblocks " + player.getName() + " " + n3));
                    }
                    if (!quote.renewal() && n4 > 0) {
                        this.step(string3, "umbral", () -> this.console("cratekey give " + player.getName() + " bms_dark_loyal " + n4));
                    }
                    if (!quote.renewal() && n5 > 0) {
                        this.step(string3, "wyrmrest", () -> this.console("cratekey give " + player.getName() + " bms_eagle_ascendant " + n5));
                    }
                    String string6 = this.root(player.getUniqueId()) + ".rank-plan";
                    this.data.set(string6, null);
                    this.data.set(string6 + ".rank", (Object)string);
                    this.data.set(string6 + ".seasonal", (Object)bl);
                    this.data.set(string6 + ".expiry", (Object)(instant == null ? "permanent" : instant.toString()));
                    for (Map.Entry entry : hashMap.entrySet()) {
                        this.data.set(string6 + ".reward-credit." + (String)entry.getKey(), entry.getValue());
                    }
                    this.dirty = true;
                    this.saveRequired();
                    this.benefits.membership(player, string, instant, quote.upgrade() || quote.renewal());
                    this.finish(player, string3);
                    this.entitlement(player);
                    this.message(player, quote.renewal() ? "&aRank renewed for " + this.termDays(string, bl) + " more days. New expiry: " + this.expiryLabel(instant) : (quote.upgrade() ? "&aUpgraded to " + configurationSection.getString("name") + " for " + n + " Shards. Your expiry date stays the same." : "&aYour " + (bl ? "Seasonal " : "Monthly ") + configurationSection.getString("name") + " rank is active!"));
                }
                catch (Exception exception) {
                    this.fail(player, string3, exception);
                }
            }));
        }
        catch (Exception exception) {
            this.fail(player, string3, exception);
        }
    }

    static int claimAllowance(boolean bl, boolean bl2, int n, int n2, int n3) {
        return Math.max(n, Math.max(bl ? n2 : 0, bl2 ? n3 : 0));
    }

    static int claimTopup(int n, int n2) {
        return Math.max(0, n - n2);
    }

    void entitlement(Player player) {
        int n;
        int n2;
        LuckPerms luckPerms = LuckPermsProvider.get();
        User user = luckPerms.getUserManager().getUser(player.getUniqueId());
        if (user == null) {
            return;
        }
        this.benefits.sync(player);
        HashSet<String> hashSet = new HashSet<String>();
        for (Group group : user.getInheritedGroups(luckPerms.getContextManager().getQueryOptions((Object)player))) {
            hashSet.add(group.getName());
        }
        boolean bl = hashSet.contains("youtuber");
        boolean bl2 = hashSet.contains("booster");
        int n3 = RankPlatform.claimAllowance(bl2, bl, this.config.getInt("starting-claims.player-bonus", 400), this.config.getInt("starting-claims.booster-bonus", 900), this.config.getInt("starting-claims.media-bonus", 1900));
        String string = this.root(player.getUniqueId()) + ".starting-claims-credited";
        if (!this.data.contains(string) && this.data.getBoolean(this.root(player.getUniqueId()) + ".youtuber-claims")) {
            this.data.set(string, (Object)Math.max(n3, this.config.getInt("starting-claims.legacy-media-bonus", 3500)));
            this.dirty = true;
            this.saveRequired();
        }
        if ((n2 = RankPlatform.claimTopup(n3, n = this.data.getInt(string))) <= 0 || this.pending(player.getUniqueId())) {
            return;
        }
        String string2 = this.reserve(player, "starting-claims-v2", bl ? "youtuber" : (bl2 ? "booster" : "player"), false);
        this.data.set("transactions." + string2 + ".amount", (Object)n2);
        this.data.set("transactions." + string2 + ".previous-credit", (Object)n);
        this.data.set("transactions." + string2 + ".target-credit", (Object)n3);
        this.dirty = true;
        this.saveRequired();
        try {
            this.step(string2, "claims", () -> this.console("adjustbonusclaimblocks " + player.getName() + " " + n2));
            this.data.set(string, (Object)n3);
            if (bl) {
                this.data.set(this.root(player.getUniqueId()) + ".youtuber-claims", (Object)true);
            }
            this.finish(player, string2);
        }
        catch (Exception exception) {
            this.fail(player, string2, exception);
        }
    }

    List<String> cosmetics() {
        return this.benefits.filteredCatalog();
    }

    void cosmetics(Player player, int n) {
        this.cosmetics(player, n, null, -1);
    }

    void cosmetics(Player player, int n, String string, int n2) {
        int n3;
        this.benefits.sync(player);
        Menu menu = this.menu(player, "cosmetics", "", false, n, 54, "&8Free Cosmetic Choices");
        menu.replacingCycle = string;
        menu.replacingSlot = n2;
        List<String> list = this.cosmetics();
        for (int i = 0; i < 28 && (n3 = n * 28 + i) < list.size(); ++i) {
            String string2 = list.get(n3);
            ConfigurationSection configurationSection = this.config.getConfigurationSection("cosmetics." + string2);
            boolean bl = player.hasPermission(configurationSection.getString("permission"));
            String string3 = string != null ? string : this.benefits.availableCycle(player);
            boolean bl2 = string3 != null && "RANK_LINKED".equals(this.data.getString(this.benefits.cycleRoot(player.getUniqueId(), string3) + ".mode"));
            ItemStack itemStack = RankCosmeticIcons.render(this.item(Material.valueOf((String)configurationSection.getString("material")), configurationSection.getString("name"), List.of(bl ? "&aAlready owned" : (string != null ? "&eClick to replace your selected cosmetic" : "&eClick to use one free choice"), bl ? "&7Access follows its original unlock conditions." : (string3 == null ? "&7No unused rank choices available." : (bl2 ? "&eUsable while the qualifying rank is active." : "&aPermanent cosmetic unlock.")), "&7No Shards are charged.")), configurationSection);
            if (configurationSection.getInt("model-data") > 0) {
                ItemMeta itemMeta = itemStack.getItemMeta();
                itemMeta.setCustomModelData(Integer.valueOf(configurationSection.getInt("model-data")));
                itemStack.setItemMeta(itemMeta);
            }
            menu.inv.setItem(10 + i / 7 * 9 + i % 7, itemStack);
        }
        menu.inv.setItem(47, this.item(Material.CLOCK, "&bChange Rank Cosmetic", List.of("&7Change each selected slot once per 30-day period.", "&7Seasonal includes four selection periods.", "&7View your selections and next-change countdown.", "&eClick to view")));
        menu.inv.setItem(4, this.item(Material.EMERALD, "&dChoices: " + this.benefits.available(player), List.of("&7Free cosmetic unlocks from your rank.")));
        if (n > 0) {
            menu.inv.setItem(45, this.item(Material.ARROW, "&ePrevious", List.of()));
        }
        if ((n + 1) * 28 < list.size()) {
            menu.inv.setItem(53, this.item(Material.ARROW, "&eNext", List.of()));
        }
        menu.inv.setItem(49, this.item(Material.ARROW, "&cBack", List.of()));
        player.openInventory(menu.inv);
        this.benefits.decorateCatalog(menu);
    }

    void selectionMenu(Player player) {
        this.benefits.sync(player);
        Menu menu = this.menu(player, "cosmetic-slots", "", false, 0, 54, "&8Change Rank Cosmetics");
        menu.selections = this.benefits.selections(player);
        menu.inv.setItem(4, this.item(Material.CLOCK, "&bMonthly Cosmetic Changes", List.of("&7One choice per slot in each 30-day period.", "&7Changing removes the previous rank-issued access.", "&7Separately purchased cosmetics remain yours.", "&7Unused periods are not banked.")));
        for (int i = 0; i < menu.selections.size() && i < 28; ++i) {
            RankCosmetics.Selection selection = menu.selections.get(i);
            ConfigurationSection configurationSection = this.config.getConfigurationSection("cosmetics." + selection.cosmetic());
            if (configurationSection == null) continue;
            ArrayList<String> arrayList = new ArrayList<String>(List.of("&7Selection slot: &f" + (selection.slot() + 1), "&e" + this.benefits.changeStatus(selection), selection.ready() ? "&aClick to choose a replacement" : "&7Next period: &f" + this.expiryLabel(selection.next())));
            menu.inv.setItem(10 + i / 7 * 9 + i % 7, RankCosmeticIcons.render(this.item(Material.valueOf((String)configurationSection.getString("material")), configurationSection.getString("name"), arrayList), configurationSection));
        }
        if (menu.selections.isEmpty()) {
            menu.inv.setItem(22, this.item(Material.BOOK, "&eNo rank-linked selections yet", List.of("&7Choose an included cosmetic first.", "&7Permanent unlocks are not replaced here.")));
        }
        menu.inv.setItem(49, this.item(Material.ARROW, "&cBack", List.of()));
        player.openInventory(menu.inv);
    }

    void unlock(Player player, String string) {
        this.unlock(player, string, null, -1);
    }

    void unlock(Player player, String string, String string2, int n) {
        RankCosmetics.Selection selection;
        String string3;
        if (!this.benefits.canSelect(string)) {
            this.message(player, "&eThis cosmetic does not match the current rank reward price limit.");
            return;
        }
        this.benefits.sync(player);
        String string4 = this.root(player.getUniqueId());
        ConfigurationSection configurationSection = this.config.getConfigurationSection("cosmetics." + string);
        String string5 = configurationSection.getString("permission");
        if (player.hasPermission(string5)) {
            this.message(player, "&eYou already own this cosmetic.");
            return;
        }
        if (this.pending(player.getUniqueId()) || string2 == null && this.benefits.available(player) <= 0) {
            this.message(player, "&cNo free cosmetic choices are available.");
            return;
        }
        User user = LuckPermsProvider.get().getUserManager().getUser(player.getUniqueId());
        if (user == null) {
            return;
        }
        String string6 = string3 = string2 != null ? string2 : this.benefits.availableCycle(player);
        if (string3 == null) {
            this.message(player, "&cNo free cosmetic choices are available.");
            return;
        }
        RankCosmetics.Selection selection2 = selection = string2 == null ? null : this.benefits.selection(player, string2, n);
        if (!(string2 == null || selection != null && selection.ready())) {
            this.message(player, "&e" + (selection == null ? "This selection is no longer active." : this.benefits.changeStatus(selection)));
            return;
        }
        String string7 = this.reserve(player, selection == null ? "cosmetic" : "cosmetic-replacement", string, false);
        this.data.set("transactions." + string7 + ".cosmetic-cycle", (Object)string3);
        if (selection != null) {
            this.data.set("transactions." + string7 + ".previous-cosmetic", (Object)selection.cosmetic());
            this.data.set("transactions." + string7 + ".selection-slot", (Object)selection.slot());
        }
        try {
            user.data().add((Node)(selection == null ? this.benefits.grant(player, string, string5, string3) : this.benefits.replace(player, user, selection, string, string5)));
        }
        catch (RuntimeException runtimeException) {
            this.fail(player, string7, runtimeException);
            return;
        }
        LuckPermsProvider.get().getUserManager().saveUser(user).whenComplete((void_, throwable) -> Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> {
            if (throwable != null) {
                this.fail(player, string7, (Throwable)throwable);
                return;
            }
            this.finish(player, string7);
            this.benefits.sync(player);
            this.message(player, "&aCosmetic selected. Equip it in /cosmetics. The menu shows whether it is permanent or rank-linked.");
            if (player.isOnline()) {
                this.cosmetics(player, 0);
            }
        }));
    }

    @EventHandler
    public void click(InventoryClickEvent inventoryClickEvent) {
        InventoryHolder inventoryHolder = inventoryClickEvent.getView().getTopInventory().getHolder();
        if (!(inventoryHolder instanceof Menu)) {
            return;
        }
        Menu menu = (Menu)inventoryHolder;
        inventoryClickEvent.setCancelled(true);
        HumanEntity humanEntity = inventoryClickEvent.getWhoClicked();
        if (!(humanEntity instanceof Player) || !menu.owner.equals((inventoryHolder = (Player)humanEntity).getUniqueId()) || inventoryClickEvent.getRawSlot() < 0 || inventoryClickEvent.getRawSlot() >= menu.inv.getSize() || inventoryClickEvent.getClick() != ClickType.LEFT && inventoryClickEvent.getClick() != ClickType.RIGHT) {
            return;
        }
        long l = System.currentTimeMillis();
        if (l - this.clicks.getOrDefault(inventoryHolder.getUniqueId(), 0L) < 300L) {
            return;
        }
        this.clicks.put(inventoryHolder.getUniqueId(), l);
        int n = inventoryClickEvent.getRawSlot();
        Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> this.lambda$click$0((Player)inventoryHolder, menu, n, inventoryClickEvent));
    }

    @EventHandler
    public void drag(InventoryDragEvent inventoryDragEvent) {
        if (inventoryDragEvent.getView().getTopInventory().getHolder() instanceof Menu) {
            inventoryDragEvent.setCancelled(true);
        }
    }

    public boolean onCommand(CommandSender commandSender, Command command, String string, String[] stringArray) {
        if (!(commandSender instanceof Player)) {
            commandSender.sendMessage("Use in game. Audit: /bmsrankutilities audit");
            return true;
        }
        Player player = (Player)commandSender;
        switch (command.getName()) {
            case "ranks": {
                this.showRanks(player, false);
                break;
            }
            case "rankrewards": {
                this.entitlement(player);
                this.cosmetics(player, 0);
                break;
            }
            case "daily": {
                if (stringArray.length == 1 && stringArray[0].equalsIgnoreCase("claim")) {
                    this.claim(player, this.day(player.getUniqueId()));
                    break;
                }
                this.daily(player);
                break;
            }
            case "bmsrankshop": {
                if (stringArray.length == 1 && stringArray[0].equalsIgnoreCase("sellaxe")) {
                    this.confirm(player, "sellaxe", false);
                    break;
                }
                this.showRanks(player, false);
            }
        }
        return true;
    }

    void saveRequired() {
        if (!this.dirty) {
            return;
        }
        try {
            Path path = this.plugin.getDataFolder().toPath().resolve("platform-data.yml");
            Path path2 = path.resolveSibling("platform-data.yml.tmp");
            Files.createDirectories(path.getParent(), new FileAttribute[0]);
            Files.writeString(path2, (CharSequence)this.data.saveToString(), new OpenOption[0]);
            try {
                Files.move(path2, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            catch (AtomicMoveNotSupportedException atomicMoveNotSupportedException) {
                Files.move(path2, path, StandardCopyOption.REPLACE_EXISTING);
            }
            this.dirty = false;
        }
        catch (IOException iOException) {
            throw new IllegalStateException("Cannot persist rank/reward state", iOException);
        }
    }

    void save() {
        try {
            this.saveRequired();
        }
        catch (Exception exception) {
            this.plugin.getLogger().log(Level.SEVERE, "Cannot save rank platform", exception);
        }
    }

    void stop() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!(player.getOpenInventory().getTopInventory().getHolder() instanceof Menu)) continue;
            player.closeInventory();
        }
        this.save();
        if (this.benefits != null) {
            this.benefits.close();
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    int auditUpgrades() {
        Quote quote;
        Record record;
        Object object;
        int n = 0;
        Instant instant = Instant.parse("2030-12-01T00:00:00Z");
        Instant instant2 = instant.plus(Duration.ofDays(12L));
        Object object2 = List.of(Boolean.valueOf(false), Boolean.valueOf(true)).iterator();
        while (object2.hasNext()) {
            int[] nArray;
            boolean bl = object2.next();
            if (bl) {
                int[] nArray2 = new int[3];
                nArray2[0] = 1500;
                nArray2[1] = 2100;
                nArray = nArray2;
                nArray2[2] = 2700;
            } else {
                int[] nArray3 = new int[3];
                nArray3[0] = 500;
                nArray3[1] = 700;
                nArray = nArray3;
                nArray3[2] = 900;
            }
            object = nArray;
            for (int i = 0; i < 3; ++i) {
                record = this.quote(RANKS.get(i), bl, null);
                if (!record.allowed() || record.upgrade() || record.price() != object[i]) {
                    throw new IllegalStateException("Fresh rank price");
                }
                ++n;
                for (int j = 0; j < 3; ++j) {
                    quote = this.quote(RANKS.get(i), bl, new ActiveRank(RANKS.get(j), bl, instant2));
                    if (j < i) {
                        if (!(quote.allowed() && quote.price() == object[i] - object[j] && instant2.equals(quote.expiry()) && quote.upgrade())) {
                            throw new IllegalStateException("Upgrade price / expiry");
                        }
                    } else if (j == i) {
                        if (!quote.allowed() || !quote.renewal() || quote.upgrade() || quote.price() != object[i] || !this.resultingExpiry(quote, instant).equals(instant2.plus(Duration.ofDays(bl ? 120L : 30L)))) {
                            throw new IllegalStateException("Renewal price / extension mismatch");
                        }
                    } else if (quote.allowed()) {
                        throw new IllegalStateException("Downgrade allowed");
                    }
                    ++n;
                }
            }
            if (this.quote("celestial", !bl, new ActiveRank("abyss", bl, instant2)).allowed()) {
                throw new IllegalStateException("Cross-plan upgrade accepted");
            }
            ++n;
        }
        object2 = UUID.randomUUID();
        String string = this.root((UUID)object2) + ".rank-plan";
        try {
            object = List.of(((InheritanceNode.Builder)InheritanceNode.builder((String)"abyss").expiry((TemporalAccessor)instant2)).build(), ((InheritanceNode.Builder)InheritanceNode.builder((String)"celestial").expiry((TemporalAccessor)instant.minusSeconds(1L))).build(), ((InheritanceNode.Builder)((InheritanceNode.Builder)InheritanceNode.builder((String)"eternal").expiry((TemporalAccessor)instant2)).withContext("server", "other")).build(), InheritanceNode.builder((String)"booster").build());
            ActiveRank activeRank = this.activeRank((UUID)object2, (Collection<? extends Node>)object, instant);
            if (activeRank == null || !activeRank.id().equals("abyss") || activeRank.seasonal() || !instant2.equals(activeRank.expiry())) {
                throw new IllegalStateException("Active direct membership selection");
            }
            ++n;
            if (this.activeRank((UUID)object2, List.of((InheritanceNode)((InheritanceNode.Builder)InheritanceNode.builder((String)"abyss").expiry((TemporalAccessor)instant.minusSeconds(1L))).build()), instant) != null) {
                throw new IllegalStateException("Expired rank credit accepted");
            }
            ++n;
            if (this.paidMembership((Node)object.get(2)) || this.paidMembership((Node)object.get(3)) || !this.paidMembership((Node)object.get(0))) {
                throw new IllegalStateException("Unrelated/contextual memberships would be removed");
            }
            ++n;
            record = this.activeRank((UUID)object2, List.of((InheritanceNode)InheritanceNode.builder((String)"abyss").build()), instant);
            if (this.quote("eternal", false, (ActiveRank)record).expiry() != null) {
                throw new IllegalStateException("Permanent grant expiry lost");
            }
            ++n;
            this.data.set(string + ".rank", (Object)"abyss");
            this.data.set(string + ".seasonal", (Object)true);
            this.data.set(string + ".expiry", (Object)instant2.toString());
            if (!this.activeRank((UUID)object2, (Collection<? extends Node>)object, instant).seasonal()) {
                throw new IllegalStateException("Near-expiry seasonal plan lost");
            }
            ++n;
            this.data.set(string, null);
            this.receiptPlans.put(String.valueOf(object2) + ":abyss", true);
            if (!this.activeRank((UUID)object2, (Collection<? extends Node>)object, instant).seasonal()) {
                throw new IllegalStateException("Legacy seasonal receipt ignored");
            }
            ++n;
            this.receiptPlans.remove(String.valueOf(object2) + ":abyss");
            Instant instant3 = instant.plus(Duration.ofDays(65L));
            this.data.set(string + ".rank", (Object)"abyss");
            this.data.set(string + ".seasonal", (Object)false);
            this.data.set(string + ".expiry", (Object)instant3.plusNanos(123456789L).toString());
            if (this.activeRank((UUID)object2, List.of((InheritanceNode)((InheritanceNode.Builder)InheritanceNode.builder((String)"abyss").expiry((TemporalAccessor)instant3)).build()), instant).seasonal()) {
                throw new IllegalStateException("Stacked Monthly plan misread as Seasonal");
            }
            ++n;
            quote = this.quote("abyss", false, new ActiveRank("abyss", false, instant3));
            Instant instant4 = this.resultingExpiry(quote, instant);
            if (!instant4.equals(instant3.plus(Duration.ofDays(30L))) || this.quote("abyss", false, new ActiveRank("abyss", false, instant4)).key().equals(quote.key())) {
                throw new IllegalStateException("Renewal remaining time / stale confirmation");
            }
            ++n;
            if (!RankPlatform.sameExpiry(instant3, this.data.getString(string + ".expiry")) || RankPlatform.sameExpiry(instant3.plusSeconds(1L), this.data.getString(string + ".expiry"))) {
                throw new IllegalStateException("Permission expiry precision");
            }
            ++n;
            Quote quote2 = this.quote("celestial", false, new ActiveRank("abyss", false, instant2));
            if (this.bonusDifference(quote2, "monthly-claims") != 1500 || this.bonusDifference(quote2, "gifts") != 2 || this.bonusDifference(quote2, "umbral") != 0 || this.bonusDifference(quote2, "wyrmrest") != 3) {
                throw new IllegalStateException("First upgrade additional bonuses");
            }
            ++n;
            this.data.set(string + ".rank", (Object)"celestial");
            this.data.set(string + ".seasonal", (Object)false);
            this.data.set(string + ".expiry", (Object)instant2.toString());
            this.data.set(string + ".reward-credit.umbral", (Object)3);
            Quote quote3 = this.quote("eternal", false, new ActiveRank("celestial", false, instant2));
            if (this.bonusDifference(quote3, "umbral", (UUID)object2) != 0 || this.bonusDifference(quote3, "wyrmrest", (UUID)object2) != 0 || this.bonusDifference(quote3, "gifts", (UUID)object2) != 2 || this.bonusDifference(quote3, "monthly-claims", (UUID)object2) != 1500) {
                throw new IllegalStateException("Chained upgrades duplicate bonuses");
            }
            ++n;
            if (quote2.key().equals(quote3.key()) || quote2.key().equals(this.quote("celestial", false, new ActiveRank("abyss", false, instant2.plusSeconds(1L))).key())) {
                throw new IllegalStateException("Stale confirmation not detected");
            }
        }
        finally {
            this.data.set(this.root((UUID)object2), null);
            this.receiptPlans.remove(String.valueOf(object2) + ":abyss");
        }
        return ++n;
    }

    void reloadSettings(CommandSender commandSender) {
        String string = this.config.saveToString();
        try {
            this.config.load(new File(this.plugin.getDataFolder(), "platform.yml"));
            this.benefits.validate();
            for (String string2 : RANKS.subList(0, 3)) {
                if (this.termDays(string2, false) == 30 && this.termDays(string2, true) == 120) continue;
                throw new IllegalArgumentException("Monthly must be 30 days and Seasonal must be 120 days.");
            }
            for (String string2 : Bukkit.getOnlinePlayers()) {
                this.benefits.sync((Player)string2);
            }
            commandSender.sendMessage("Rank settings reloaded. New cosmetic selections use the configured mode; existing unlocks retain their original mode.");
        }
        catch (Exception exception) {
            try {
                this.config.loadFromString(string);
            }
            catch (Exception exception2) {
                // empty catch block
            }
            commandSender.sendMessage("Rank settings were not applied: " + exception.getMessage());
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     * WARNING - void declaration
     */
    void audit(CommandSender commandSender) {
        void var5_15;
        Object object2;
        ItemStack itemStack;
        int n = this.auditUpgrades() + this.benefits.audit();
        ZoneId zoneId = ZoneId.of("Asia/Dhaka");
        if (!(RankPlatform.rewardDate(Instant.parse("2030-12-01T23:59:59Z"), zoneId, 6).equals("2030-12-01") && RankPlatform.rewardDate(Instant.parse("2030-12-02T00:00:00Z"), zoneId, 6).equals("2030-12-02") && RankPlatform.rewardDate(Instant.parse("2030-12-01T18:00:00Z"), zoneId, 6).equals("2030-12-01") && RankPlatform.claimedPeriod("2030-12-02", "2030-12-01"))) {
            throw new IllegalStateException("6am Bangladesh reset boundary / transition duplicate claim");
        }
        n += 4;
        for (String object22 : RANKS) {
            itemStack = this.item(Material.valueOf((String)this.rank(object22).getString("icon")), "Rank tooltip", List.of("Rank perks stay visible"));
            object2 = (TooltipDisplay)itemStack.getData(DataComponentTypes.TOOLTIP_DISPLAY);
            if (itemStack.getType().name().endsWith("BUNDLE") && (object2 == null || object2.hideTooltip() || !object2.hiddenComponents().contains(DataComponentTypes.BUNDLE_CONTENTS) || !itemStack.getItemMeta().hasLore())) {
                throw new IllegalStateException("Bundle contents tooltip not hidden for " + object22);
            }
            ++n;
        }
        for (int i = 1; i <= 30; ++i) {
            ConfigurationSection object3 = this.config.getConfigurationSection("daily." + i);
            if (object3 == null || object3.getDouble("money") <= 0.0 || object3.getInt("shards") < 0 || object3.getInt("claims") < 0 || this.rewardItems(i).isEmpty()) {
                throw new IllegalStateException("Invalid reward day " + i);
            }
            ++n;
        }
        if (RankPlatform.following(1) != 2 || RankPlatform.following(29) != 30 || RankPlatform.following(30) != 1) {
            throw new IllegalStateException("Reward cycle boundary");
        }
        ++n;
        record ClaimCase(String label, int clicked, int next, String last, String now, double seconds, boolean pending, boolean allowed) {
        }
        for (ClaimCase claimCase : List.of(new ClaimCase("one hour no longer enough", 1, 1, "", "2030-12-01", 3600.0, false, false), new ClaimCase("one second short", 1, 1, "", "2030-12-01", 7199.0, false, false), new ClaimCase("two hours reached", 1, 1, "", "2030-12-01", 7200.0, false, true), new ClaimCase("future reward", 2, 1, "", "2030-12-01", 7200.0, false, false), new ClaimCase("same day repeat", 2, 2, "2030-12-01", "2030-12-01", 7200.0, false, false), new ClaimCase("missed seven days", 2, 2, "2030-12-01", "2030-12-08", 7200.0, false, true), new ClaimCase("pending delivery after reconnect", 2, 2, "2030-12-01", "2030-12-08", 7200.0, true, false), new ClaimCase("cycle restart tomorrow", 1, 1, "2030-12-30", "2030-12-31", 7200.0, false, true), new ClaimCase("fraction short", 1, 1, "", "2030-12-01", 7199.999, false, false))) {
            if (this.eligible(claimCase.clicked(), claimCase.next(), claimCase.last(), claimCase.now(), claimCase.seconds(), claimCase.pending()) != claimCase.allowed()) {
                throw new IllegalStateException(claimCase.label());
            }
            ++n;
        }
        if (!RankPlatform.countable(false, true, true, 1000000000L, 1000000000L) || RankPlatform.countable(true, true, true, 1000000000L, 1000000000L) || RankPlatform.countable(false, true, true, 121000000000L, 1000000000L) || RankPlatform.countable(false, true, true, 0L, 30000000000L)) {
            throw new IllegalStateException("Active/AFK/idle/lag time gate");
        }
        n += 4;
        if (RankPlatform.migratedSeconds(3500.0, 1, false, 7200) != 3500.0 || RankPlatform.migratedSeconds(7200.0, 1, true, 7200) != 0.0 || RankPlatform.migratedSeconds(3500.0, 2, true, 7200) != 3500.0 || RankPlatform.migratedSeconds(9000.0, 2, false, 7200) != 7200.0) {
            throw new IllegalStateException("Timer rollover / consumed-progress migration");
        }
        n += 4;
        for (String string : RANKS) {
            itemStack = this.rank(string);
            if (itemStack.getBoolean("purchasable") != RANKS.indexOf(string) < 3) {
                throw new IllegalStateException("Special rank purchase gate");
            }
            if (itemStack.contains("kit") && this.kits.kit(itemStack.getString("kit")) == null) {
                throw new IllegalStateException("Missing rank kit " + string);
            }
            ++n;
        }
        if (this.rank("booster").getInt("gifts") != 0 || this.rank("youtuber").getInt("gifts") != 1 || this.benefits.allCatalog().isEmpty()) {
            throw new IllegalStateException("Gift definition mismatch");
        }
        ++n;
        if (Bukkit.getCommandMap().getCommand("daily") != this.plugin.getCommand("daily") || Bukkit.getCommandMap().getCommand("ranks") != this.plugin.getCommand("ranks")) {
            throw new IllegalStateException("Obsolete menu still owns commands");
        }
        n += 2;
        if (this.requiredSeconds() != 7200 || this.rank("youtuber").getInt("claim-bonus") != 1900 || this.rank("youtuber").getInt("jobs") != 2) {
            throw new IllegalStateException("Updated reward / rank policy not loaded");
        }
        ++n;
        if (RankPlatform.claimAllowance(false, false, 400, 900, 1900) != 400 || RankPlatform.claimAllowance(true, false, 400, 900, 1900) != 900 || RankPlatform.claimAllowance(false, true, 400, 900, 1900) != 1900 || RankPlatform.claimAllowance(true, true, 400, 900, 1900) != 1900) {
            throw new IllegalStateException("Starting allowance tier totals");
        }
        n += 4;
        if (RankPlatform.claimTopup(400, 0) != 400 || RankPlatform.claimTopup(900, 400) != 500 || RankPlatform.claimTopup(1900, 900) != 1000 || RankPlatform.claimTopup(900, 900) != 0 || RankPlatform.claimTopup(400, 1900) != 0 || RankPlatform.claimTopup(1900, 3500) != 0) {
            throw new IllegalStateException("Claim top-up duplicate/upgrade/legacy preservation");
        }
        n += 6;
        if (this.rank("booster").getInt("claim-bonus") != 900 || this.rank("booster").getInt("homes") != 2 || this.rank("booster").getInt("vaults") != 2 || this.rank("booster").getInt("auction") != 8 || this.rank("booster").getInt("orders") != 8 || !this.rank("youtuber").getString("name").equals("MEDIA")) {
            throw new IllegalStateException("Booster/MEDIA policy mismatch");
        }
        ++n;
        HashSet hashSet = new HashSet();
        boolean bl = true;
        while (var5_15 <= 30) {
            if (!hashSet.add(this.daySlot((int)var5_15)) || this.dayAt(this.daySlot((int)var5_15)) != var5_15 || this.config.getInt("daily." + (int)var5_15 + ".shards") != var5_15) {
                throw new IllegalStateException("Calendar layout / ascending Shards mismatch");
            }
            ++n;
            ++var5_15;
        }
        for (int n2 : List.of(Integer.valueOf(2), Integer.valueOf(4), Integer.valueOf(6), Integer.valueOf(16), Integer.valueOf(25), Integer.valueOf(34), Integer.valueOf(43), Integer.valueOf(45), Integer.valueOf(52), Integer.valueOf(53))) {
            if (this.dayAt(n2) == -1) continue;
            throw new IllegalStateException("Calendar control overlaps a reward");
        }
        ++n;
        UUID uUID = UUID.randomUUID();
        Player player = (Player)Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (object, method, objectArray) -> switch (method.getName()) {
            case "getUniqueId" -> uUID;
            case "getName", "toString" -> "RankPlatformAudit";
            case "hashCode" -> uUID.hashCode();
            case "equals" -> object == objectArray[0];
            default -> throw new UnsupportedOperationException(method.getName());
        });
        object2 = null;
        try {
            Menu menu = this.menu(player, "daily", "", false, 0, 54, "Daily Rewards Audit");
            this.renderDaily(player, menu);
            if (menu.inv.getItem(this.daySlot(30)).getType() != Material.PURPLE_SHULKER_BOX || menu.inv.getItem(45).getType() != Material.ARROW || menu.inv.getItem(53).getType() != Material.BARRIER) {
                throw new IllegalStateException("Rendered calendar controls / finale missing");
            }
            ++n;
            this.data.set(this.root(uUID) + ".date", (Object)this.today());
            this.data.set(this.root(uUID) + ".seconds", (Object)7200);
            this.renderDaily(player, menu, true);
            if (menu.inv.getItem(2).getType() != Material.LIME_SHULKER_BOX || menu.inv.getItem(this.daySlot(1)).getType() != Material.LIME_SHULKER_BOX) {
                throw new IllegalStateException("Rendered ready-to-claim state missing");
            }
            ++n;
            object2 = this.reserve(player, "synthetic-audit", "none", false);
            try {
                this.reserve(player, "synthetic-audit", "none", false);
                throw new AssertionError((Object)"Duplicate reservation accepted");
            }
            catch (IllegalStateException illegalStateException) {
                ++n;
                int[] nArray = new int[]{0};
                this.step((String)object2, "idempotency", () -> {
                    nArray[0] = nArray[0] + 1;
                });
                this.step((String)object2, "idempotency", () -> {
                    nArray[0] = nArray[0] + 1;
                });
                if (nArray[0] != 1) {
                    throw new IllegalStateException("Duplicate delivery");
                }
                ++n;
                this.data.set("transactions." + (String)object2 + ".steps.uncertain", (Object)"STARTED");
                this.dirty = true;
                this.saveRequired();
                try {
                    this.step((String)object2, "uncertain", () -> {
                        nArray[0] = nArray[0] + 1;
                    });
                    throw new AssertionError((Object)"Uncertain step was replayed");
                }
                catch (IllegalStateException illegalStateException2) {
                    ++n;
                    YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)new File(this.plugin.getDataFolder(), "platform-data.yml"));
                    if (!((String)object2).equals(yamlConfiguration.getString(this.root(uUID) + ".pending")) || !"STARTED".equals(yamlConfiguration.getString("transactions." + (String)object2 + ".steps.uncertain"))) {
                        throw new IllegalStateException("Pending delivery lost across reload");
                    }
                    ++n;
                    this.busy.remove(uUID);
                    this.data.set(this.root(uUID), null);
                    if (object2 != null) {
                        this.data.set("transactions." + (String)object2, null);
                    }
                    this.dirty = true;
                    this.saveRequired();
                }
            }
        }
        catch (Throwable throwable) {
            this.busy.remove(uUID);
            this.data.set(this.root(uUID), null);
            if (object2 != null) {
                this.data.set("transactions." + (String)object2, null);
            }
            this.dirty = true;
            this.saveRequired();
            throw throwable;
        }
        commandSender.sendMessage("RANK PLATFORM AUDIT PASS: checks=" + n + " rankUpgrades=true differenceOnly=true expiryPreserved=true noDuplicateUpgradeBonuses=true personal30DayCycle=true missedDaysRetained=true twoHoursPerDay=true noRealPlayerCharges=true referenceStyleMaterials=true protectedPreviews=true");
        RankCosmeticIcons.audit(this);
        RankBattlePassHub.audit(commandSender);
    }

    private /* synthetic */ void lambda$click$0(Player player, Menu menu, int n, InventoryClickEvent inventoryClickEvent) {
        if (RankBattlePassHub.route(player, menu, n)) {
            return;
        }
        if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder() != menu) {
            return;
        }
        try {
            switch (menu.kind) {
                case "ranks": {
                    if (n == 2 || n == 6) {
                        this.showRanks(player, n == 6);
                        break;
                    }
                    if (n == 46) {
                        ActiveRank activeRank = this.activeRank(player);
                        if (activeRank != null) {
                            this.confirm(player, activeRank.id(), activeRank.seasonal());
                            break;
                        }
                        this.message(player, "&eNo active paid rank is available to renew.");
                        break;
                    }
                    if (n == 48) {
                        this.cosmetics(player, 0);
                        break;
                    }
                    if (n == 50) {
                        this.daily(player);
                        break;
                    }
                    for (int i = 0; i < RANK_SLOTS.length; ++i) {
                        if (n != RANK_SLOTS[i]) continue;
                        if (inventoryClickEvent.getClick() == ClickType.RIGHT) {
                            this.preview(player, RANKS.get(i), menu.seasonal);
                            continue;
                        }
                        this.confirm(player, RANKS.get(i), menu.seasonal);
                    }
                    break;
                }
                case "preview": {
                    if (n == 49) {
                        this.showRanks(player, menu.seasonal);
                        break;
                    }
                    if (n != 45 || !this.rank(menu.rank).contains("kit")) break;
                    player.closeInventory();
                    player.performCommand("kit claim " + this.rank(menu.rank).getString("kit"));
                    break;
                }
                case "confirm": {
                    if (n == 15) {
                        this.showRanks(player, menu.seasonal);
                        break;
                    }
                    if (n != 11) break;
                    this.purchase(player, menu.rank, menu.seasonal, menu.quoteKey);
                    break;
                }
                case "daily": {
                    if (n == 45) {
                        this.showRanks(player, false);
                        break;
                    }
                    if (n == 53) {
                        player.closeInventory();
                        break;
                    }
                    if (n == 2) {
                        this.claim(player, this.day(player.getUniqueId()));
                        break;
                    }
                    int n2 = this.dayAt(n);
                    if (n2 > 0) {
                        this.claim(player, n2);
                    }
                    break;
                }
                case "cosmetic-slots": {
                    if (n == 49) {
                        this.cosmetics(player, 0);
                        break;
                    }
                    int n3 = n / 9 - 1;
                    int n4 = n % 9 - 1;
                    int n5 = n3 * 7 + n4;
                    if (n3 >= 0 && n3 < 4 && n4 >= 0 && n4 < 7 && n5 < menu.selections.size()) {
                        RankCosmetics.Selection selection = menu.selections.get(n5);
                        RankCosmetics.Selection selection2 = this.benefits.selection(player, selection.cycle(), selection.slot());
                        if (selection2 != null && selection2.ready()) {
                            this.cosmetics(player, 0, selection2.cycle(), selection2.slot());
                            break;
                        }
                        this.message(player, "&e" + (selection2 == null ? "This rank selection is no longer active." : this.benefits.changeStatus(selection2)));
                    }
                    break;
                }
                case "cosmetics": {
                    if (n == 49) {
                        this.showRanks(player, false);
                        break;
                    }
                    if (n == 47) {
                        this.selectionMenu(player);
                        break;
                    }
                    if (n == 45 && menu.page > 0) {
                        this.cosmetics(player, menu.page - 1, menu.replacingCycle, menu.replacingSlot);
                        break;
                    }
                    if (n == 53) {
                        this.cosmetics(player, menu.page + 1, menu.replacingCycle, menu.replacingSlot);
                        break;
                    }
                    int n6 = n / 9 - 1;
                    int n7 = n % 9 - 1;
                    int n8 = menu.page * 28 + n6 * 7 + n7;
                    if (n6 < 0 || n6 >= 4 || n7 < 0 || n7 >= 7 || n8 >= this.cosmetics().size()) break;
                    this.unlock(player, this.cosmetics().get(n8), menu.replacingCycle, menu.replacingSlot);
                }
            }
        }
        catch (Exception exception) {
            this.plugin.getLogger().log(Level.SEVERE, "Rank menu action failed", exception);
            this.message(player, "&cThis action could not complete. Please contact staff.");
        }
    }

    static final class Menu
    implements InventoryHolder {
        final UUID owner;
        final String kind;
        final String rank;
        final boolean seasonal;
        final int page;
        Inventory inv;
        String quoteKey = "";
        String replacingCycle;
        int replacingSlot = -1;
        List<RankCosmetics.Selection> selections = List.of();

        Menu(Player player, String string, String string2, boolean bl, int n) {
            this.owner = player.getUniqueId();
            this.kind = string;
            this.rank = string2;
            this.seasonal = bl;
            this.page = n;
        }

        public Inventory getInventory() {
            return this.inv;
        }
    }

    record ActiveRank(String id, boolean seasonal, Instant expiry) {
    }

    record Quote(String target, boolean seasonal, String source, int price, Instant expiry, boolean allowed, String reason) {
        boolean upgrade() {
            return !this.source.isEmpty() && !this.source.equals(this.target);
        }

        boolean renewal() {
            return !this.source.isEmpty() && this.source.equals(this.target);
        }

        String key() {
            return this.target + ":" + this.seasonal + ":" + this.source + ":" + this.price + ":" + String.valueOf(this.expiry) + ":" + this.allowed;
        }
    }
}

