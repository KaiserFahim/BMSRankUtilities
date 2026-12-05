package bms.rankutilities;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.bossbar.BossBar;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.*;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBossBar;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBossBar.Action;

final class BossBarFilter extends PacketListenerAbstract {
    static final class Bar {
        final UUID id;Component title;float health;BossBar.Color color;BossBar.Overlay overlay;EnumSet<BossBar.Flag> flags;boolean hidden;
        Bar(WrapperPlayServerBossBar w){id=w.getUUID();update(w);}
        void update(WrapperPlayServerBossBar w){
            switch(w.getAction()){
                case ADD -> {title=w.getTitle();health=w.getHealth();color=w.getColor();overlay=w.getOverlay();flags=w.getFlags().clone();}
                case UPDATE_TITLE -> title=w.getTitle();
                case UPDATE_HEALTH -> health=w.getHealth();
                case UPDATE_STYLE -> {color=w.getColor();overlay=w.getOverlay();}
                case UPDATE_FLAGS -> flags=w.getFlags().clone();
                default -> {}
            }
        }
        WrapperPlayServerBossBar add(){var w=new WrapperPlayServerBossBar(id,Action.ADD);w.setTitle(title);w.setHealth(health);w.setColor(color);w.setOverlay(overlay);w.setFlags(flags.clone());return w;}
    }
    final JavaPlugin plugin;final Predicate<UUID> hide;
    final Map<UUID,Map<UUID,Bar>> players=new ConcurrentHashMap<>();
    List<String> optional;
    BossBarFilter(JavaPlugin plugin,Predicate<UUID> hide){super(PacketListenerPriority.HIGHEST);this.plugin=plugin;this.hide=hide;}
    void start(){
        plugin.getConfig().addDefault("optional-bossbar-titles",List.of("global mine","kratos","announcement","server event","play.minecraftbangladesh.com"));
        plugin.getConfig().options().copyDefaults(true);plugin.saveConfig();
        optional=plugin.getConfig().getStringList("optional-bossbar-titles").stream().map(s->s.toLowerCase(Locale.ROOT)).filter(s->!s.isBlank()).toList();
        PacketEvents.getAPI().getEventManager().registerListener(this);
    }
    boolean optional(Component title){String text=PlainTextComponentSerializer.plainText().serialize(title).toLowerCase(Locale.ROOT);return optional.stream().anyMatch(text::contains);}
    void send(Player p,WrapperPlayServerBossBar w){PacketEvents.getAPI().getPlayerManager().sendPacketSilently(p,w);}
    @Override public void onPacketSend(PacketSendEvent e){
        if(e.isCancelled()||e.getPacketType()!=PacketType.Play.Server.BOSS_BAR||!(e.getPlayer() instanceof Player p))return;
        var w=new WrapperPlayServerBossBar(e);UUID id=p.getUniqueId();
        Map<UUID,Bar> known=players.computeIfAbsent(id,k->new HashMap<>());
        synchronized(known){
            if(w.getAction()==Action.REMOVE){Bar old=known.remove(w.getUUID());if(old!=null&&old.hidden)e.setCancelled(true);return;}
            Bar b=known.get(w.getUUID());
            if(w.getAction()==Action.ADD){b=new Bar(w);known.put(b.id,b);}else if(b!=null)b.update(w);
            if(b==null)return;
            boolean shouldHide=hide.test(id)&&optional(b.title);
            if(shouldHide){
                if(!b.hidden&&w.getAction()!=Action.ADD)send(p,new WrapperPlayServerBossBar(b.id,Action.REMOVE));
                b.hidden=true;e.setCancelled(true);
            }else if(b.hidden){b.hidden=false;e.setCancelled(true);send(p,b.add());}
        }
    }
    void refresh(Player p){
        Map<UUID,Bar> known=players.get(p.getUniqueId());if(known==null)return;
        synchronized(known){for(Bar b:known.values()){
            boolean now=hide.test(p.getUniqueId())&&optional(b.title);
            if(now==b.hidden)continue;b.hidden=now;
            send(p,now?new WrapperPlayServerBossBar(b.id,Action.REMOVE):b.add());
        }}
    }
    void forget(UUID id){players.remove(id);}
    void stop(){PacketEvents.getAPI().getEventManager().unregisterListener(this);players.clear();}
    int audit(){
        if(!optional(Component.text("Global Mine | 1/200"))||optional(Component.text("Ancient Dragon | 1800 HP")))throw new IllegalStateException("Optional/combat bar classification mismatch");
        UUID id=new UUID(0,95);var add=new WrapperPlayServerBossBar(id,Action.ADD);add.setTitle(Component.text("Global Mine"));add.setHealth(.4f);add.setColor(BossBar.Color.YELLOW);add.setOverlay(BossBar.Overlay.PROGRESS);add.setFlags(EnumSet.noneOf(BossBar.Flag.class));
        Bar bar=new Bar(add);var update=new WrapperPlayServerBossBar(id,Action.UPDATE_HEALTH);update.setHealth(.8f);bar.update(update);
        if(bar.add().getHealth()!=.8f||!bar.add().getTitle().equals(add.getTitle()))throw new IllegalStateException("Hidden bar restoration lost updates");return 3;
    }
}
