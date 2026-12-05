/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBossBar;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

final class BossBarFilter
extends PacketListenerAbstract {
    final JavaPlugin plugin;
    final Predicate<UUID> hide;
    final Map<UUID, Map<UUID, Bar>> players = new ConcurrentHashMap<UUID, Map<UUID, Bar>>();
    List<String> optional;

    BossBarFilter(JavaPlugin javaPlugin, Predicate<UUID> predicate) {
        super(PacketListenerPriority.HIGHEST);
        this.plugin = javaPlugin;
        this.hide = predicate;
    }

    void start() {
        this.plugin.getConfig().addDefault("optional-bossbar-titles", List.of("global mine", "kratos", "announcement", "server event", "play.minecraftbangladesh.com"));
        this.plugin.getConfig().options().copyDefaults(true);
        this.plugin.saveConfig();
        this.optional = this.plugin.getConfig().getStringList("optional-bossbar-titles").stream().map(string -> string.toLowerCase(Locale.ROOT)).filter(string -> !string.isBlank()).toList();
        PacketEvents.getAPI().getEventManager().registerListener((PacketListenerCommon)this);
    }

    boolean optional(Component component) {
        String string = PlainTextComponentSerializer.plainText().serialize(component).toLowerCase(Locale.ROOT);
        return this.optional.stream().anyMatch(string::contains);
    }

    void send(Player player, WrapperPlayServerBossBar wrapperPlayServerBossBar) {
        PacketEvents.getAPI().getPlayerManager().sendPacketSilently((Object)player, (PacketWrapper)wrapperPlayServerBossBar);
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public void onPacketSend(PacketSendEvent packetSendEvent) {
        Map map;
        Object object;
        if (packetSendEvent.isCancelled() || packetSendEvent.getPacketType() != PacketType.Play.Server.BOSS_BAR || !((object = packetSendEvent.getPlayer()) instanceof Player)) {
            return;
        }
        Player player = (Player)object;
        object = new WrapperPlayServerBossBar(packetSendEvent);
        UUID uUID2 = player.getUniqueId();
        Map map2 = map = this.players.computeIfAbsent(uUID2, uUID -> new HashMap());
        synchronized (map2) {
            boolean bl;
            if (object.getAction() == WrapperPlayServerBossBar.Action.REMOVE) {
                Bar bar = (Bar)map.remove(object.getUUID());
                if (bar != null && bar.hidden) {
                    packetSendEvent.setCancelled(true);
                }
                return;
            }
            Bar bar = (Bar)map.get(object.getUUID());
            if (object.getAction() == WrapperPlayServerBossBar.Action.ADD) {
                bar = new Bar((WrapperPlayServerBossBar)object);
                map.put(bar.id, bar);
            } else if (bar != null) {
                bar.update((WrapperPlayServerBossBar)object);
            }
            if (bar == null) {
                return;
            }
            boolean bl2 = bl = this.hide.test(uUID2) && this.optional(bar.title);
            if (bl) {
                if (!bar.hidden && object.getAction() != WrapperPlayServerBossBar.Action.ADD) {
                    this.send(player, new WrapperPlayServerBossBar(bar.id, WrapperPlayServerBossBar.Action.REMOVE));
                }
                bar.hidden = true;
                packetSendEvent.setCancelled(true);
            } else if (bar.hidden) {
                bar.hidden = false;
                packetSendEvent.setCancelled(true);
                this.send(player, bar.add());
            }
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    void refresh(Player player) {
        Map<UUID, Bar> map = this.players.get(player.getUniqueId());
        if (map == null) {
            return;
        }
        Map<UUID, Bar> map2 = map;
        synchronized (map2) {
            for (Bar bar : map.values()) {
                boolean bl;
                boolean bl2 = bl = this.hide.test(player.getUniqueId()) && this.optional(bar.title);
                if (bl == bar.hidden) continue;
                bar.hidden = bl;
                this.send(player, bl ? new WrapperPlayServerBossBar(bar.id, WrapperPlayServerBossBar.Action.REMOVE) : bar.add());
            }
        }
    }

    void forget(UUID uUID) {
        this.players.remove(uUID);
    }

    void stop() {
        PacketEvents.getAPI().getEventManager().unregisterListener((PacketListenerCommon)this);
        this.players.clear();
    }

    int audit() {
        if (!this.optional((Component)Component.text((String)"Global Mine | 1/200")) || this.optional((Component)Component.text((String)"Ancient Dragon | 1800 HP"))) {
            throw new IllegalStateException("Optional/combat bar classification mismatch");
        }
        UUID uUID = new UUID(0L, 95L);
        WrapperPlayServerBossBar wrapperPlayServerBossBar = new WrapperPlayServerBossBar(uUID, WrapperPlayServerBossBar.Action.ADD);
        wrapperPlayServerBossBar.setTitle((Component)Component.text((String)"Global Mine"));
        wrapperPlayServerBossBar.setHealth(0.4f);
        wrapperPlayServerBossBar.setColor(BossBar.Color.YELLOW);
        wrapperPlayServerBossBar.setOverlay(BossBar.Overlay.PROGRESS);
        wrapperPlayServerBossBar.setFlags(EnumSet.noneOf(BossBar.Flag.class));
        Bar bar = new Bar(wrapperPlayServerBossBar);
        WrapperPlayServerBossBar wrapperPlayServerBossBar2 = new WrapperPlayServerBossBar(uUID, WrapperPlayServerBossBar.Action.UPDATE_HEALTH);
        wrapperPlayServerBossBar2.setHealth(0.8f);
        bar.update(wrapperPlayServerBossBar2);
        if (bar.add().getHealth() != 0.8f || !bar.add().getTitle().equals((Object)wrapperPlayServerBossBar.getTitle())) {
            throw new IllegalStateException("Hidden bar restoration lost updates");
        }
        return 3;
    }

    static final class Bar {
        final UUID id;
        Component title;
        float health;
        BossBar.Color color;
        BossBar.Overlay overlay;
        EnumSet<BossBar.Flag> flags;
        boolean hidden;

        Bar(WrapperPlayServerBossBar wrapperPlayServerBossBar) {
            this.id = wrapperPlayServerBossBar.getUUID();
            this.update(wrapperPlayServerBossBar);
        }

        void update(WrapperPlayServerBossBar wrapperPlayServerBossBar) {
            switch (wrapperPlayServerBossBar.getAction()) {
                case ADD: {
                    this.title = wrapperPlayServerBossBar.getTitle();
                    this.health = wrapperPlayServerBossBar.getHealth();
                    this.color = wrapperPlayServerBossBar.getColor();
                    this.overlay = wrapperPlayServerBossBar.getOverlay();
                    this.flags = wrapperPlayServerBossBar.getFlags().clone();
                    break;
                }
                case UPDATE_TITLE: {
                    this.title = wrapperPlayServerBossBar.getTitle();
                    break;
                }
                case UPDATE_HEALTH: {
                    this.health = wrapperPlayServerBossBar.getHealth();
                    break;
                }
                case UPDATE_STYLE: {
                    this.color = wrapperPlayServerBossBar.getColor();
                    this.overlay = wrapperPlayServerBossBar.getOverlay();
                    break;
                }
                case UPDATE_FLAGS: {
                    this.flags = wrapperPlayServerBossBar.getFlags().clone();
                    break;
                }
            }
        }

        WrapperPlayServerBossBar add() {
            WrapperPlayServerBossBar wrapperPlayServerBossBar = new WrapperPlayServerBossBar(this.id, WrapperPlayServerBossBar.Action.ADD);
            wrapperPlayServerBossBar.setTitle(this.title);
            wrapperPlayServerBossBar.setHealth(this.health);
            wrapperPlayServerBossBar.setColor(this.color);
            wrapperPlayServerBossBar.setOverlay(this.overlay);
            wrapperPlayServerBossBar.setFlags((EnumSet)this.flags.clone());
            return wrapperPlayServerBossBar;
        }
    }
}

