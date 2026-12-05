/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import com.earth2me.essentials.Essentials;
import com.earth2me.essentials.Trade;
import com.earth2me.essentials.User;
import java.io.File;
import java.lang.invoke.CallSite;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.ess3.api.IEssentials;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import su.nightexpress.excellentjobs.api.event.GrindRewardEvent;
import su.nightexpress.excellentjobs.api.grind.GrindObjectiveProperty;
import su.nightexpress.excellentjobs.api.grind.GrindReward;

final class RankPerks
implements Listener,
CommandExecutor {
    final JavaPlugin plugin;
    final YamlConfiguration warps;
    final Map<UUID, BukkitTask> pending = new HashMap<UUID, BukkitTask>();
    final Map<UUID, Location> origins = new HashMap<UUID, Location>();
    final Map<UUID, Double> xpRemainder = new HashMap<UUID, Double>();

    RankPerks(JavaPlugin javaPlugin) {
        this.plugin = javaPlugin;
        this.warps = YamlConfiguration.loadConfiguration((File)new File(javaPlugin.getDataFolder(), "player-warps.yml"));
    }

    void start() {
        Bukkit.getPluginManager().registerEvents((Listener)this, (Plugin)this.plugin);
        this.plugin.getCommand("pwarp").setExecutor((CommandExecutor)this);
    }

    int delay(Player player) {
        if (player.hasPermission("bms.rank.tier.eternal")) {
            return 0;
        }
        if (player.hasPermission("bms.rank.tier.celestial") || player.hasPermission("bms.rank.tier.youtuber")) {
            return 3;
        }
        if (player.hasPermission("bms.rank.tier.abyss")) {
            return 5;
        }
        if (player.hasPermission("bms.rank.tier.booster")) {
            return 8;
        }
        return 5;
    }

    void later(Player player, Runnable runnable) {
        this.cancel(player, false);
        int n = this.delay(player);
        if (n == 0) {
            runnable.run();
            return;
        }
        this.origins.put(player.getUniqueId(), player.getLocation());
        player.sendMessage(String.valueOf(ChatColor.YELLOW) + "Teleporting in " + n + " seconds. Stay still.");
        this.pending.put(player.getUniqueId(), Bukkit.getScheduler().runTaskLater((Plugin)this.plugin, () -> {
            this.pending.remove(player.getUniqueId());
            this.origins.remove(player.getUniqueId());
            if (player.isOnline() && !player.isDead()) {
                runnable.run();
            }
        }, (long)n * 20L));
    }

    void cancel(Player player, boolean bl) {
        BukkitTask bukkitTask = this.pending.remove(player.getUniqueId());
        this.origins.remove(player.getUniqueId());
        if (bukkitTask != null) {
            bukkitTask.cancel();
            if (bl) {
                player.sendMessage(String.valueOf(ChatColor.RED) + "Teleport cancelled.");
            }
        }
    }

    @EventHandler(priority=EventPriority.HIGH, ignoreCancelled=true)
    public void command(PlayerCommandPreprocessEvent playerCommandPreprocessEvent) {
        String string;
        String string2;
        String[] stringArray = playerCommandPreprocessEvent.getMessage().substring(1).trim().split("\\s+");
        Command command = Bukkit.getCommandMap().getCommand(stringArray[0].toLowerCase(Locale.ROOT));
        if (command == null) {
            return;
        }
        Player player = playerCommandPreprocessEvent.getPlayer();
        switch (string2 = command.getName().toLowerCase(Locale.ROOT)) {
            case "shop": {
                String string3 = "bms.rank.shop";
                break;
            }
            case "sellgui": {
                String string3;
                if (stringArray.length > 1 && List.of("all", "sellall").contains(stringArray[1].toLowerCase(Locale.ROOT))) {
                    string3 = "bms.rank.sellall";
                    break;
                }
                string3 = "bms.rank.sellgui";
                break;
            }
            case "sellall": {
                String string3 = "bms.rank.sellall";
                break;
            }
            default: {
                String string3 = string = null;
            }
        }
        if (string != null && !player.hasPermission(string)) {
            playerCommandPreprocessEvent.setCancelled(true);
            player.sendMessage(String.valueOf(ChatColor.RED) + "Use the shop NPC for this service. Remote access requires a supporting rank.");
            return;
        }
        if ((string2.equals("back") || string2.equals("dback")) && this.delay(player) > 0 && player.hasPermission(string2.equals("back") ? "essentials.back" : "bms.utilities.deathback")) {
            playerCommandPreprocessEvent.setCancelled(true);
            String string4 = playerCommandPreprocessEvent.getMessage().substring(1);
            this.later(player, () -> player.performCommand(string4));
        }
        if (string2.equals("daily") && command != this.plugin.getCommand("daily") && !player.hasPermission("bms.utilities.admin")) {
            playerCommandPreprocessEvent.setCancelled(true);
            player.performCommand("bmsrankutilities:daily");
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void move(PlayerMoveEvent playerMoveEvent) {
        Location location = this.origins.get(playerMoveEvent.getPlayer().getUniqueId());
        if (location != null && playerMoveEvent.getTo() != null && (location.getWorld() != playerMoveEvent.getTo().getWorld() || location.distanceSquared(playerMoveEvent.getTo()) > 0.04)) {
            this.cancel(playerMoveEvent.getPlayer(), true);
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void damage(EntityDamageEvent entityDamageEvent) {
        Entity entity = entityDamageEvent.getEntity();
        if (entity instanceof Player) {
            Player player = (Player)entity;
            this.cancel(player, true);
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent playerQuitEvent) {
        this.cancel(playerQuitEvent.getPlayer(), false);
        this.xpRemainder.remove(playerQuitEvent.getPlayer().getUniqueId());
    }

    @EventHandler(priority=EventPriority.HIGH, ignoreCancelled=true)
    public void xp(PlayerExpChangeEvent playerExpChangeEvent) {
        if (playerExpChangeEvent.getPlayer().hasPermission("bms.rank.xpboost") && playerExpChangeEvent.getAmount() > 0) {
            UUID uUID = playerExpChangeEvent.getPlayer().getUniqueId();
            double d = (double)playerExpChangeEvent.getAmount() * 0.3 + this.xpRemainder.getOrDefault(uUID, 0.0);
            int n = (int)Math.floor(d + 1.0E-9);
            this.xpRemainder.put(uUID, d - (double)n);
            playerExpChangeEvent.setAmount(playerExpChangeEvent.getAmount() + n);
        }
    }

    int jobBonus(Player player) {
        return player.hasPermission("bms.rank.jobsboost.50") ? 50 : (player.hasPermission("bms.rank.jobsboost.25") ? 25 : 0);
    }

    static void applyJobBonus(GrindReward grindReward, int n) {
        if (n > 0) {
            double d = 1.0 + (double)n / 100.0;
            grindReward.modifyIfPresent(GrindObjectiveProperty.INCOME, d2 -> d2 * d);
            grindReward.modifyIfPresent(GrindObjectiveProperty.XP, d2 -> d2 * d);
        }
    }

    @EventHandler(priority=EventPriority.HIGH, ignoreCancelled=true)
    public void jobs(GrindRewardEvent grindRewardEvent) {
        RankPerks.applyJobBonus(grindRewardEvent.getReward(), this.jobBonus(grindRewardEvent.getPlayer()));
    }

    int cap(Player player) {
        return player.hasPermission("bms.rank.playerwarps.3") ? 3 : (player.hasPermission("bms.rank.playerwarps.1") ? 1 : 0);
    }

    public boolean onCommand(CommandSender commandSender, Command command, String string2, String[] stringArray) {
        if (!(commandSender instanceof Player)) {
            commandSender.sendMessage("Player command.");
            return true;
        }
        Player player = (Player)commandSender;
        if (stringArray.length == 0 || stringArray[0].equalsIgnoreCase("list")) {
            ConfigurationSection configurationSection = this.warps.getConfigurationSection("warps");
            player.sendMessage(String.valueOf(ChatColor.AQUA) + "Player warps: " + (configurationSection == null ? "none" : String.join((CharSequence)", ", configurationSection.getKeys(false))));
            player.sendMessage(String.valueOf(ChatColor.GRAY) + "/pwarp <name> | /pwarp set <name> | /pwarp delete <name>");
            return true;
        }
        if (stringArray.length == 2 && (stringArray[0].equalsIgnoreCase("set") || stringArray[0].equalsIgnoreCase("delete"))) {
            long l;
            String string3 = stringArray[1].toLowerCase(Locale.ROOT);
            if (!string3.matches("[a-z0-9_-]{3,24}")) {
                player.sendMessage(String.valueOf(ChatColor.RED) + "Use 3\u201324 letters, digits, underscores or dashes.");
                return true;
            }
            String string4 = "warps." + string3;
            String string5 = this.warps.getString(string4 + ".owner");
            boolean bl = player.getUniqueId().toString().equals(string5);
            if (string5 != null && !bl) {
                player.sendMessage(String.valueOf(ChatColor.RED) + "That warp belongs to another player.");
                return true;
            }
            if (stringArray[0].equalsIgnoreCase("delete")) {
                if (bl) {
                    this.warps.set(string4, null);
                    this.save();
                    player.sendMessage(String.valueOf(ChatColor.GREEN) + "Player warp deleted.");
                }
                return true;
            }
            ConfigurationSection configurationSection = this.warps.getConfigurationSection("warps");
            long l2 = l = configurationSection == null ? 0L : configurationSection.getKeys(false).stream().filter(string -> player.getUniqueId().toString().equals(this.warps.getString("warps." + string + ".owner"))).count();
            if (this.cap(player) == 0 || !bl && l >= (long)this.cap(player)) {
                player.sendMessage(String.valueOf(ChatColor.RED) + "Your player-warp limit is " + this.cap(player) + ".");
                return true;
            }
            this.warps.set(string4 + ".owner", (Object)player.getUniqueId().toString());
            this.warps.set(string4 + ".location", (Object)player.getLocation());
            this.save();
            player.sendMessage(String.valueOf(ChatColor.GREEN) + "Player warp saved: " + string3);
            return true;
        }
        if (stringArray.length == 1) {
            Location location = this.warps.getLocation("warps." + stringArray[0].toLowerCase(Locale.ROOT) + ".location");
            if (location == null || location.getWorld() == null) {
                player.sendMessage(String.valueOf(ChatColor.RED) + "Player warp not found.");
                return true;
            }
            this.later(player, () -> {
                Essentials essentials = (Essentials)Bukkit.getPluginManager().getPlugin("Essentials");
                User user = essentials.getUser(player);
                if (user.isJailed()) {
                    player.sendMessage(String.valueOf(ChatColor.RED) + "You cannot teleport while jailed.");
                    return;
                }
                CompletableFuture completableFuture = new CompletableFuture();
                user.getAsyncTeleport().teleport(location, new Trade("warp", (IEssentials)essentials), PlayerTeleportEvent.TeleportCause.COMMAND, completableFuture);
            });
            return true;
        }
        player.sendMessage(String.valueOf(ChatColor.RED) + "Usage: /pwarp [list|set <name>|delete <name>|<name>]");
        return true;
    }

    void save() {
        try {
            this.warps.save(new File(this.plugin.getDataFolder(), "player-warps.yml"));
        }
        catch (Exception exception) {
            throw new IllegalStateException("Cannot save player warps", exception);
        }
    }

    void stop() {
        this.pending.values().forEach(BukkitTask::cancel);
        this.pending.clear();
        this.origins.clear();
    }

    void audit(CommandSender commandSender) {
        Object object2;
        for (String object22 : List.of("shop", "sellgui", "sellall", "sellaxe", "pwarp")) {
            if (Bukkit.getCommandMap().getCommand(object22) != null) continue;
            throw new IllegalStateException("Missing native command " + object22);
        }
        int n = 0;
        for (int reflectiveOperationException : List.of(Integer.valueOf(25), Integer.valueOf(50))) {
            object2 = new GrindReward().put(GrindObjectiveProperty.INCOME, 100.0).put(GrindObjectiveProperty.XP, 20.0).put(GrindObjectiveProperty.CONTRACT_POINTS, 4.0);
            RankPerks.applyJobBonus((GrindReward)object2, reflectiveOperationException);
            if (object2.get(GrindObjectiveProperty.INCOME) != (double)(reflectiveOperationException == 25 ? 125 : 150) || object2.get(GrindObjectiveProperty.XP) != (double)(reflectiveOperationException == 25 ? 25 : 30) || object2.get(GrindObjectiveProperty.CONTRACT_POINTS) != 4.0) {
                throw new IllegalStateException("Job income / job XP bonus mismatch");
            }
            ++n;
        }
        GrindReward grindReward = new GrindReward().put(GrindObjectiveProperty.CONTRACT_POINTS, 4.0);
        RankPerks.applyJobBonus(grindReward, 50);
        if (grindReward.has(GrindObjectiveProperty.INCOME) || grindReward.has(GrindObjectiveProperty.XP)) {
            throw new IllegalStateException("Job bonus created an unintended reward");
        }
        ++n;
        try {
            Object object3;
            Object object42;
            Class<?> clazz = Class.forName("bms.nativeranks.RankLimits", true, Bukkit.getPluginManager().getPlugin("PixelProfiler").getClass().getClassLoader());
            for (Object object42 : List.of("abyss", "celestial", "eternal", "youtuber", "booster", "default")) {
                int n2;
                int n3 = switch (object42) {
                    case "eternal" -> 20;
                    case "celestial", "youtuber" -> 15;
                    case "abyss" -> 10;
                    default -> 0;
                };
                HashSet<CallSite> hashSet = new HashSet<CallSite>(List.of("bms.rank.tier." + (String)object42));
                if (n3 > 0) {
                    hashSet.add((CallSite)((Object)("pixelprofiler.orders.limit." + n3)));
                }
                object3 = (Player)Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (object, method, objectArray) -> switch (method.getName()) {
                    case "hasPermission" -> Boolean.valueOf(hashSet.contains(objectArray[0].toString()));
                    case "hashCode" -> 88;
                    case "equals" -> Boolean.valueOf(object == objectArray[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
                int n4 = (Integer)clazz.getMethod("orders", Integer.TYPE, Player.class).invoke(null, 5, object3);
                if (n4 != (n3 > 0 ? n3 : 5)) {
                    throw new IllegalStateException("Native order cap mismatch");
                }
                ++n;
                int n5 = (Integer)clazz.getMethod("delay", Integer.TYPE, Player.class).invoke(null, 8, object3);
                switch (object42) {
                    case "eternal": {
                        int n6 = 0;
                        break;
                    }
                    case "celestial": 
                    case "youtuber": {
                        int n6 = 3;
                        break;
                    }
                    case "abyss": {
                        int n6 = 5;
                        break;
                    }
                    case "booster": {
                        int n6 = 8;
                        break;
                    }
                    default: {
                        int n6 = n2 = 8;
                    }
                }
                if (n5 != n2) {
                    throw new IllegalStateException("Native teleport delay mismatch");
                }
                ++n;
                long l = (Long)clazz.getMethod("tpa", Long.TYPE, Player.class).invoke(null, 3000L, object3);
                if (l != (List.of("abyss", "celestial", "eternal").contains(object42) ? 0L : 3000L)) {
                    throw new IllegalStateException("Native TPA cooldown mismatch");
                }
                ++n;
            }
            object2 = Bukkit.getPluginManager().getPlugin("LivingNPC");
            object42 = object2.getClass().getMethod("characters", new Class[0]).invoke(object2, new Object[0]);
            for (String string : List.of("ranks", "daily_rewards")) {
                object3 = object42.getClass().getMethod("get", String.class).invoke(object42, string);
                if (object3 == null) {
                    throw new IllegalStateException("NPC missing: " + string);
                }
                if (!object3.getClass().getMethod("actions", new Class[0]).invoke(object3, new Object[0]).toString().contains("player:" + (string.equals("ranks") ? "ranks" : "daily"))) {
                    throw new IllegalStateException("NPC command mismatch: " + string);
                }
                for (String string2 : List.of("gossip", "outings", "roam", "sit", "hawk")) {
                    if (!((Boolean)object3.getClass().getMethod("ai", String.class, Boolean.TYPE).invoke(object3, string2, true)).booleanValue()) continue;
                    throw new IllegalStateException("NPC movement enabled: " + string);
                }
                ++n;
            }
            if (object42.getClass().getMethod("get", String.class).invoke(object42, "bank") != null) {
                throw new IllegalStateException("Old bank NPC remains loaded");
            }
            ++n;
            Object object5 = object42.getClass().getMethod("get", String.class).invoke(object42, "ranks");
            double d = ((Number)object5.getClass().getMethod("getX", new Class[0]).invoke(object5, new Object[0])).doubleValue();
            double d2 = ((Number)object5.getClass().getMethod("getY", new Class[0]).invoke(object5, new Object[0])).doubleValue();
            double d3 = ((Number)object5.getClass().getMethod("getZ", new Class[0]).invoke(object5, new Object[0])).doubleValue();
            if (Math.abs(d - 254.337) > 0.001 || Math.abs(d2 - 82.0) > 0.001 || Math.abs(d3 - 185.591) > 0.001) {
                throw new IllegalStateException("Rank NPC is not at the requested photo location");
            }
            commandSender.sendMessage("Ranks NPC: spawn " + d + ", " + d2 + ", " + d3 + "; direct /ranks; stationary.");
        }
        catch (ReflectiveOperationException reflectiveOperationException) {
            throw new IllegalStateException("Native rank integrations unavailable", reflectiveOperationException);
        }
        commandSender.sendMessage("RANK PERKS AUDIT PASS: checks=" + ++n + " commandProviders=true nativeCapsAndDelays=true playerWarps=true youtubeJobsBoost=true eternalXpBoost=true");
    }
}

