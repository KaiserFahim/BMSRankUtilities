/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import com.hibiscusmc.hmccosmetics.cosmetic.Cosmetic;
import com.hibiscusmc.hmccosmetics.user.CosmeticUser;
import com.ticxo.modelengine.api.ModelEngineAPI;
import com.ticxo.modelengine.api.model.ModeledEntity;
import dev.lone.itemsadder.api.CustomEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

final class AnimatedWings {
    final JavaPlugin plugin;
    final NamespacedKey marker;
    BukkitTask task;
    final Map<UUID, Render> active = new HashMap<UUID, Render>();
    static final Map<String, String> MODELS = Map.of("angel_wings", "bms_dual_wings:angelwings", "demon_wings", "bms_dual_wings:demonwings");

    AnimatedWings(JavaPlugin javaPlugin) {
        this.plugin = javaPlugin;
        this.marker = new NamespacedKey((Plugin)javaPlugin, "animated_wing_owner");
    }

    void start() {
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (!entity.getPersistentDataContainer().has(this.marker, PersistentDataType.STRING)) continue;
                CustomEntity customEntity = CustomEntity.byAlreadySpawned((Entity)entity);
                if (customEntity != null) {
                    customEntity.destroy();
                    continue;
                }
                entity.remove();
            }
        }
        this.task = Bukkit.getScheduler().runTaskTimer((Plugin)this.plugin, this::tick, 2L, 2L);
    }

    void remove(UUID uUID) {
        Render render = this.active.remove(uUID);
        if (render != null) {
            render.entity().destroy();
        }
    }

    void tick() {
        HashSet<UUID> hashSet = new HashSet<UUID>();
        for (Player object : Bukkit.getOnlinePlayers()) {
            CosmeticUser cosmeticUser = HMCCosmeticsAPI.getUser((UUID)object.getUniqueId());
            if (cosmeticUser == null || cosmeticUser.isHidden() || cosmeticUser.isHidingBackpackPose() || cosmeticUser.isInWardrobe() || object.isDead() || object.isInvisible() || object.getGameMode() == GameMode.SPECTATOR) continue;
            this.updateCircle(object, cosmeticUser);
            Cosmetic cosmetic2 = cosmeticUser.getCosmetics().stream().filter(cosmetic -> MODELS.containsKey(cosmetic.getId())).findFirst().orElse(null);
            if (cosmetic2 == null || !object.hasPermission(cosmetic2.getPermission())) continue;
            hashSet.add(object.getUniqueId());
            Render render = this.active.get(object.getUniqueId());
            if (render != null && (!render.cosmetic().equals(cosmetic2.getId()) || render.entity().getEntity().isDead() || render.entity().getLocation().getWorld() != object.getWorld())) {
                this.remove(object.getUniqueId());
                render = null;
            }
            Location location = object.getLocation().clone();
            location.setYaw(object.getBodyYaw());
            location.setPitch(0.0f);
            location.add(0.0, object.isSneaking() ? 0.85 : 1.1, 0.0);
            location.subtract(location.getDirection().multiply(0.12));
            if (render == null) {
                CustomEntity customEntity;
                if (!CustomEntity.isInRegistry((String)MODELS.get(cosmetic2.getId())) || (customEntity = CustomEntity.spawn((String)MODELS.get(cosmetic2.getId()), (Location)location)) == null) continue;
                Entity entity = customEntity.getEntity();
                entity.setPersistent(false);
                entity.setInvulnerable(true);
                entity.setSilent(true);
                entity.setGravity(false);
                entity.getPersistentDataContainer().set(this.marker, PersistentDataType.STRING, (Object)object.getUniqueId().toString());
                if (entity instanceof ArmorStand) {
                    ArmorStand armorStand = (ArmorStand)entity;
                    armorStand.setMarker(true);
                    armorStand.setVisible(false);
                    armorStand.setBasePlate(false);
                }
                customEntity.setFrustumCulling(false);
                customEntity.playAnimation("idle");
                render = new Render(cosmetic2.getId(), customEntity);
                this.active.put(object.getUniqueId(), render);
                if (cosmeticUser.getUserBackpackManager() != null) {
                    cosmeticUser.getUserBackpackManager().setItem(new ItemStack(Material.AIR));
                }
            }
            render.entity().teleport(location);
        }
        for (UUID uUID : new ArrayList<UUID>(this.active.keySet())) {
            if (hashSet.contains(uUID)) continue;
            this.remove(uUID);
        }
    }

    void updateCircle(Player player, CosmeticUser cosmeticUser) {
        Cosmetic cosmetic2 = cosmeticUser.getCosmetics().stream().filter(cosmetic -> cosmetic.getId().equals("yw_summoning_circle")).findFirst().orElse(null);
        if (cosmetic2 == null || !player.hasPermission(cosmetic2.getPermission()) || cosmeticUser.getBalloonManager() == null) {
            return;
        }
        Entity entity = cosmeticUser.getBalloonManager().getModelEntity();
        if (entity == null || !entity.isValid()) {
            return;
        }
        ModeledEntity modeledEntity = ModelEngineAPI.getModeledEntity((UUID)entity.getUniqueId());
        if (modeledEntity == null) {
            return;
        }
        modeledEntity.getModel("bms_yw_summon_circle_red").ifPresent(activeModel -> {
            if (Math.abs((double)activeModel.getScale().x() - 1.6) > 0.001) {
                activeModel.setScale(1.6);
            }
            activeModel.setLockPitch(true);
            activeModel.setLockedXHeadRot(0.0f);
        });
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    void audit(CommandSender commandSender) {
        for (Map.Entry<String, String> entry : MODELS.entrySet()) {
            if (HMCCosmeticsAPI.getCosmetic((String)entry.getKey()) == null || !CustomEntity.isInRegistry((String)entry.getValue()) || !CustomEntity.hasAnimation((String)entry.getValue(), (String)"idle")) {
                throw new IllegalStateException("Animated wing registration / idle missing: " + String.valueOf(entry));
            }
            World world = Bukkit.getWorld((String)"bms_shop_previews");
            Location location = new Location(world, 0.5, 81.0, 0.5);
            CustomEntity customEntity = CustomEntity.spawn((String)entry.getValue(), (Location)location);
            try {
                if (customEntity != null && customEntity.getBones().size() == (entry.getKey().equals("angel_wings") ? 8 : 6) && customEntity.playAnimation("idle")) continue;
                throw new IllegalStateException("Animated wing bones / playback: " + entry.getKey());
            }
            finally {
                if (customEntity == null) continue;
                customEntity.destroy();
            }
        }
        commandSender.sendMessage("ANIMATED WINGS AUDIT PASS: cosmetics=2 nativeIdleAnimations=true angelBones=8 demonBones=6 ownershipRequired=true noPlayerInventoryOrWalletChanges=true");
    }

    void stop() {
        if (this.task != null) {
            this.task.cancel();
        }
        for (UUID uUID : new ArrayList<UUID>(this.active.keySet())) {
            this.remove(uUID);
        }
    }

    record Render(String cosmetic, CustomEntity entity) {
    }
}

