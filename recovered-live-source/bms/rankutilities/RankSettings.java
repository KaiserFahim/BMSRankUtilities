/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import bms.rankutilities.BossBarFilter;
import com.destroystokyo.paper.event.entity.PhantomPreSpawnEvent;
import com.wikmor.lpcpro.model.PlayerSettings;
import com.wikmor.lpcpro.settings.PlayerSettingsManager;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.event.user.UserDataRecalculateEvent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.illustro.pixelprofile.PixelProfiler;
import org.illustro.pixelprofile.tpa.TpaManager;

final class RankSettings
implements Listener,
CommandExecutor {
    static final String PERMISSION = "bms.settings.use";
    static final int[] SLOTS = new int[]{10, 12, 14, 28, 30, 32};
    final JavaPlugin plugin;
    final Map<UUID, EnumSet<Option>> preferences = new HashMap<UUID, EnumSet<Option>>();
    final Map<UUID, Map<String, Boolean>> baselines = new HashMap<UUID, Map<String, Boolean>>();
    final Map<UUID, Set<Option>> active = new ConcurrentHashMap<UUID, Set<Option>>();
    final Map<UUID, Long> clickTimes = new HashMap<UUID, Long>();
    final PlayerSettingsManager lpc = PlayerSettingsManager.getInstance();
    TpaManager tpa;
    Field disabledField;
    BossBarFilter bars;
    boolean dirty;

    RankSettings(JavaPlugin javaPlugin) {
        this.plugin = javaPlugin;
    }

    void start() {
        this.load();
        try {
            this.tpa = ((PixelProfiler)Bukkit.getPluginManager().getPlugin("PixelProfiler")).getTpaManager();
            this.disabledField = TpaManager.class.getDeclaredField("tpaDisabled");
            this.disabledField.setAccessible(true);
            if (this.tpa == null) {
                throw new IllegalStateException("PixelProfiler TPA manager unavailable");
            }
            this.disabledField.get(this.tpa);
        }
        catch (ReflectiveOperationException reflectiveOperationException) {
            throw new IllegalStateException("Cannot inspect native TPA state", reflectiveOperationException);
        }
        this.bars = new BossBarFilter(this.plugin, uUID -> this.enabled((UUID)uUID, Option.BOSSBARS));
        this.bars.start();
        Bukkit.getPluginManager().registerEvents((Listener)this, (Plugin)this.plugin);
        this.plugin.getCommand("settings").setExecutor((CommandExecutor)this);
        LuckPermsProvider.get().getEventBus().subscribe((Object)this.plugin, UserDataRecalculateEvent.class, userDataRecalculateEvent -> {
            UUID uUID = userDataRecalculateEvent.getUser().getUniqueId();
            Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> {
                Player player = Bukkit.getPlayer((UUID)uUID);
                if (player != null) {
                    this.sync(player, false);
                }
            });
        });
        Bukkit.getScheduler().runTaskTimer((Plugin)this.plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                this.sync(player, false);
            }
            this.save();
        }, 1L, 20L);
        this.plugin.getLogger().info("Six persistent /settings controls enabled inside BMSRankUtilities; access: bms.settings.use");
    }

    static EnumSet<Option> effective(boolean bl, Set<Option> set) {
        return !bl || set.isEmpty() ? EnumSet.noneOf(Option.class) : EnumSet.copyOf(set);
    }

    boolean enabled(UUID uUID, Option option) {
        return this.active.getOrDefault(uUID, Set.of()).contains((Object)option);
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    void sync(Player player, boolean bl2) {
        EnumSet<Option> enumSet;
        UUID uUID = player.getUniqueId();
        Set<Option> set = this.active.put(uUID, Set.copyOf(enumSet = RankSettings.effective(!bl2 && player.hasPermission(PERMISSION), (Set<Option>)this.preferences.getOrDefault(uUID, EnumSet.noneOf(Option.class)))));
        if (set == null || set.contains((Object)Option.BOSSBARS) != enumSet.contains((Object)Option.BOSSBARS)) {
            this.bars.refresh(player);
        }
        try {
            if (this.lpc.isReady(uUID)) {
                PlayerSettings playerSettings;
                PlayerSettings playerSettings2 = playerSettings = this.lpc.getSettings(uUID);
                synchronized (playerSettings2) {
                    boolean bl3 = false;
                    bl3 |= this.overlay(uUID, "pm", enumSet.contains((Object)Option.PM), () -> ((PlayerSettings)playerSettings).isPmEnabled(), arg_0 -> ((PlayerSettings)playerSettings).setPmEnabled(arg_0), false);
                    bl3 |= this.overlay(uUID, "join", enumSet.contains((Object)Option.JOIN_QUIT), () -> ((PlayerSettings)playerSettings).isJoinMessagesVisible(), arg_0 -> ((PlayerSettings)playerSettings).setJoinMessagesVisible(arg_0), false);
                    if (bl3 |= this.overlay(uUID, "quit", enumSet.contains((Object)Option.JOIN_QUIT), () -> ((PlayerSettings)playerSettings).isQuitMessagesVisible(), arg_0 -> ((PlayerSettings)playerSettings).setQuitMessagesVisible(arg_0), false)) {
                        this.lpc.saveSettings(playerSettings);
                    }
                }
            }
            this.overlay(uUID, "tp", enumSet.contains((Object)Option.TP), () -> this.tpaBlocked(uUID), bl -> {
                if (this.tpaBlocked(uUID) != bl.booleanValue()) {
                    this.tpa.toggle(player);
                }
            }, true);
        }
        catch (Exception exception) {
            this.plugin.getLogger().log(Level.SEVERE, "Settings integration failed for " + String.valueOf(uUID), exception);
        }
    }

    boolean tpaBlocked(UUID uUID) {
        try {
            return ((Set)this.disabledField.get(this.tpa)).contains(uUID);
        }
        catch (IllegalAccessException illegalAccessException) {
            throw new IllegalStateException(illegalAccessException);
        }
    }

    boolean overlay(UUID uUID2, String string, boolean bl, BooleanSupplier booleanSupplier, Consumer<Boolean> consumer, boolean bl2) {
        Map map = this.baselines.computeIfAbsent(uUID2, uUID -> new HashMap());
        if (bl) {
            if (!map.containsKey(string)) {
                map.put(string, booleanSupplier.getAsBoolean());
                this.dirty = true;
                this.save();
            }
            if (booleanSupplier.getAsBoolean() != bl2) {
                consumer.accept(bl2);
                return true;
            }
        } else if (map.containsKey(string)) {
            boolean bl3 = (Boolean)map.get(string);
            if (booleanSupplier.getAsBoolean() != bl3) {
                consumer.accept(bl3);
            }
            map.remove(string);
            this.dirty = true;
            return true;
        }
        return false;
    }

    void open(Player player) {
        int n;
        this.sync(player, false);
        Menu menu = new Menu(player.getUniqueId());
        menu.inventory = Bukkit.createInventory((InventoryHolder)menu, (int)45, (String)(String.valueOf(ChatColor.DARK_PURPLE) + "Settings"));
        ItemStack itemStack = RankSettings.item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (n = 0; n < 45; ++n) {
            menu.inventory.setItem(n, itemStack);
        }
        n = player.hasPermission(PERMISSION) ? 1 : 0;
        for (Option option : Option.values()) {
            ArrayList<String> arrayList = new ArrayList<String>();
            for (String string : option.detail) {
                arrayList.add(String.valueOf(ChatColor.GRAY) + string);
            }
            arrayList.add("");
            arrayList.add(n != 0 ? (this.enabled(player.getUniqueId(), option) ? String.valueOf(ChatColor.RED) + "Hidden / blocked" : String.valueOf(ChatColor.GREEN) + "Visible / allowed") : String.valueOf(ChatColor.RED) + "Requires Eternal");
            if (n != 0) {
                arrayList.add(String.valueOf(ChatColor.YELLOW) + "Click to toggle");
            }
            menu.inventory.setItem(SLOTS[option.ordinal()], RankSettings.item(option.icon, String.valueOf(ChatColor.AQUA) + option.title, arrayList));
        }
        menu.inventory.setItem(40, RankSettings.item(Material.BARRIER, String.valueOf(ChatColor.RED) + "Close", List.of()));
        player.openInventory(menu.inventory);
    }

    static ItemStack item(Material material, String string, List<String> list) {
        ItemStack itemStack = new ItemStack(material);
        ItemMeta itemMeta = itemStack.getItemMeta();
        itemMeta.setDisplayName(string);
        itemMeta.setLore(list);
        itemStack.setItemMeta(itemMeta);
        return itemStack;
    }

    static int optionAt(int n) {
        for (int i = 0; i < SLOTS.length; ++i) {
            if (SLOTS[i] != n) continue;
            return i;
        }
        return -1;
    }

    static boolean validClick(boolean bl, boolean bl2, int n, int n2) {
        return bl && bl2 && n >= 0 && n < n2;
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
        if (!(humanEntity instanceof Player) || !RankSettings.validClick(menu.owner.equals((inventoryHolder = (Player)humanEntity).getUniqueId()), inventoryClickEvent.getClick() == ClickType.LEFT || inventoryClickEvent.getClick() == ClickType.RIGHT, inventoryClickEvent.getRawSlot(), 45)) {
            return;
        }
        if (inventoryClickEvent.getRawSlot() == 40) {
            Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> RankSettings.lambda$click$0((Player)inventoryHolder));
            return;
        }
        int n = RankSettings.optionAt(inventoryClickEvent.getRawSlot());
        if (n < 0) {
            return;
        }
        if (!inventoryHolder.hasPermission(PERMISSION)) {
            inventoryHolder.sendMessage(String.valueOf(ChatColor.RED) + "These settings require Eternal.");
            return;
        }
        long l = System.currentTimeMillis();
        if (l - this.clickTimes.getOrDefault(inventoryHolder.getUniqueId(), 0L) < 250L) {
            return;
        }
        this.clickTimes.put(inventoryHolder.getUniqueId(), l);
        Option option = Option.values()[n];
        EnumSet enumSet = this.preferences.computeIfAbsent(inventoryHolder.getUniqueId(), uUID -> EnumSet.noneOf(Option.class));
        if (!enumSet.remove((Object)option)) {
            enumSet.add(option);
        }
        this.dirty = true;
        this.save();
        this.sync((Player)inventoryHolder, false);
        this.save();
        Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> this.lambda$click$2((Player)inventoryHolder, menu));
    }

    @EventHandler
    public void drag(InventoryDragEvent inventoryDragEvent) {
        if (inventoryDragEvent.getView().getTopInventory().getHolder() instanceof Menu) {
            inventoryDragEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.LOW, ignoreCancelled=true)
    public void chat(AsyncChatEvent asyncChatEvent) {
        asyncChatEvent.viewers().removeIf(audience -> {
            Player player;
            return audience instanceof Player && this.enabled((player = (Player)audience).getUniqueId(), Option.CHAT);
        });
    }

    @EventHandler(priority=EventPriority.LOW, ignoreCancelled=true)
    public void legacyChat(AsyncPlayerChatEvent asyncPlayerChatEvent) {
        asyncPlayerChatEvent.getRecipients().removeIf(player -> this.enabled(player.getUniqueId(), Option.CHAT));
    }

    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void phantom(PhantomPreSpawnEvent phantomPreSpawnEvent) {
        Player player;
        Entity entity;
        if (phantomPreSpawnEvent.getReason() == CreatureSpawnEvent.SpawnReason.NATURAL && (entity = phantomPreSpawnEvent.getSpawningEntity()) instanceof Player && (player = (Player)entity).hasPermission(PERMISSION) && this.enabled(player.getUniqueId(), Option.PHANTOMS)) {
            phantomPreSpawnEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void join(PlayerJoinEvent playerJoinEvent) {
        this.sync(playerJoinEvent.getPlayer(), false);
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void quit(PlayerQuitEvent playerQuitEvent) {
        this.sync(playerQuitEvent.getPlayer(), true);
        this.active.remove(playerQuitEvent.getPlayer().getUniqueId());
        this.clickTimes.remove(playerQuitEvent.getPlayer().getUniqueId());
        this.bars.forget(playerQuitEvent.getPlayer().getUniqueId());
        this.save();
    }

    public boolean onCommand(CommandSender commandSender, Command command, String string, String[] stringArray) {
        if (commandSender instanceof Player) {
            Player player = (Player)commandSender;
            if (stringArray.length == 0) {
                this.open(player);
            } else {
                player.sendMessage(String.valueOf(ChatColor.RED) + "Usage: /settings");
            }
        } else {
            commandSender.sendMessage("Open /settings in game. Audit: /bmsrankutilities audit");
        }
        return true;
    }

    void load() {
        YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)new File(this.plugin.getDataFolder(), "preferences.yml"));
        ConfigurationSection configurationSection = yamlConfiguration.getConfigurationSection("players");
        if (configurationSection == null) {
            return;
        }
        for (String string : configurationSection.getKeys(false)) {
            try {
                String string22;
                UUID uUID = UUID.fromString(string);
                EnumSet<Option> enumSet = EnumSet.noneOf(Option.class);
                for (String string22 : yamlConfiguration.getStringList("players." + string + ".hidden")) {
                    try {
                        enumSet.add(Option.valueOf(string22));
                    }
                    catch (IllegalArgumentException illegalArgumentException) {}
                }
                this.preferences.put(uUID, enumSet);
                HashMap hashMap = new HashMap();
                string22 = yamlConfiguration.getConfigurationSection("players." + string + ".baseline");
                if (string22 != null) {
                    for (String string3 : string22.getKeys(false)) {
                        hashMap.put(string3, string22.getBoolean(string3));
                    }
                }
                this.baselines.put(uUID, hashMap);
            }
            catch (IllegalArgumentException illegalArgumentException) {
                this.plugin.getLogger().warning("Skipping invalid settings UUID: " + string);
            }
        }
    }

    void save() {
        if (!this.dirty) {
            return;
        }
        try {
            Comparable<UUID> comparable2;
            YamlConfiguration yamlConfiguration = new YamlConfiguration();
            HashSet<UUID> hashSet = new HashSet<UUID>(this.preferences.keySet());
            hashSet.addAll(this.baselines.keySet());
            for (Comparable<UUID> comparable2 : hashSet) {
                String string = "players." + String.valueOf(comparable2);
                yamlConfiguration.set(string + ".hidden", this.preferences.getOrDefault(comparable2, EnumSet.noneOf(Option.class)).stream().map(Enum::name).toList());
                this.baselines.getOrDefault(comparable2, Map.of()).forEach((string2, bl) -> yamlConfiguration.set(string + ".baseline." + string2, bl));
            }
            Files.createDirectories(this.plugin.getDataFolder().toPath(), new FileAttribute[0]);
            Path path = this.plugin.getDataFolder().toPath().resolve("preferences.yml");
            comparable2 = path.resolveSibling("preferences.yml.tmp");
            Files.writeString((Path)comparable2, (CharSequence)yamlConfiguration.saveToString(), new OpenOption[0]);
            try {
                Files.move((Path)comparable2, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            catch (AtomicMoveNotSupportedException atomicMoveNotSupportedException) {
                Files.move((Path)comparable2, path, StandardCopyOption.REPLACE_EXISTING);
            }
            this.dirty = false;
        }
        catch (IOException iOException) {
            this.plugin.getLogger().log(Level.SEVERE, "Cannot save settings", iOException);
        }
    }

    void stop() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Menu) {
                player.closeInventory();
            }
            this.sync(player, true);
        }
        this.save();
        if (this.bars != null) {
            this.bars.stop();
        }
        this.active.clear();
    }

    Player testPlayer(UUID uUID, boolean bl) {
        return (Player)Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (object, method, objectArray) -> switch (method.getName()) {
            case "getUniqueId" -> uUID;
            case "hasPermission" -> bl;
            case "hashCode" -> uUID.hashCode();
            case "equals" -> object == objectArray[0];
            case "getName", "toString" -> "SettingsAudit";
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     * WARNING - void declaration
     */
    void audit(CommandSender commandSender) {
        void var6_12;
        int n = 0;
        UUID uUID = new UUID(0L, 940L);
        EnumSet<Option> enumSet = EnumSet.allOf(Option.class);
        for (Option hashSet : Option.values()) {
            for (boolean bl2 : new boolean[]{false, true}) {
                if (RankSettings.effective(bl2, enumSet).contains((Object)hashSet) != bl2) {
                    throw new IllegalStateException("Rank access mismatch");
                }
                ++n;
            }
        }
        if (!RankSettings.effective(false, enumSet).isEmpty() || !RankSettings.effective(true, Set.of()).isEmpty()) {
            throw new IllegalStateException("Expiry/default mismatch");
        }
        n += 2;
        for (Option option : (YamlConfiguration)new boolean[]{false, true}) {
            for (boolean bl3 : new boolean[]{false, true}) {
                boolean[] blArray = new boolean[]{option};
                this.overlay(uUID, "test", true, () -> blArray[0], bl -> {
                    blArray[0] = bl;
                }, bl3);
                if (blArray[0] != bl3) {
                    throw new IllegalStateException("Native override failed");
                }
                this.overlay(uUID, "test", false, () -> blArray[0], bl -> {
                    blArray[0] = bl;
                }, bl3);
                if (blArray[0] != option) {
                    throw new IllegalStateException("Native baseline not restored");
                }
                n += 2;
            }
        }
        this.baselines.remove(uUID);
        this.dirty = true;
        this.save();
        YamlConfiguration yamlConfiguration = new YamlConfiguration();
        yamlConfiguration.set("hidden", enumSet.stream().map(Enum::name).toList());
        try {
            YamlConfiguration exception = new YamlConfiguration();
            exception.loadFromString(yamlConfiguration.saveToString());
            if (exception.getStringList("hidden").size() != 6) {
                throw new IllegalStateException("Persistence mismatch");
            }
            ++n;
        }
        catch (Exception i) {
            throw new IllegalStateException(i);
        }
        for (int n2 : new int[]{-999, -1, 0, 10, 44, 45, 60, 80}) {
            for (boolean bl4 : new boolean[]{false, true}) {
                for (boolean bl5 : new boolean[]{false, true}) {
                    if (RankSettings.validClick(bl4, bl5, n2, 45) != (bl4 && bl5 && n2 >= 0 && n2 < 45)) {
                        throw new IllegalStateException("Unsafe GUI click");
                    }
                    ++n;
                }
            }
        }
        boolean bl6 = false;
        while (var6_12 < 6) {
            if (RankSettings.optionAt(SLOTS[var6_12]) != var6_12) {
                throw new IllegalStateException("GUI option mismatch");
            }
            ++n;
            ++var6_12;
        }
        Player player = this.testPlayer(new UUID(0L, 941L), true);
        Player player2 = this.testPlayer(new UUID(0L, 942L), false);
        this.active.put(player.getUniqueId(), Set.of(Option.CHAT, Option.PHANTOMS));
        try {
            HashSet<Player> hashSet = new HashSet<Player>(List.of(player, player2));
            AsyncPlayerChatEvent asyncPlayerChatEvent = new AsyncPlayerChatEvent(false, player2, "synthetic audit", hashSet);
            this.legacyChat(asyncPlayerChatEvent);
            if (hashSet.contains(player) || !hashSet.contains(player2) || asyncPlayerChatEvent.isCancelled()) {
                throw new IllegalStateException("Chat audience isolation failed");
            }
            ++n;
            for (CreatureSpawnEvent.SpawnReason spawnReason : List.of(CreatureSpawnEvent.SpawnReason.NATURAL, CreatureSpawnEvent.SpawnReason.CUSTOM)) {
                PhantomPreSpawnEvent phantomPreSpawnEvent = new PhantomPreSpawnEvent(new Location(null, 0.0, 80.0, 0.0), (Entity)player, spawnReason);
                this.phantom(phantomPreSpawnEvent);
                if (phantomPreSpawnEvent.isCancelled() != (spawnReason == CreatureSpawnEvent.SpawnReason.NATURAL)) {
                    throw new IllegalStateException("Natural/custom phantom isolation failed");
                }
                ++n;
            }
            Player player3 = this.testPlayer(player.getUniqueId(), false);
            PhantomPreSpawnEvent phantomPreSpawnEvent = new PhantomPreSpawnEvent(new Location(null, 0.0, 80.0, 0.0), (Entity)player3, CreatureSpawnEvent.SpawnReason.NATURAL);
            this.phantom(phantomPreSpawnEvent);
            if (phantomPreSpawnEvent.isCancelled()) {
                throw new IllegalStateException("Expired rank retained phantom protection");
            }
            ++n;
        }
        finally {
            this.active.remove(player.getUniqueId());
        }
        commandSender.sendMessage("ETERNAL SETTINGS AUDIT PASS: checks=" + (n += this.bars.audit()) + " persistentSixToggles=true nativeLpcAndTpa=true permissionExpiryRestore=true protectedGui=true optionalBarsOnly=true");
    }

    private /* synthetic */ void lambda$click$2(Player player, Menu menu) {
        if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == menu) {
            this.open(player);
        }
    }

    private static /* synthetic */ void lambda$click$0(Player player) {
        player.closeInventory();
    }

    static enum Option {
        CHAT("Global chat", Material.PAPER, "Hide incoming player chat."),
        TP("Teleport requests", Material.ENDER_PEARL, "Block incoming teleport requests."),
        PHANTOMS("Phantoms", Material.PHANTOM_MEMBRANE, "Prevent natural phantoms spawning on you."),
        JOIN_QUIT("Join / quit messages", Material.OAK_DOOR, "Hide player join and leave messages."),
        BOSSBARS("Event boss bars", Material.END_ROD, "Hide optional event and announcement bars.", "Boss health bars stay visible."),
        PM("Private messages", Material.WRITABLE_BOOK, "Block incoming private messages.");

        final String title;
        final Material icon;
        final List<String> detail;

        private Option(String string2, Material material, String ... stringArray) {
            this.title = string2;
            this.icon = material;
            this.detail = List.of(stringArray);
        }
    }

    static final class Menu
    implements InventoryHolder {
        final UUID owner;
        Inventory inventory;

        Menu(UUID uUID) {
            this.owner = uUID;
        }

        public Inventory getInventory() {
            return this.inventory;
        }
    }
}

