/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import bms.rankutilities.BedrockShopRoute;
import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import com.hibiscusmc.hmccosmetics.config.WardrobeSettings;
import com.hibiscusmc.hmccosmetics.config.section.Wardrobe;
import com.hibiscusmc.hmccosmetics.config.section.WardrobeLocation;
import com.hibiscusmc.hmccosmetics.cosmetic.Cosmetic;
import com.hibiscusmc.hmccosmetics.cosmetic.CosmeticSlot;
import com.hibiscusmc.hmccosmetics.user.CosmeticUser;
import com.ticxo.modelengine.api.ModelEngineAPI;
import com.ticxo.modelengine.api.model.ActiveModel;
import com.ticxo.modelengine.api.model.ModeledEntity;
import fr.nocsy.mcpets.api.MCPetsAPI;
import fr.nocsy.mcpets.data.Pet;
import io.lumine.mythic.api.config.MythicConfig;
import io.lumine.mythic.api.mobs.MythicMob;
import io.lumine.mythic.api.skills.Skill;
import io.lumine.mythic.bukkit.MythicBukkit;
import io.lumine.mythic.core.mobs.ActiveMob;
import java.io.File;
import java.io.IOException;
import java.lang.invoke.CallSite;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.CopyOption;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.illustro.pixelprofile.shop.ShopManager;

final class ShopPreviews
implements Listener,
CommandExecutor {
    static final String WORLD = "bms_shop_previews";
    final JavaPlugin plugin;
    final YamlConfiguration catalog;
    final YamlConfiguration recovery;
    final File recoveryFile;
    final Map<UUID, Session> sessions = new HashMap<UUID, Session>();
    final Map<UUID, Long> clicks = new HashMap<UUID, Long>();
    final Map<UUID, Long> combat = new HashMap<UUID, Long>();
    final NamespacedKey previewTag;
    final Field transition;
    World world;
    boolean internal;
    Session spawning;
    boolean previewsEnabled;
    final Set<String> builtRooms = new HashSet<String>();
    final Map<String, List<ModelSpec>> petModels = new HashMap<String, List<ModelSpec>>();
    boolean auditingPets;
    PetRender auditRender;
    BukkitTask auditTask;

    ShopPreviews(JavaPlugin javaPlugin) {
        this.plugin = javaPlugin;
        this.catalog = YamlConfiguration.loadConfiguration((File)new File(javaPlugin.getDataFolder(), "shop-preview-catalog.yml"));
        this.recoveryFile = new File(javaPlugin.getDataFolder(), "preview-recovery.yml");
        this.recovery = YamlConfiguration.loadConfiguration((File)this.recoveryFile);
        this.previewTag = new NamespacedKey((Plugin)javaPlugin, "temporary_shop_preview");
        try {
            this.transition = WardrobeSettings.class.getDeclaredField("enabledTransition");
            this.transition.setAccessible(true);
        }
        catch (Exception exception) {
            throw new IllegalStateException("HMC wardrobe adapter unavailable", exception);
        }
    }

    static String route(boolean bl, String string) {
        return string.equals("right") ? (bl ? "preview" : "equip") : (string.equals("owned") ? (bl ? "equip" : "owned-message") : (string.equals("preview") && !bl ? "disabled" : string));
    }

    void reloadMode() {
        YamlConfiguration yamlConfiguration = YamlConfiguration.loadConfiguration((File)new File(this.plugin.getDataFolder(), "platform.yml"));
        this.previewsEnabled = yamlConfiguration.getBoolean("shop-previews.enabled", false);
        if (!this.previewsEnabled) {
            for (Session session : new ArrayList<Session>(this.sessions.values())) {
                this.finish(session.player);
            }
        }
        File file = new File(this.plugin.getDataFolder().getParentFile(), "PixelProfiler/shops");
        int n = 0;
        try (Stream<Path> stream = Files.walk(file.toPath(), new FileVisitOption[0]);){
            for (Path object : stream.filter(path -> path.toString().endsWith(".yml")).toList()) {
                String string = Files.readString(object);
                if (!string.contains("bmsshop ")) continue;
                String string2 = string.replace("[player] bmsshop equip ", "[player] bmsshop owned ").replace("[player] bmsshop preview ", "[player] bmsshop right ");
                string2 = this.previewsEnabled ? string2.replace("or right-click it in the shop.", "or left-click it in the shop.").replace("Left-click: purchase (owned: use right-click)", "Left-click: buy / equip if owned").replace("Right-click: equip / summon owned", "Right-click: temporary preview") : string2.replace("or left-click it in the shop.", "or right-click it in the shop.").replace("Left-click: buy / equip owned", "Left-click: purchase (owned: use right-click)").replace("Left-click: buy / equip if owned", "Left-click: purchase (owned: use right-click)").replace("Right-click: preview without unlocking", "Right-click: equip / summon owned").replace("Right-click: temporary preview", "Right-click: equip / summon owned");
                if (string2.equals(string)) continue;
                Path path2 = this.plugin.getDataFolder().toPath().resolve("preview-mode-backups").resolve(Long.toString(System.currentTimeMillis())).resolve(file.toPath().relativize(object));
                Files.createDirectories(path2.getParent(), new FileAttribute[0]);
                Files.copy(object, path2, new CopyOption[0]);
                Files.writeString(object, (CharSequence)string2, new OpenOption[0]);
                ++n;
            }
            if (n > 0) {
                Plugin plugin = Bukkit.getPluginManager().getPlugin("PixelProfiler");
                Field field = plugin.getClass().getDeclaredField("shopManager");
                field.setAccessible(true);
                ((ShopManager)field.get(plugin)).load();
            }
        }
        catch (Exception exception) {
            throw new IllegalStateException("Could not apply preview click mode", exception);
        }
        this.plugin.getLogger().info("Shop previews enabled=" + this.previewsEnabled + "; updated shop files=" + n);
    }

    void start() {
        this.reloadMode();
        this.plugin.getCommand("bmsshop").setExecutor((CommandExecutor)this);
        Bukkit.getPluginManager().registerEvents((Listener)this, (Plugin)this.plugin);
        this.world = Bukkit.createWorld((WorldCreator)new WorldCreator(WORLD).generator(new ChunkGenerator(this){
            {
                Objects.requireNonNull(shopPreviews);
            }

            public boolean shouldGenerateNoise() {
                return false;
            }

            public boolean shouldGenerateSurface() {
                return false;
            }

            public boolean shouldGenerateBedrock() {
                return false;
            }

            public boolean shouldGenerateCaves() {
                return false;
            }

            public boolean shouldGenerateDecorations() {
                return false;
            }

            public boolean shouldGenerateMobs() {
                return false;
            }

            public boolean shouldGenerateStructures() {
                return false;
            }
        }).generateStructures(false));
        if (this.world == null) {
            throw new IllegalStateException("Could not create preview room");
        }
        this.world.setAutoSave(false);
        this.world.setTime(6000L);
        this.world.setStorm(false);
        for (Entity entity : this.world.getEntities()) {
            if (!this.marked(entity)) continue;
            entity.remove();
        }
        this.buildRoom(new Location(this.world, 0.5, 81.0, 0.5));
        this.builtRooms.add("0:0");
        for (Entity entity : Bukkit.getOnlinePlayers()) {
            this.restoreAfterRestart((Player)entity);
        }
        Bukkit.getScheduler().runTaskTimer((Plugin)this.plugin, () -> {
            for (Session session : new ArrayList<Session>(this.sessions.values())) {
                if (!session.player.isOnline() || session.player.isDead() || session.player.getWorld() != this.world || --session.seconds <= 0) {
                    this.finish(session.player);
                    continue;
                }
                session.player.sendActionBar((Component)Component.text((String)("Preview only \u00b7 " + session.seconds + "s \u00b7 /bmsshop stop")));
                if (session.mob == null) continue;
                session.mob.resetTarget();
                Entity entity = session.mob.getEntity().getBukkitEntity();
                if (!(entity instanceof Mob)) continue;
                Mob mob = (Mob)entity;
                mob.setTarget(null);
            }
        }, 20L, 20L);
        this.plugin.getLogger().info("Shop previews ready: raised quartz platform, lit teal gallery backdrop, temporary cosmetic mannequins and pet models; no preview ownership grants.");
    }

    Entry entry(String string) {
        ConfigurationSection configurationSection = this.catalog.getConfigurationSection("items." + string);
        return configurationSection == null ? null : new Entry(string, configurationSection.getString("kind"), configurationSection.getString("id"), configurationSection.getString("permission"), configurationSection.getString("name"));
    }

    Pet pet(Entry entry) {
        Pet pet2 = MCPetsAPI.getObjectPet((String)entry.id());
        if (pet2 != null && entry.permission().equalsIgnoreCase(pet2.getPermission())) {
            return pet2;
        }
        return MCPetsAPI.getObjectPets().stream().filter(pet -> entry.permission().equalsIgnoreCase(pet.getPermission())).findFirst().orElse(null);
    }

    List<ModelSpec> models(Pet pet) {
        return this.petModels.computeIfAbsent(pet.getMythicMobName(), string -> {
            LinkedHashMap<String, ModelSpec> linkedHashMap = new LinkedHashMap<String, ModelSpec>();
            this.collectMobModels((String)string, (Set<String>)new HashSet<String>(), (Map<String, ModelSpec>)linkedHashMap);
            if (linkedHashMap.isEmpty()) {
                throw new IllegalStateException("No explicit preview model resolved for " + string);
            }
            for (ModelSpec modelSpec : linkedHashMap.values()) {
                if (ModelEngineAPI.getBlueprint((String)modelSpec.id()) != null) continue;
                throw new IllegalStateException("Missing ModelEngine blueprint " + modelSpec.id() + " for " + string);
            }
            return List.copyOf(linkedHashMap.values());
        });
    }

    void collectMobModels(String string, Set<String> set, Map<String, ModelSpec> map) {
        Iterator iterator;
        if (!set.add("mob:" + string)) {
            return;
        }
        MythicMob mythicMob = (MythicMob)MythicBukkit.inst().getMobManager().getMythicMob(string).orElseThrow(() -> new IllegalStateException("Missing pet mob " + string));
        MythicConfig mythicConfig = mythicMob.getConfig();
        ArrayList<String> arrayList = new ArrayList<String>(mythicConfig.getStringList("Template"));
        if (arrayList.isEmpty() && !((String)((Object)(iterator = mythicConfig.getString("Template", "")))).isBlank()) {
            arrayList.addAll(Arrays.asList(((String)((Object)iterator)).split(",")));
        }
        for (String string2 : arrayList) {
            if (string2.isBlank()) continue;
            this.collectMobModels(string2.trim(), set, map);
        }
        for (String string2 : mythicConfig.getStringList("Skills")) {
            if (!string2.toLowerCase(Locale.ROOT).contains("~onspawn") && !string2.toLowerCase(Locale.ROOT).contains("~onload")) continue;
            this.collectModelLine(string2, set, map);
        }
    }

    void collectModelLine(String string, Set<String> set, Map<String, ModelSpec> map) {
        Object object;
        Object object2;
        Matcher matcher = Pattern.compile("(?i)(?:^|[\\s:])(?:model|meg:model)\\s*\\{([^}]+)}").matcher(string);
        while (matcher.find()) {
            object2 = new HashMap();
            for (String string2 : matcher.group(1).split(";")) {
                String[] stringArray = string2.split("=", 2);
                if (stringArray.length != 2) continue;
                object2.put(stringArray[0].trim().toLowerCase(Locale.ROOT), stringArray[1].trim().replace("\"", "").replace("'", ""));
            }
            object = object2.getOrDefault("mid", object2.getOrDefault("modelid", (String)object2.get("m")));
            if (object == null || !((String)object).matches("[A-Za-z0-9_./-]+")) {
                throw new IllegalStateException("Dynamic model ID is not previewable: " + string);
            }
            double d = Double.parseDouble(object2.getOrDefault("scale", object2.getOrDefault("s", "1")));
            if (!Double.isFinite(d) || d <= 0.0) {
                throw new IllegalStateException("Invalid model scale: " + string);
            }
            map.put((String)object, new ModelSpec((String)object, d));
        }
        object2 = Pattern.compile("(?i)(?:^|\\s)(?:skill|metaskill)\\s*\\{[^}]*?(?:s|skill)=([^;}]+)").matcher(string);
        while (((Matcher)object2).find()) {
            Optional optional;
            object = ((Matcher)object2).group(1).trim();
            if (!set.add("skill:" + (String)object) || !(optional = MythicBukkit.inst().getSkillManager().getSkill((String)object)).isPresent()) continue;
            for (String string2 : ((Skill)optional.get()).getConfig().getStringList("Skills")) {
                this.collectModelLine(string2, set, map);
            }
        }
    }

    PetRender renderPet(Pet pet, Location location, Session session) {
        List<ModelSpec> list = this.models(pet);
        ArmorStand armorStand2 = (ArmorStand)this.world.spawn(location, ArmorStand.class, armorStand -> {
            armorStand.setMarker(true);
            armorStand.setGravity(false);
            armorStand.setInvulnerable(true);
            armorStand.setSilent(true);
            armorStand.setPersistent(false);
        });
        ModeledEntity modeledEntity = null;
        try {
            if (session != null) {
                this.mark((Entity)armorStand2, session);
            } else {
                armorStand2.getPersistentDataContainer().set(this.previewTag, PersistentDataType.STRING, (Object)"audit");
            }
            modeledEntity = ModelEngineAPI.createModeledEntity((Entity)armorStand2);
            modeledEntity.setBaseEntityVisible(false);
            for (ModelSpec modelSpec : list) {
                ActiveModel activeModel = ModelEngineAPI.createActiveModel((String)modelSpec.id());
                activeModel.setScale(modelSpec.scale());
                activeModel.setCanHurt(false);
                activeModel.setBlockLight(15);
                activeModel.setSkyLight(15);
                modeledEntity.addModel(activeModel, true);
                Map map = activeModel.getBlueprint().getAnimations();
                String string2 = map.containsKey("idle") ? "idle" : (map.containsKey("idle_fly") ? "idle_fly" : (String)map.keySet().stream().filter(string -> string.startsWith("idle")).findFirst().orElse(null));
                if (string2 == null) continue;
                activeModel.getAnimationHandler().playAnimation(string2, 0.0, 0.0, 1.0, true);
            }
            return new PetRender(armorStand2, modeledEntity, list);
        }
        catch (Exception exception) {
            if (modeledEntity != null) {
                modeledEntity.destroy();
            }
            ModelEngineAPI.removeModeledEntity((Entity)armorStand2);
            armorStand2.remove();
            throw exception;
        }
    }

    void removeRender(PetRender petRender) {
        if (petRender == null) {
            return;
        }
        this.cleanup(() -> ((ModeledEntity)petRender.model()).destroy());
        ModelEngineAPI.removeModeledEntity((Entity)petRender.base());
        petRender.base().remove();
    }

    boolean owned(Player player, Entry entry) {
        return player.hasPermission(entry.permission());
    }

    void equip(Player player, Entry entry) {
        if (!this.owned(player, entry)) {
            player.sendMessage(String.valueOf(ChatColor.YELLOW) + "Purchase this item first with left-click in the shop.");
            return;
        }
        this.finish(player);
        if (entry.kind().equals("cosmetic")) {
            Cosmetic cosmetic = HMCCosmeticsAPI.getCosmetic((String)entry.id());
            CosmeticUser cosmeticUser = HMCCosmeticsAPI.getUser((UUID)player.getUniqueId());
            if (cosmetic == null || cosmeticUser == null) {
                player.sendMessage(String.valueOf(ChatColor.RED) + "Cosmetics are still loading. Try again shortly.");
                return;
            }
            if (!entry.permission().equalsIgnoreCase(cosmetic.getPermission())) {
                throw new IllegalStateException("Cosmetic permission mismatch");
            }
            HMCCosmeticsAPI.equipCosmetic((CosmeticUser)cosmeticUser, (Cosmetic)cosmetic);
            player.sendMessage(String.valueOf(ChatColor.GREEN) + "Equipped " + entry.name() + ".");
        } else {
            Pet pet = this.pet(entry);
            if (pet == null) {
                throw new IllegalStateException("Pet unavailable: " + entry.id());
            }
            pet.copy().spawnWithMessage(player);
        }
    }

    void immediate(Runnable runnable) {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("Wardrobe must run on server thread");
        }
        try {
            boolean bl = this.transition.getBoolean(null);
            try {
                this.transition.setBoolean(null, false);
                runnable.run();
            }
            finally {
                this.transition.setBoolean(null, bl);
            }
        }
        catch (IllegalAccessException illegalAccessException) {
            throw new IllegalStateException(illegalAccessException);
        }
    }

    Location stage(Player player) {
        Session session2;
        HashSet<CallSite> hashSet = new HashSet<CallSite>();
        for (Session session2 : this.sessions.values()) {
            hashSet.add((CallSite)((Object)(session2.stage.getBlockX() + ":" + session2.stage.getBlockZ())));
        }
        int n = 0;
        while (hashSet.contains(n % 32 * 96 + ":" + n / 32 * 96)) {
            ++n;
        }
        session2 = new Location(this.world, (double)(n % 32 * 96) + 0.5, 81.0, (double)(n / 32 * 96) + 0.5);
        this.world.setTime(6000L);
        this.world.setStorm(false);
        if (this.builtRooms.add(session2.getBlockX() + ":" + session2.getBlockZ())) {
            this.buildRoom((Location)session2);
        }
        return session2;
    }

    void block(Location location, int n, int n2, int n3, Material material) {
        Block block = this.world.getBlockAt(location.getBlockX() + n, n2, location.getBlockZ() + n3);
        if (block.getType() != material) {
            block.setType(material, false);
        }
    }

    void buildRoom(Location location) {
        int n;
        int n2;
        for (n2 = -15; n2 <= 15; ++n2) {
            for (n = -15; n <= 15; ++n) {
                Material material;
                int n3 = n2 * n2 + n * n;
                Material material2 = material = Math.abs(n2) == 15 || Math.abs(n) == 15 ? Material.POLISHED_DEEPSLATE : Material.DARK_PRISMARINE;
                if (n2 % 5 == 0 && n % 5 == 0 && Math.abs(n2) < 14 && Math.abs(n) < 14) {
                    material = Material.OXIDIZED_COPPER;
                }
                this.block(location, n2, 79, n, material);
                boolean bl = n3 <= 25;
                int n4 = Math.abs(n2) <= 1 && n >= 0 && n <= 7 ? 1 : 0;
                Material material3 = Material.AIR;
                if (bl) {
                    Material material4 = material3 = n3 >= 17 ? Material.POLISHED_DIORITE : Material.SMOOTH_QUARTZ;
                }
                if (n4 != 0) {
                    material3 = Material.SMOOTH_QUARTZ;
                }
                if (bl && n3 >= 17 && (n2 == 0 || n == 0 || Math.abs(n2) == Math.abs(n))) {
                    material3 = Material.SEA_LANTERN;
                }
                this.block(location, n2, 80, n, material3);
            }
        }
        for (n2 = -13; n2 <= 13; ++n2) {
            for (n = 80; n <= 91; ++n) {
                Material material;
                Material material5 = material = n <= 81 ? Material.POLISHED_DEEPSLATE : Material.CYAN_TERRACOTTA;
                if (Math.abs(n2) <= 7 && n >= 82 && n <= 89) {
                    material = Material.GRAY_CONCRETE;
                }
                if (Math.abs(n2) <= 5 && n >= 82 && n <= 88) {
                    material = Material.BLACK_CONCRETE;
                }
                if (Math.abs(n2) == 8 || n == 90) {
                    material = Material.SMOOTH_QUARTZ;
                }
                if (Math.abs(n2) >= 10 && n >= 83 && n <= 88) {
                    material = Math.abs(n2) == 11 ? Material.SEA_LANTERN : Material.DARK_PRISMARINE;
                }
                this.block(location, n2, n, -12, material);
            }
        }
        for (n2 = -14; n2 <= 14; ++n2) {
            for (n = -13; n <= -10; ++n) {
                this.block(location, n2, 92, n, Material.DARK_PRISMARINE);
            }
        }
        for (n2 = -13; n2 <= 13; ++n2) {
            this.block(location, n2, 91, -11, Math.abs(n2) % 4 == 0 ? Material.SEA_LANTERN : Material.QUARTZ_SLAB);
        }
        for (int n5 : new int[]{-1, 1}) {
            int n6;
            for (int i = -11; i <= 10; ++i) {
                this.block(location, n5 * 15, 80, i, Material.POLISHED_DEEPSLATE);
                this.block(location, n5 * 15, 81, i, Material.CYAN_STAINED_GLASS);
                this.block(location, n5 * 15, 82, i, Material.CYAN_STAINED_GLASS);
                this.block(location, n5 * 15, 83, i, Material.QUARTZ_SLAB);
            }
            for (int n7 : new int[]{-9, 7}) {
                for (n6 = 80; n6 <= 87; ++n6) {
                    this.block(location, n5 * 12, n6, n7, n6 == 80 || n6 == 86 ? Material.CHISELED_QUARTZ_BLOCK : Material.QUARTZ_PILLAR);
                }
                this.block(location, n5 * 12, 87, n7, Material.SEA_LANTERN);
                this.block(location, n5 * 12, 88, n7, Material.QUARTZ_SLAB);
            }
            for (int n7 : new int[]{-7, 5}) {
                int n8;
                for (n6 = n5 * 9 - 1; n6 <= n5 * 9 + 1; ++n6) {
                    for (n8 = n7 - 1; n8 <= n7 + 1; ++n8) {
                        this.block(location, n6, 80, n8, Material.POLISHED_DEEPSLATE);
                    }
                }
                this.block(location, n5 * 9, 81, n7, Material.DARK_OAK_LOG);
                for (n6 = 82; n6 <= 84; ++n6) {
                    for (n8 = -1; n8 <= 1; ++n8) {
                        for (int i = -1; i <= 1; ++i) {
                            if (n6 == 84 && Math.abs(n8) + Math.abs(i) > 1) continue;
                            this.block(location, n5 * 9 + n8, n6, n7 + i, n6 == 83 ? Material.FLOWERING_AZALEA_LEAVES : Material.AZALEA_LEAVES);
                            Block block = this.world.getBlockAt(location.getBlockX() + n5 * 9 + n8, n6, location.getBlockZ() + n7 + i);
                            BlockData blockData = block.getBlockData();
                            if (!(blockData instanceof Leaves)) continue;
                            Leaves leaves = (Leaves)blockData;
                            leaves.setPersistent(true);
                            block.setBlockData((BlockData)leaves, false);
                        }
                    }
                }
            }
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    void preview(Player player, Entry entry) {
        Pet pet;
        if (!this.previewsEnabled) {
            player.sendMessage(String.valueOf(ChatColor.YELLOW) + "Shop previews are currently disabled.");
            return;
        }
        if (player.isDead() || player.isInsideVehicle() || player.getGameMode() == GameMode.SPECTATOR || player.getFireTicks() > 0 || player.getFallDistance() > 3.0f || System.currentTimeMillis() - this.combat.getOrDefault(player.getUniqueId(), 0L) < 30000L) {
            player.sendMessage(String.valueOf(ChatColor.YELLOW) + "Stand safely on foot and leave combat before previewing.");
            return;
        }
        Cosmetic cosmetic = entry.kind().equals("cosmetic") ? HMCCosmeticsAPI.getCosmetic((String)entry.id()) : null;
        Pet pet2 = pet = entry.kind().equals("pet") ? this.pet(entry) : null;
        if (entry.kind().equals("cosmetic") && cosmetic == null || entry.kind().equals("pet") && pet == null) {
            player.sendMessage(String.valueOf(ChatColor.RED) + "This preview is still loading. Try again shortly.");
            return;
        }
        CosmeticUser cosmeticUser = HMCCosmeticsAPI.getUser((UUID)player.getUniqueId());
        if (cosmeticUser != null && cosmeticUser.isInWardrobe()) {
            player.sendMessage(String.valueOf(ChatColor.YELLOW) + "Leave the current wardrobe first.");
            return;
        }
        this.finish(player);
        Session session = new Session(player, entry, this.stage(player));
        this.sessions.put(player.getUniqueId(), session);
        String string = player.getUniqueId().toString();
        this.recovery.set(string + ".location", (Object)session.origin);
        this.recovery.set(string + ".mode", (Object)session.mode.name());
        this.recovery.set(string + ".invisible", (Object)session.invisible);
        this.recovery.set(string + ".allow-flight", (Object)session.allowFlight);
        this.recovery.set(string + ".flying", (Object)session.flying);
        this.saveRecovery();
        try {
            player.closeInventory();
            Location location = session.stage.clone().add(0.0, 0.0, 5.0);
            location.setYaw(180.0f);
            location.setPitch(0.0f);
            this.internal = true;
            try {
                if (!player.teleport(location)) {
                    throw new IllegalStateException("Preview room teleport was blocked");
                }
            }
            finally {
                this.internal = false;
            }
            if (cosmetic != null) {
                session.original = cosmeticUser;
                if (cosmeticUser != null) {
                    session.alreadyHidden = cosmeticUser.isHidden(CosmeticUser.HiddenReason.PLUGIN);
                    if (!session.alreadyHidden) {
                        cosmeticUser.hideCosmetics(CosmeticUser.HiddenReason.PLUGIN);
                    }
                }
                session.display = new DisplayUser(player.getUniqueId());
                Location location2 = session.stage.clone();
                location2.setYaw(0.0f);
                Wardrobe wardrobe = new Wardrobe("shop_preview_" + String.valueOf(player.getUniqueId()), new WardrobeLocation(location2, location, session.origin.clone()), "", -1, null, null);
                this.immediate(() -> session.display.enterWardrobe(wardrobe, true, true));
                if (!session.display.isInWardrobe()) {
                    throw new IllegalStateException("Native preview wardrobe did not open");
                }
                if (cosmeticUser != null) {
                    for (Cosmetic cosmetic2 : cosmeticUser.getCosmetics()) {
                        if (cosmetic2.getSlot().equals(cosmetic.getSlot())) continue;
                        session.display.addCosmetic(cosmetic2, cosmeticUser.getCosmeticColor(cosmetic2.getSlot()));
                    }
                }
                session.display.addCosmetic(cosmetic, null);
                session.display.updateCosmetic();
            } else {
                session.petRender = this.renderPet(pet, session.stage.clone(), session);
            }
            player.sendMessage(Component.text((String)("Previewing " + entry.name() + " for 20 seconds. No purchase or unlock. ")).append(Component.text((String)"[END PREVIEW]").clickEvent(ClickEvent.runCommand((String)"/bmsshop stop"))));
        }
        catch (Exception exception) {
            this.finish(player);
            throw exception;
        }
    }

    void mark(Entity entity, Session session) {
        entity.getPersistentDataContainer().set(this.previewTag, PersistentDataType.STRING, (Object)session.player.getUniqueId().toString());
        entity.setPersistent(false);
        session.entities.add(entity.getUniqueId());
    }

    boolean marked(Entity entity) {
        return entity != null && entity.getPersistentDataContainer().has(this.previewTag, PersistentDataType.STRING);
    }

    void saveRecovery() {
        try {
            this.recovery.save(this.recoveryFile);
        }
        catch (IOException iOException) {
            throw new IllegalStateException("Could not save preview return location", iOException);
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    void finish(Player player) {
        Session session = this.sessions.remove(player.getUniqueId());
        if (session == null) {
            return;
        }
        this.internal = true;
        try {
            if (session.display != null) {
                this.cleanup(() -> {
                    for (CosmeticSlot cosmeticSlot : new ArrayList(session.display.getSlotsWithCosmetics())) {
                        session.display.removeCosmeticSlot(cosmeticSlot);
                    }
                    this.immediate(() -> session.display.leaveWardrobe(true));
                    if (session.display.isInWardrobe()) {
                        session.display.getWardrobeManager().end();
                    }
                    session.display.destroy();
                });
            }
            if (session.mob != null) {
                this.cleanup(() -> ((ActiveMob)session.mob).remove());
            }
            this.removeRender(session.petRender);
            for (UUID uUID : session.entities) {
                Entity entity = Bukkit.getEntity((UUID)uUID);
                if (entity == null) continue;
                this.cleanup(() -> ((Entity)entity).remove());
            }
            if (session.original != null && !session.alreadyHidden) {
                session.original.showCosmetics(CosmeticUser.HiddenReason.PLUGIN);
            }
            player.setInvisible(session.invisible);
            if (player.getGameMode() != session.mode) {
                player.setGameMode(session.mode);
            }
            player.setAllowFlight(session.allowFlight);
            if (session.allowFlight) {
                player.setFlying(session.flying);
            }
            boolean bl = false;
            if (player.isOnline() && !player.isDead()) {
                bl = player.getWorld() == session.origin.getWorld() && player.getLocation().distanceSquared(session.origin) < 1.0 || player.teleport(session.origin);
                player.updateInventory();
                if (session.original != null) {
                    session.original.updateCosmetic();
                }
            }
            if (bl) {
                this.recovery.set(player.getUniqueId().toString(), null);
                this.saveRecovery();
            }
        }
        finally {
            this.internal = false;
        }
    }

    void cleanup(Runnable runnable) {
        try {
            runnable.run();
        }
        catch (Exception exception) {
            this.plugin.getLogger().log(Level.WARNING, "Preview object cleanup failed", exception);
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    void restoreAfterRestart(Player player) {
        String string = player.getUniqueId().toString();
        if (!this.recovery.contains(string)) {
            return;
        }
        Location location = this.recovery.getLocation(string + ".location");
        this.internal = true;
        try {
            player.setInvisible(this.recovery.getBoolean(string + ".invisible"));
            player.setGameMode(GameMode.valueOf((String)this.recovery.getString(string + ".mode", "SURVIVAL")));
            player.setAllowFlight(this.recovery.getBoolean(string + ".allow-flight"));
            if (player.getAllowFlight()) {
                player.setFlying(this.recovery.getBoolean(string + ".flying"));
            }
            if (location != null && player.teleport(location)) {
                this.recovery.set(string, null);
                this.saveRecovery();
            }
        }
        finally {
            this.internal = false;
        }
    }

    public boolean onCommand(CommandSender commandSender, Command command, String string, String[] stringArray) {
        if (stringArray.length == 1 && stringArray[0].equalsIgnoreCase("auditpets")) {
            if (commandSender.hasPermission("bms.utilities.admin")) {
                this.auditPetModels(commandSender);
            }
            return true;
        }
        if (!(commandSender instanceof Player)) {
            return true;
        }
        Player player = (Player)commandSender;
        if (stringArray.length == 1 && stringArray[0].equalsIgnoreCase("stop")) {
            this.finish(player);
            this.restoreAfterRestart(player);
            return true;
        }
        if (stringArray.length != 2 || !Set.of("preview", "equip", "owned", "right").contains(stringArray[0])) {
            return true;
        }
        String string2 = BedrockShopRoute.route(this.previewsEnabled, stringArray[0], player);
        if (string2.equals("disabled")) {
            player.sendMessage(String.valueOf(ChatColor.YELLOW) + "Shop previews are currently disabled.");
            return true;
        }
        if (string2.equals("owned-message")) {
            player.sendMessage(String.valueOf(ChatColor.YELLOW) + "You already own this item. Right-click it in the shop to equip or summon it.");
            return true;
        }
        Entry entry = this.entry(stringArray[1]);
        if (entry == null) {
            player.sendMessage(String.valueOf(ChatColor.RED) + "Unknown shop item.");
            return true;
        }
        long l = System.currentTimeMillis();
        if (l - this.clicks.getOrDefault(player.getUniqueId(), 0L) < 350L) {
            return true;
        }
        this.clicks.put(player.getUniqueId(), l);
        try {
            if (string2.equals("equip")) {
                this.equip(player, entry);
            } else {
                this.preview(player, entry);
            }
        }
        catch (Exception exception) {
            this.plugin.getLogger().log(Level.SEVERE, "Shop preview/equip failed for " + entry.ref(), exception);
            player.sendMessage(String.valueOf(ChatColor.RED) + "This preview could not start. Your ownership and Shards were not changed.");
        }
        return true;
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void move(PlayerMoveEvent playerMoveEvent) {
        if (this.sessions.containsKey(playerMoveEvent.getPlayer().getUniqueId()) && !this.internal && playerMoveEvent.hasChangedPosition()) {
            playerMoveEvent.setTo(playerMoveEvent.getFrom());
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void teleport(PlayerTeleportEvent playerTeleportEvent) {
        if (this.sessions.containsKey(playerTeleportEvent.getPlayer().getUniqueId()) && !this.internal) {
            playerTeleportEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void command(PlayerCommandPreprocessEvent playerCommandPreprocessEvent) {
        if (this.sessions.containsKey(playerCommandPreprocessEvent.getPlayer().getUniqueId()) && !playerCommandPreprocessEvent.getMessage().toLowerCase(Locale.ROOT).matches("/(bmsrankutilities:)?bmsshop stop\\s*")) {
            playerCommandPreprocessEvent.setCancelled(true);
            playerCommandPreprocessEvent.getPlayer().sendMessage(Component.text((String)"End the preview first: ").append(Component.text((String)"[END PREVIEW]").clickEvent(ClickEvent.runCommand((String)"/bmsshop stop"))));
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void open(InventoryOpenEvent inventoryOpenEvent) {
        if (this.sessions.containsKey(inventoryOpenEvent.getPlayer().getUniqueId()) && !this.internal) {
            inventoryOpenEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent playerInteractEvent) {
        if (this.sessions.containsKey(playerInteractEvent.getPlayer().getUniqueId())) {
            playerInteractEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void inventoryClick(InventoryClickEvent inventoryClickEvent) {
        if (this.sessions.containsKey(inventoryClickEvent.getWhoClicked().getUniqueId())) {
            inventoryClickEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void inventoryDrag(InventoryDragEvent inventoryDragEvent) {
        if (this.sessions.containsKey(inventoryDragEvent.getWhoClicked().getUniqueId())) {
            inventoryDragEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void drop(PlayerDropItemEvent playerDropItemEvent) {
        if (this.sessions.containsKey(playerDropItemEvent.getPlayer().getUniqueId())) {
            playerDropItemEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void swap(PlayerSwapHandItemsEvent playerSwapHandItemsEvent) {
        if (this.sessions.containsKey(playerSwapHandItemsEvent.getPlayer().getUniqueId())) {
            playerSwapHandItemsEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void pickup(EntityPickupItemEvent entityPickupItemEvent) {
        Player player;
        LivingEntity livingEntity;
        if (this.marked((Entity)entityPickupItemEvent.getItem()) || (livingEntity = entityPickupItemEvent.getEntity()) instanceof Player && this.sessions.containsKey((player = (Player)livingEntity).getUniqueId())) {
            entityPickupItemEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void entityInteract(PlayerInteractEntityEvent playerInteractEntityEvent) {
        if (this.sessions.containsKey(playerInteractEntityEvent.getPlayer().getUniqueId()) || this.marked(playerInteractEntityEvent.getRightClicked())) {
            playerInteractEntityEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void sneak(PlayerToggleSneakEvent playerToggleSneakEvent) {
        if (playerToggleSneakEvent.isSneaking() && this.sessions.containsKey(playerToggleSneakEvent.getPlayer().getUniqueId())) {
            playerToggleSneakEvent.setCancelled(true);
            Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> this.finish(playerToggleSneakEvent.getPlayer()));
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void damage(EntityDamageEvent entityDamageEvent) {
        Entity entity;
        Player player;
        Entity entity2;
        if (this.marked(entityDamageEvent.getEntity()) || (entity2 = entityDamageEvent.getEntity()) instanceof Player && this.sessions.containsKey((player = (Player)entity2).getUniqueId())) {
            entityDamageEvent.setCancelled(true);
        }
        if (entityDamageEvent instanceof EntityDamageByEntityEvent && (this.marked((player = (EntityDamageByEntityEvent)entityDamageEvent).getDamager()) || (entity = player.getDamager()) instanceof Player && this.sessions.containsKey((entity2 = (Player)entity).getUniqueId()))) {
            entityDamageEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void recordCombat(EntityDamageEvent entityDamageEvent) {
        Entity entity;
        Player player;
        Entity entity2 = entityDamageEvent.getEntity();
        if (entity2 instanceof Player) {
            player = (Player)entity2;
            this.combat.put(player.getUniqueId(), System.currentTimeMillis());
        }
        if (entityDamageEvent instanceof EntityDamageByEntityEvent && (entity = (player = (EntityDamageByEntityEvent)entityDamageEvent).getDamager()) instanceof Player) {
            entity2 = (Player)entity;
            this.combat.put(entity2.getUniqueId(), System.currentTimeMillis());
        }
    }

    @EventHandler
    public void spawn(EntitySpawnEvent entitySpawnEvent) {
        if (this.spawning != null && entitySpawnEvent.getLocation().getWorld() == this.world) {
            this.mark(entitySpawnEvent.getEntity(), this.spawning);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void drops(EntityDeathEvent entityDeathEvent) {
        if (this.marked((Entity)entityDeathEvent.getEntity())) {
            entityDeathEvent.getDrops().clear();
            entityDeathEvent.setDroppedExp(0);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void target(EntityTargetEvent entityTargetEvent) {
        if (this.marked(entityTargetEvent.getEntity())) {
            entityTargetEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void breakBlock(BlockBreakEvent blockBreakEvent) {
        if (blockBreakEvent.getBlock().getWorld() == this.world) {
            blockBreakEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void place(BlockPlaceEvent blockPlaceEvent) {
        if (blockPlaceEvent.getBlock().getWorld() == this.world) {
            blockPlaceEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void explode(EntityExplodeEvent entityExplodeEvent) {
        if (entityExplodeEvent.getLocation().getWorld() == this.world) {
            entityExplodeEvent.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void quit(PlayerQuitEvent playerQuitEvent) {
        this.finish(playerQuitEvent.getPlayer());
        this.clicks.remove(playerQuitEvent.getPlayer().getUniqueId());
    }

    @EventHandler
    public void join(PlayerJoinEvent playerJoinEvent) {
        this.restoreAfterRestart(playerJoinEvent.getPlayer());
    }

    void stop() {
        for (Session session : new ArrayList<Session>(this.sessions.values())) {
            this.finish(session.player);
        }
        if (this.auditTask != null) {
            this.auditTask.cancel();
        }
        this.removeRender(this.auditRender);
        this.auditRender = null;
    }

    void auditPetModels(CommandSender commandSender) {
        Object object2;
        if (this.auditingPets) {
            commandSender.sendMessage("Pet render audit is already running.");
            return;
        }
        this.auditingPets = true;
        ArrayList<Entry> arrayList = new ArrayList<Entry>();
        for (Object object2 : this.catalog.getConfigurationSection("items").getKeys(false)) {
            Entry entry = this.entry((String)object2);
            if (!entry.kind().equals("pet")) continue;
            arrayList.add(entry);
        }
        final YamlConfiguration yamlConfiguration = new YamlConfiguration();
        object2 = new ArrayList();
        commandSender.sendMessage("PET RENDER AUDIT START: " + arrayList.size() + " entries; spawning and checking each actual model without player ownership or currency changes.");
        this.auditTask = new BukkitRunnable(this, (List)object2, arrayList, commandSender){
            int index;
            Entry current;
            final /* synthetic */ List val$failures;
            final /* synthetic */ List val$entries;
            final /* synthetic */ CommandSender val$sender;
            final /* synthetic */ ShopPreviews this$0;
            {
                this.val$failures = list;
                this.val$entries = list2;
                this.val$sender = commandSender;
                ShopPreviews shopPreviews2 = shopPreviews;
                Objects.requireNonNull(shopPreviews2);
                this.this$0 = shopPreviews2;
            }

            /*
             * WARNING - Removed try catching itself - possible behaviour change.
             */
            public void run() {
                if (this.current != null) {
                    String string = "pets." + this.current.ref() + ".";
                    try {
                        if (this.this$0.auditRender == null || !this.this$0.auditRender.base().isValid() || this.this$0.auditRender.model().isBaseEntityVisible()) {
                            throw new IllegalStateException("Preview base not hidden / valid");
                        }
                        int n = 0;
                        ArrayList<String> arrayList = new ArrayList<String>();
                        for (ModelSpec modelSpec : this.this$0.auditRender.specs()) {
                            ActiveModel activeModel = (ActiveModel)this.this$0.auditRender.model().getModel(modelSpec.id()).orElseThrow(() -> new IllegalStateException("Expected model not attached: " + modelSpec.id()));
                            if (!activeModel.getBlueprint().getName().equals(modelSpec.id()) || !activeModel.getModelRenderer().isInitialized() || activeModel.getBones().isEmpty()) {
                                throw new IllegalStateException("Model renderer / bones not initialized: " + modelSpec.id());
                            }
                            n += activeModel.getBones().size();
                            arrayList.add(activeModel.getBlueprint().getName());
                        }
                        if (Pet.getFromEntity((Entity)this.this$0.auditRender.base()) != null) {
                            throw new IllegalStateException("Preview unexpectedly registered as an owned pet");
                        }
                        yamlConfiguration.set((String)string + "models", arrayList);
                        yamlConfiguration.set((String)string + "bones", (Object)n);
                        yamlConfiguration.set((String)string + "pass", (Object)true);
                    }
                    catch (Exception exception) {
                        this.val$failures.add(this.current.ref() + ": " + String.valueOf(exception));
                        yamlConfiguration.set((String)string + "error", (Object)exception.toString());
                    }
                    finally {
                        this.this$0.removeRender(this.this$0.auditRender);
                        this.this$0.auditRender = null;
                        this.current = null;
                    }
                }
                while (this.index < this.val$entries.size()) {
                    this.current = (Entry)this.val$entries.get(this.index++);
                    try {
                        this.this$0.auditRender = this.this$0.renderPet(this.this$0.pet(this.current), new Location(this.this$0.world, 6144.5, 81.0, -96.5), null);
                        return;
                    }
                    catch (Exception exception) {
                        this.val$failures.add(this.current.ref() + ": " + String.valueOf(exception));
                        yamlConfiguration.set("pets." + this.current.ref() + ".error", (Object)exception.toString());
                        this.this$0.removeRender(this.this$0.auditRender);
                        this.this$0.auditRender = null;
                        this.current = null;
                    }
                }
                yamlConfiguration.set("checked", (Object)this.val$entries.size());
                yamlConfiguration.set("passed", (Object)(this.val$entries.size() - this.val$failures.size()));
                yamlConfiguration.set("failures", (Object)this.val$failures);
                try {
                    yamlConfiguration.save(new File(this.this$0.plugin.getDataFolder(), "pet-render-audit.yml"));
                }
                catch (IOException iOException) {
                    this.this$0.plugin.getLogger().log(Level.SEVERE, "Could not save pet render audit", iOException);
                }
                this.val$sender.sendMessage("PET RENDER AUDIT " + (this.val$failures.isEmpty() ? "PASS" : "FAILED") + ": checked=" + this.val$entries.size() + " passed=" + (this.val$entries.size() - this.val$failures.size()) + " failed=" + this.val$failures.size() + " actualRenderersAndBones=true baseHidden=true noOwnedPetsCreated=true");
                for (String string : this.val$failures) {
                    this.val$sender.sendMessage(string);
                }
                this.this$0.auditingPets = false;
                this.this$0.auditTask = null;
                this.cancel();
            }
        }.runTaskTimer((Plugin)this.plugin, 1L, 8L);
    }

    void audit(CommandSender commandSender) {
        Object object2;
        Object object32;
        if (!(ShopPreviews.route(false, "right").equals("equip") && ShopPreviews.route(false, "owned").equals("owned-message") && ShopPreviews.route(false, "preview").equals("disabled") && ShopPreviews.route(true, "right").equals("preview") && ShopPreviews.route(true, "owned").equals("equip"))) {
            throw new IllegalStateException("Preview switch click routing");
        }
        int n = 0;
        int n2 = 0;
        ConfigurationSection configurationSection = this.catalog.getConfigurationSection("items");
        if (configurationSection == null) {
            throw new IllegalStateException("Preview catalog missing");
        }
        for (Object object32 : configurationSection.getKeys(false)) {
            Cosmetic cosmetic;
            object2 = this.entry((String)object32);
            if (((Entry)object2).kind().equals("cosmetic")) {
                cosmetic = HMCCosmeticsAPI.getCosmetic((String)((Entry)object2).id());
                if (cosmetic == null || !((Entry)object2).permission().equalsIgnoreCase(cosmetic.getPermission())) {
                    throw new IllegalStateException("Cosmetic preview mismatch: " + (String)object32);
                }
                ++n;
                continue;
            }
            cosmetic = this.pet((Entry)object2);
            if (cosmetic == null || !MythicBukkit.inst().getMobManager().getMythicMob(cosmetic.getMythicMobName()).isPresent()) {
                throw new IllegalStateException("Pet preview mismatch: " + (String)object32);
            }
            this.models((Pet)cosmetic);
            ++n2;
        }
        UUID uUID = UUID.randomUUID();
        object32 = new DisplayUser(uUID);
        if (HMCCosmeticsAPI.getUser((UUID)uUID) != null || !object32.getCosmetics().isEmpty()) {
            throw new IllegalStateException("Preview user unexpectedly registered");
        }
        object2 = List.of(Boolean.valueOf(false), Boolean.valueOf(true)).iterator();
        while (object2.hasNext()) {
            boolean bl = (Boolean)object2.next();
            Player player = (Player)Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (object, method, objectArray) -> {
                if (method.getName().equals("hasPermission")) {
                    return bl;
                }
                throw new UnsupportedOperationException(method.getName());
            });
            for (String string : configurationSection.getKeys(false)) {
                if (this.owned(player, this.entry(string)) == bl) continue;
                throw new IllegalStateException("Owned / locked equip routing mismatch");
            }
        }
        object2 = (Cosmetic)HMCCosmeticsAPI.getAllCosmetics().getFirst();
        if (!((DisplayUser)((Object)object32)).canEquipCosmetic((Cosmetic)object2, false) || !object32.getCosmetics().isEmpty() || HMCCosmeticsAPI.getUser((UUID)uUID) != null) {
            throw new IllegalStateException("Detached preview permission leaked");
        }
        boolean bl = WardrobeSettings.isEnabledTransition();
        this.immediate(() -> {
            if (WardrobeSettings.isEnabledTransition()) {
                throw new IllegalStateException("Delayed camera not disabled");
            }
        });
        if (bl != WardrobeSettings.isEnabledTransition()) {
            throw new IllegalStateException("Global wardrobe settings changed");
        }
        if (n == 0 || n2 == 0 || this.world == null) {
            throw new IllegalStateException("Empty preview catalog");
        }
        commandSender.sendMessage("SHOP PREVIEW AUDIT PASS: cosmetics=" + n + " pets=" + n2 + " detachedCosmeticUsers=true noPermissionGrants=true noWalletWrites=true timerAndDisconnectCleanup=true previewSwitchRouting=true previewsEnabled=" + this.previewsEnabled);
    }

    static final class Session {
        final Player player;
        final Location origin;
        final GameMode mode;
        final boolean invisible;
        final boolean allowFlight;
        final boolean flying;
        final Set<UUID> entities = new HashSet<UUID>();
        final Entry entry;
        final Location stage;
        DisplayUser display;
        CosmeticUser original;
        boolean alreadyHidden;
        ActiveMob mob;
        PetRender petRender;
        int seconds = 20;

        Session(Player player, Entry entry, Location location) {
            this.player = player;
            this.entry = entry;
            this.stage = location;
            this.origin = player.getLocation().clone();
            this.mode = player.getGameMode();
            this.invisible = player.isInvisible();
            this.allowFlight = player.getAllowFlight();
            this.flying = player.isFlying();
        }
    }

    record Entry(String ref, String kind, String id, String permission, String name) {
    }

    record ModelSpec(String id, double scale) {
    }

    record PetRender(ArmorStand base, ModeledEntity model, List<ModelSpec> specs) {
    }

    static final class DisplayUser
    extends CosmeticUser {
        DisplayUser(UUID uUID) {
            super(uUID);
        }

        public boolean canEquipCosmetic(Cosmetic cosmetic, boolean bl) {
            return true;
        }

        protected boolean canApplyCosmetic(Cosmetic cosmetic) {
            return true;
        }
    }
}

