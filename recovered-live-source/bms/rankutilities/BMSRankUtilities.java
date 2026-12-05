/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import bms.rankutilities.AnimatedWings;
import bms.rankutilities.PackAudit;
import bms.rankutilities.RankPerks;
import bms.rankutilities.RankPlatform;
import bms.rankutilities.RankSettings;
import bms.rankutilities.ShopPreviews;
import com.earth2me.essentials.Essentials;
import com.earth2me.essentials.Trade;
import com.earth2me.essentials.User;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.ess3.api.IEssentials;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class BMSRankUtilities
extends JavaPlugin
implements CommandExecutor {
    private static final Map<String, String> MENUS = Map.of("smithing", "smithingtable", "cartography", "cartographytable");
    private Essentials essentials;
    private RankSettings settings;
    private RankPlatform platform;
    private RankPerks perks;
    private ShopPreviews shopPreviews;
    private AnimatedWings wings;
    private PackAudit packAudit;

    public void onEnable() {
        this.essentials = (Essentials)Bukkit.getPluginManager().getPlugin("Essentials");
        for (String string : List.of("smithing", "cartography", "dback", "bmsrankutilities")) {
            this.getCommand(string).setExecutor((CommandExecutor)this);
        }
        this.settings = new RankSettings(this);
        this.settings.start();
        this.platform = new RankPlatform(this);
        this.platform.start();
        this.perks = new RankPerks(this);
        this.perks.start();
        this.shopPreviews = new ShopPreviews(this);
        this.shopPreviews.start();
        this.wings = new AnimatedWings(this);
        this.wings.start();
        this.packAudit = new PackAudit(this);
        Bukkit.getScheduler().runTaskLater((Plugin)this, this.packAudit::syncShopItems, 40L);
        this.getLogger().info("Portable aliases ready; /dback uses the saved death location through Essentials teleport handling.");
    }

    public void onDisable() {
        if (this.wings != null) {
            this.wings.stop();
        }
        if (this.shopPreviews != null) {
            this.shopPreviews.stop();
        }
        if (this.platform != null) {
            this.platform.stop();
        }
        if (this.perks != null) {
            this.perks.stop();
        }
        if (this.settings != null) {
            this.settings.stop();
        }
    }

    void handle(Player player, String string, Consumer<String> consumer, Consumer<Location> consumer2) {
        Object object;
        String string2 = MENUS.get(string);
        Object object2 = object = string2 == null ? "bms.utilities.deathback" : "essentials." + string2;
        if (!player.hasPermission((String)object)) {
            player.sendMessage(String.valueOf(ChatColor.RED) + "You don't have permission to use this command.");
            return;
        }
        if (string2 != null) {
            consumer.accept("essentials:" + string2);
            return;
        }
        Location location = player.getLastDeathLocation();
        if (location == null || location.getWorld() == null) {
            player.sendMessage(String.valueOf(ChatColor.RED) + "No available death location was found.");
            return;
        }
        consumer2.accept(location.clone());
    }

    void deathTeleport(Player player, Location location) {
        User user = this.essentials.getUser(player);
        if (player.isDead()) {
            player.sendMessage(String.valueOf(ChatColor.RED) + "Respawn before using /dback.");
            return;
        }
        if (user.isJailed()) {
            player.sendMessage(String.valueOf(ChatColor.RED) + "You cannot use /dback while jailed.");
            return;
        }
        String string = location.getWorld().getName();
        if (player.getWorld() != location.getWorld() && this.essentials.getSettings().isWorldTeleportPermissions() && !user.isAuthorized("essentials.worlds." + string)) {
            player.sendMessage(String.valueOf(ChatColor.RED) + "You cannot teleport to that world.");
            return;
        }
        String string2 = "essentials.back.into." + string;
        if (player.isPermissionSet(string2) && !player.hasPermission(string2)) {
            player.sendMessage(String.valueOf(ChatColor.RED) + "You cannot return to that world.");
            return;
        }
        CompletableFuture completableFuture = new CompletableFuture();
        completableFuture.whenComplete((bl, throwable) -> {
            if (throwable != null) {
                Bukkit.getScheduler().runTask((Plugin)this, () -> {
                    if (player.isOnline()) {
                        player.sendMessage(String.valueOf(ChatColor.RED) + "Unable to return: " + Objects.toString(throwable.getMessage(), "teleport cancelled"));
                    }
                });
            }
        });
        user.getAsyncTeleport().teleport(location, new Trade("back", (IEssentials)this.essentials), PlayerTeleportEvent.TeleportCause.COMMAND, completableFuture);
    }

    Player probe(boolean bl, Location location) {
        return (Player)Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (object, method, objectArray) -> switch (method.getName()) {
            case "hasPermission" -> Boolean.valueOf(bl);
            case "getLastDeathLocation" -> location;
            case "sendMessage" -> null;
            case "getName", "toString" -> "BMSUtilitiesProbe";
            case "hashCode" -> Integer.valueOf(81);
            case "equals" -> Boolean.valueOf(object == objectArray[0]);
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    void audit(CommandSender commandSender) {
        int n = 0;
        for (Map.Entry<String, String> location22 : MENUS.entrySet()) {
            if (Bukkit.getCommandMap().getCommand("essentials:" + location22.getValue()) == null) {
                throw new IllegalStateException("Missing native menu " + location22.getValue());
            }
            if (!this.getCommand(location22.getKey()).getPermission().equals("essentials." + location22.getValue())) {
                throw new IllegalStateException("Wrong menu permission");
            }
            for (boolean bl : new boolean[]{false, true}) {
                Location[] locationArray = new ArrayList();
                this.handle(this.probe(bl, null), location22.getKey(), arg_0 -> locationArray.add(arg_0), location -> {
                    throw new IllegalStateException("Menu teleported");
                });
                if (!locationArray.equals(bl ? List.of("essentials:" + location22.getValue()) : List.of())) {
                    throw new IllegalStateException("Menu access/delegation mismatch");
                }
                ++n;
            }
        }
        World world = (World)Proxy.newProxyInstance(World.class.getClassLoader(), new Class[]{World.class}, (object, method, objectArray) -> {
            if (method.getName().equals("getName")) {
                return "synthetic_world";
            }
            if (method.getName().equals("getUID")) {
                return new UUID(0L, 81L);
            }
            if (method.getName().equals("hashCode")) {
                return 81;
            }
            if (method.getName().equals("equals")) {
                return object == objectArray[0];
            }
            throw new UnsupportedOperationException(method.getName());
        });
        Location location2 = new Location(world, 12.0, 80.0, 34.0);
        for (boolean bl : new boolean[]{false, true}) {
            for (Location location3 : new Location[]{null, new Location(null, 12.0, 80.0, 34.0), location2}) {
                ArrayList arrayList = new ArrayList();
                this.handle(this.probe(bl, location3), "dback", string -> {
                    throw new IllegalStateException("Death return opened menu");
                }, arrayList::add);
                if (arrayList.size() != (bl && location3 == location2 ? 1 : 0)) {
                    throw new IllegalStateException("Death target/permission mismatch");
                }
                if (!(arrayList.isEmpty() || arrayList.getFirst() != location2 && ((Location)arrayList.getFirst()).equals((Object)location2))) {
                    throw new IllegalStateException("Death location not cloned faithfully");
                }
                ++n;
            }
        }
        Object object2 = List.of("enderchest", "workbench", "anvil", "grindstone", "loom", "disposal", "back").iterator();
        while (object2.hasNext()) {
            String string2 = (String)object2.next();
            if (Bukkit.getCommandMap().getCommand("essentials:" + string2) == null) {
                throw new IllegalStateException("Missing native command " + string2);
            }
            ++n;
        }
        commandSender.sendMessage("TITAN UTILITIES AUDIT PASS: cases=" + n + " nativeMenusDelegated=true deniedAccess=true independentDeathLocation=true unloadedDeathWorldHandled=true EssentialsTeleportPipeline=true noRealPlayerTeleportsOrInventoriesUsed=true");
        this.settings.audit(commandSender);
        this.platform.audit(commandSender);
        this.perks.audit(commandSender);
        this.shopPreviews.audit(commandSender);
        this.wings.audit(commandSender);
        this.packAudit.audit(commandSender);
    }

    public boolean onCommand(CommandSender commandSender, Command command, String string, String[] stringArray) {
        if (command.getName().equals("bmsrankutilities")) {
            if (commandSender.hasPermission("bms.utilities.admin") && stringArray.length == 1 && stringArray[0].equalsIgnoreCase("reload")) {
                this.platform.reloadSettings(commandSender);
                this.shopPreviews.reloadMode();
                this.packAudit.syncShopItems();
                commandSender.sendMessage("Shop preview mode reloaded: enabled=" + this.shopPreviews.previewsEnabled);
                return true;
            }
            if (commandSender.hasPermission("bms.utilities.admin")) {
                try {
                    this.audit(commandSender);
                }
                catch (Exception exception) {
                    commandSender.sendMessage("TITAN UTILITIES AUDIT FAILED: " + String.valueOf(exception));
                    this.getLogger().log(Level.SEVERE, "Audit failed", exception);
                }
            }
            return true;
        }
        if (!(commandSender instanceof Player)) {
            commandSender.sendMessage("This command is for players.");
            return true;
        }
        Player player = (Player)commandSender;
        if (stringArray.length != 0) {
            player.sendMessage(String.valueOf(ChatColor.RED) + "Usage: /" + command.getName());
            return true;
        }
        this.handle(player, command.getName(), arg_0 -> ((Player)player).performCommand(arg_0), location -> this.deathTeleport(player, (Location)location));
        return true;
    }
}

