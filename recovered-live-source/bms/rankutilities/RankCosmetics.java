/*
 * Decompiled with CFR 0.152.
 */
package bms.rankutilities;

import bms.rankutilities.RankPlatform;
import bms.rankutilities.RankRewardCatalog;
import com.hibiscusmc.hmccosmetics.api.HMCCosmeticsAPI;
import com.hibiscusmc.hmccosmetics.cosmetic.Cosmetic;
import com.hibiscusmc.hmccosmetics.user.CosmeticUser;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.context.ContextConsumer;
import net.luckperms.api.event.EventSubscription;
import net.luckperms.api.event.node.NodeAddEvent;
import net.luckperms.api.event.node.NodeRemoveEvent;
import net.luckperms.api.model.PermissionHolder;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.InheritanceNode;
import net.luckperms.api.node.types.PermissionNode;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.Plugin;

final class RankCosmetics
implements ContextCalculator<Player> {
    static final String CONTEXT = "bms-rank-cosmetic";
    static final long PERIOD_SECONDS = 2592000L;
    final RankPlatform platform;
    final RankRewardCatalog rewardCatalog;
    final Map<UUID, Cycles> contexts = new ConcurrentHashMap<UUID, Cycles>();
    final List<EventSubscription<?>> subscriptions = new ArrayList();

    static int window(Instant instant, Instant instant2) {
        return (int)Math.max(0L, Duration.between(instant, instant2).getSeconds() / 2592000L);
    }

    static Instant nextWindow(Instant instant, Instant instant2) {
        return instant.plusSeconds(((long)RankCosmetics.window(instant, instant2) + 1L) * 2592000L);
    }

    RankCosmetics(RankPlatform rankPlatform) {
        this.platform = rankPlatform;
        this.rewardCatalog = new RankRewardCatalog(rankPlatform);
        LuckPerms luckPerms = LuckPermsProvider.get();
        Bukkit.getPluginManager().registerEvents(new Listener(this){
            final /* synthetic */ RankCosmetics this$0;
            {
                RankCosmetics rankCosmetics2 = rankCosmetics;
                Objects.requireNonNull(rankCosmetics2);
                this.this$0 = rankCosmetics2;
            }

            @EventHandler
            public void loaded(ServerLoadEvent serverLoadEvent) {
                this.this$0.rewardCatalog.reload();
            }
        }, (Plugin)rankPlatform.plugin);
        ConfigurationSection configurationSection = rankPlatform.data.getConfigurationSection("players");
        if (configurationSection != null) {
            for (String string : configurationSection.getKeys(false)) {
                try {
                    UUID uUID = UUID.fromString(string);
                    String string2 = rankPlatform.data.getString(this.root(uUID) + ".paid-cycle");
                    String string3 = rankPlatform.data.getString(this.root(uUID) + ".youtube-cycle");
                    this.contexts.put(uUID, this.snapshot(uUID, string2, string3));
                }
                catch (IllegalArgumentException illegalArgumentException) {}
            }
        }
        luckPerms.getContextManager().registerCalculator((ContextCalculator)this);
        this.subscriptions.add(luckPerms.getEventBus().subscribe((Object)rankPlatform.plugin, NodeAddEvent.class, nodeAddEvent -> {
            PermissionHolder permissionHolder = nodeAddEvent.getTarget();
            if (permissionHolder instanceof User) {
                User user = (User)permissionHolder;
                this.changed(user.getUniqueId());
            }
        }));
        this.subscriptions.add(luckPerms.getEventBus().subscribe((Object)rankPlatform.plugin, NodeRemoveEvent.class, nodeRemoveEvent -> {
            PermissionHolder permissionHolder = nodeRemoveEvent.getTarget();
            if (permissionHolder instanceof User) {
                User user = (User)permissionHolder;
                this.changed(user.getUniqueId());
            }
        }));
    }

    void changed(UUID uUID) {
        if (this.platform.plugin.isEnabled()) {
            Bukkit.getScheduler().runTask((Plugin)this.platform.plugin, () -> {
                Player player = Bukkit.getPlayer((UUID)uUID);
                if (player != null) {
                    this.sync(player);
                }
            });
        }
    }

    String root(UUID uUID) {
        return this.platform.root(uUID) + ".rank-cosmetics";
    }

    String cycleRoot(UUID uUID, String string) {
        return this.root(uUID) + ".cycles." + string;
    }

    static boolean qualifies(String string, Collection<? extends Node> collection, Instant instant) {
        int n = RankPlatform.RANKS.indexOf(string);
        for (Node node : collection) {
            InheritanceNode inheritanceNode;
            if (!(node instanceof InheritanceNode) || !(inheritanceNode = (InheritanceNode)node).getValue() || !inheritanceNode.getContexts().isEmpty() || inheritanceNode.hasExpiry() && !inheritanceNode.getExpiry().isAfter(instant)) continue;
            String string2 = inheritanceNode.getGroupName();
            int n2 = RankPlatform.RANKS.indexOf(string2);
            if (n >= 0 && n < 3 && n2 >= n && n2 < 3) {
                return true;
            }
            if (!string.equals("youtuber") || !string2.equals(string)) continue;
            return true;
        }
        return false;
    }

    static String context(String string, String string2) {
        return string + "_" + string2;
    }

    static boolean live(String string, Instant instant) {
        return string != null && (string.equals("permanent") || Instant.parse(string).isAfter(instant));
    }

    Cycles snapshot(UUID uUID, String string, String string2) {
        return new Cycles(string, string2, string == null ? null : this.platform.data.getString(this.cycleRoot(uUID, string) + ".expiry"), string2 == null ? null : this.platform.data.getString(this.cycleRoot(uUID, string2) + ".expiry"));
    }

    public void calculate(Player player, ContextConsumer contextConsumer) {
        Cycles cycles = this.contexts.get(player.getUniqueId());
        if (cycles == null) {
            return;
        }
        User user = LuckPermsProvider.get().getUserManager().getUser(player.getUniqueId());
        if (user == null) {
            return;
        }
        Instant instant = Instant.now();
        Collection collection = user.getNodes();
        if (cycles.paid() != null && RankCosmetics.live(cycles.paidExpiry(), instant)) {
            for (String string : RankPlatform.RANKS.subList(0, 3)) {
                if (!RankCosmetics.qualifies(string, collection, instant)) continue;
                contextConsumer.accept(CONTEXT, RankCosmetics.context(cycles.paid(), string));
            }
        }
        if (cycles.youtube() != null && RankCosmetics.live(cycles.youtubeExpiry(), instant) && RankCosmetics.qualifies("youtuber", collection, instant)) {
            contextConsumer.accept(CONTEXT, RankCosmetics.context(cycles.youtube(), "youtuber"));
        }
    }

    Mode mode(String string) {
        String string2 = this.platform.config.getString("rank-cosmetics.default-mode", "RANK_LINKED");
        String string3 = this.platform.rank(string).getString("cosmetic-rewards-mode", "INHERIT");
        return Mode.valueOf((string3.equalsIgnoreCase("INHERIT") ? string2 : string3).toUpperCase(Locale.ROOT));
    }

    void validate() {
        Mode.valueOf(this.platform.config.getString("rank-cosmetics.default-mode", "RANK_LINKED").toUpperCase(Locale.ROOT));
        for (String string : RankPlatform.RANKS) {
            this.mode(string);
        }
        this.rewardCatalog.reload();
    }

    String expiry(Instant instant) {
        return instant == null ? "permanent" : instant.toString();
    }

    boolean unexpired(String string) {
        return string.equals("permanent") || Instant.parse(string).isAfter(Instant.now());
    }

    String create(UUID uUID, String string, Instant instant) {
        String string2 = UUID.randomUUID().toString();
        String string3 = this.cycleRoot(uUID, string2);
        this.platform.data.set(string3 + ".rank", (Object)string);
        this.platform.data.set(string3 + ".expiry", (Object)this.expiry(instant));
        this.platform.data.set(string3 + ".mode", (Object)this.mode(string).name());
        this.platform.data.set(string3 + ".started", (Object)Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        this.platform.data.set(string3 + ".allowance", (Object)this.platform.rank(string).getInt("gifts"));
        this.platform.data.set(string3 + ".spent", (Object)0);
        this.platform.dirty = true;
        return string2;
    }

    void membership(Player player, String string, Instant instant, boolean bl) {
        UUID uUID = player.getUniqueId();
        String string2 = this.root(uUID) + ".paid-cycle";
        String string3 = this.platform.data.getString(string2);
        if (!bl || string3 == null || !this.platform.data.contains(this.cycleRoot(uUID, string3))) {
            string3 = this.create(uUID, string, instant);
        }
        String string4 = this.cycleRoot(uUID, string3);
        this.platform.data.set(string2, (Object)string3);
        this.platform.data.set(string4 + ".rank", (Object)string);
        this.platform.data.set(string4 + ".expiry", (Object)this.expiry(instant));
        this.platform.data.set(string4 + ".mode", (Object)this.mode(string).name());
        this.platform.data.set(string4 + ".allowance", (Object)this.platform.rank(string).getInt("gifts"));
        this.platform.dirty = true;
        this.platform.saveRequired();
        this.contexts.put(uUID, this.snapshot(uUID, string3, this.platform.data.getString(this.root(uUID) + ".youtube-cycle")));
        this.sync(player);
    }

    void sync(Player player) {
        String string;
        String string2;
        if (this.platform.pending(player.getUniqueId())) {
            this.refreshAccess(player);
            return;
        }
        UUID uUID = player.getUniqueId();
        User user = LuckPermsProvider.get().getUserManager().getUser(uUID);
        if (user == null) {
            return;
        }
        String string3 = this.root(uUID);
        if (!this.platform.data.getBoolean(string3 + ".legacy-imported")) {
            int n = this.platform.data.getInt(this.platform.root(uUID) + ".credits");
            if (n > 0) {
                string2 = this.cycleRoot(uUID, UUID.randomUUID().toString());
                this.platform.data.set(string2 + ".rank", (Object)"legacy");
                this.platform.data.set(string2 + ".expiry", (Object)"permanent");
                this.platform.data.set(string2 + ".mode", (Object)"PERMANENT");
                this.platform.data.set(string2 + ".allowance", (Object)n);
                this.platform.data.set(string2 + ".spent", (Object)0);
            }
            this.platform.data.set(this.platform.root(uUID) + ".credits", (Object)0);
            this.platform.data.set(string3 + ".legacy-imported", (Object)true);
            this.platform.dirty = true;
        }
        RankPlatform.ActiveRank activeRank = this.platform.activeRank(player);
        string2 = this.platform.data.getString(string3 + ".paid-cycle");
        if (activeRank != null) {
            boolean bl;
            string = string2 == null ? "" : this.cycleRoot(uUID, string2);
            boolean bl2 = bl = string2 != null && this.platform.data.contains(string) && this.unexpired(this.platform.data.getString(string + ".expiry", "1970-01-01T00:00:00Z"));
            if (!bl) {
                string2 = this.create(uUID, activeRank.id(), activeRank.expiry());
                this.platform.data.set(string3 + ".paid-cycle", (Object)string2);
                string = this.cycleRoot(uUID, string2);
            }
            this.update(string + ".rank", activeRank.id());
            this.update(string + ".expiry", this.expiry(activeRank.expiry()));
            this.update(string + ".mode", this.mode(activeRank.id()).name());
            this.update(string + ".allowance", this.platform.rank(activeRank.id()).getInt("gifts"));
        } else {
            string2 = null;
        }
        string = null;
        for (Node node : user.getNodes()) {
            String string4;
            InheritanceNode inheritanceNode;
            if (!(node instanceof InheritanceNode) || !(inheritanceNode = (InheritanceNode)node).getValue() || !inheritanceNode.getGroupName().equals("youtuber") || !inheritanceNode.getContexts().isEmpty() || inheritanceNode.hasExpired()) continue;
            string = this.platform.data.getString(string3 + ".youtube-cycle");
            String string5 = string4 = string == null ? "" : this.cycleRoot(uUID, string);
            if (string == null || !this.platform.data.contains(string4) || !this.unexpired(this.platform.data.getString(string4 + ".expiry", "1970-01-01T00:00:00Z"))) {
                string = this.create(uUID, "youtuber", inheritanceNode.hasExpiry() ? inheritanceNode.getExpiry() : null);
                this.platform.data.set(string3 + ".youtube-cycle", (Object)string);
                this.platform.dirty = true;
                string4 = this.cycleRoot(uUID, string);
            }
            this.update(string4 + ".expiry", this.expiry(inheritanceNode.hasExpiry() ? inheritanceNode.getExpiry() : null));
            this.update(string4 + ".mode", this.mode("youtuber").name());
            break;
        }
        this.migrateSelections(uUID);
        this.contexts.put(uUID, this.snapshot(uUID, string2, string));
        this.refreshAccess(player);
    }

    void migrateSelections(UUID uUID) {
        ConfigurationSection configurationSection = this.platform.data.getConfigurationSection(this.root(uUID) + ".cycles");
        if (configurationSection == null) {
            return;
        }
        for (String string : configurationSection.getKeys(false)) {
            String string2 = this.cycleRoot(uUID, string);
            if (!this.platform.data.contains(string2 + ".started")) {
                this.platform.data.set(string2 + ".started", (Object)Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
                this.platform.dirty = true;
            }
            ConfigurationSection configurationSection2 = this.platform.data.getConfigurationSection(string2 + ".grants");
            int n = 0;
            if (configurationSection2 == null) continue;
            for (String string3 : configurationSection2.getKeys(false)) {
                String string4 = string2 + ".grants." + string3;
                if (!this.platform.data.contains(string4 + ".slot")) {
                    this.platform.data.set(string4 + ".slot", (Object)n);
                    this.platform.data.set(string4 + ".window", (Object)0);
                    this.platform.dirty = true;
                }
                ++n;
            }
        }
    }

    Instant started(UUID uUID, String string) {
        return Instant.parse(this.platform.data.getString(this.cycleRoot(uUID, string) + ".started"));
    }

    List<Selection> selections(Player player) {
        UUID uUID = player.getUniqueId();
        ConfigurationSection configurationSection = this.platform.data.getConfigurationSection(this.root(uUID) + ".cycles");
        ArrayList<Selection> arrayList = new ArrayList<Selection>();
        if (configurationSection == null) {
            return arrayList;
        }
        Cycles cycles = this.contexts.get(uUID);
        if (cycles == null) {
            return arrayList;
        }
        Instant instant = Instant.now();
        for (String string : configurationSection.getKeys(false)) {
            ConfigurationSection configurationSection2;
            String string2;
            if (!string.equals(cycles.paid()) && !string.equals(cycles.youtube()) || !this.unexpired(this.platform.data.getString((string2 = this.cycleRoot(uUID, string)) + ".expiry")) || (configurationSection2 = this.platform.data.getConfigurationSection(string2 + ".grants")) == null) continue;
            Instant instant2 = this.started(uUID, string);
            int n = RankCosmetics.window(instant2, instant);
            for (String string3 : configurationSection2.getKeys(false)) {
                String string4 = string2 + ".grants." + string3;
                int n2 = this.platform.data.getInt(string4 + ".slot");
                if (!"RANK_LINKED".equals(this.platform.data.getString(string4 + ".mode")) || n2 >= this.platform.data.getInt(string2 + ".allowance")) continue;
                arrayList.add(new Selection(string, n2, string3, n > this.platform.data.getInt(string4 + ".window"), RankCosmetics.nextWindow(instant2, instant)));
            }
        }
        return arrayList;
    }

    Selection selection(Player player, String string, int n) {
        return this.selections(player).stream().filter(selection -> selection.cycle().equals(string) && selection.slot() == n).findFirst().orElse(null);
    }

    String changeStatus(Selection selection) {
        if (selection.ready()) {
            return "Available now";
        }
        long l = Math.max(0L, Duration.between(Instant.now(), selection.next()).getSeconds());
        return "Available in " + l / 86400L + "d " + l % 86400L / 3600L + "h " + l % 3600L / 60L + "m";
    }

    void refreshAccess(Player player) {
        UUID uUID = player.getUniqueId();
        LuckPermsProvider.get().getContextManager().signalContextUpdate((Object)player);
        CosmeticUser cosmeticUser = HMCCosmeticsAPI.getUser((UUID)uUID);
        if (cosmeticUser != null) {
            for (Cosmetic cosmetic : new ArrayList(cosmeticUser.getCosmetics())) {
                if (!this.recordedLinkedPermission(uUID, cosmetic.getPermission()) || player.hasPermission(cosmetic.getPermission())) continue;
                cosmeticUser.removeCosmeticSlot(cosmetic.getSlot());
            }
        }
    }

    void update(String string, Object object) {
        if (!Objects.equals(this.platform.data.get(string), object)) {
            this.platform.data.set(string, object);
            this.platform.dirty = true;
        }
    }

    boolean recordedLinkedPermission(UUID uUID, String string) {
        if (string == null) {
            return false;
        }
        ConfigurationSection configurationSection = this.platform.data.getConfigurationSection(this.root(uUID) + ".cycles");
        if (configurationSection == null) {
            return false;
        }
        for (String string2 : configurationSection.getKeys(false)) {
            if (configurationSection.getStringList(string2 + ".retired-permissions").stream().anyMatch(string::equalsIgnoreCase)) {
                return true;
            }
            ConfigurationSection configurationSection2 = configurationSection.getConfigurationSection(string2 + ".grants");
            if (configurationSection2 == null) continue;
            for (String string3 : configurationSection2.getKeys(false)) {
                if (!string.equalsIgnoreCase(configurationSection2.getString(string3 + ".permission", "")) || !"RANK_LINKED".equals(configurationSection2.getString(string3 + ".mode"))) continue;
                return true;
            }
        }
        return false;
    }

    String availableCycle(Player player) {
        UUID uUID = player.getUniqueId();
        ConfigurationSection configurationSection = this.platform.data.getConfigurationSection(this.root(uUID) + ".cycles");
        if (configurationSection == null) {
            return null;
        }
        Cycles cycles = this.contexts.get(uUID);
        for (boolean bl : new boolean[]{true, false}) {
            for (String string : configurationSection.getKeys(false)) {
                ConfigurationSection configurationSection2 = configurationSection.getConfigurationSection(string);
                boolean bl2 = configurationSection2.getString("mode").equals("RANK_LINKED");
                if (bl2 != bl || configurationSection2.getInt("spent") >= configurationSection2.getInt("allowance")) continue;
                if (!bl) {
                    return string;
                }
                if (cycles == null || !string.equals(cycles.paid()) && !string.equals(cycles.youtube()) || !this.unexpired(configurationSection2.getString("expiry"))) continue;
                return string;
            }
        }
        return null;
    }

    int available(Player player) {
        UUID uUID = player.getUniqueId();
        ConfigurationSection configurationSection = this.platform.data.getConfigurationSection(this.root(uUID) + ".cycles");
        if (configurationSection == null) {
            return 0;
        }
        Cycles cycles = this.contexts.get(uUID);
        int n = 0;
        for (String string : configurationSection.getKeys(false)) {
            ConfigurationSection configurationSection2 = configurationSection.getConfigurationSection(string);
            boolean bl = configurationSection2.getString("mode").equals("RANK_LINKED");
            if (bl && (cycles == null || !string.equals(cycles.paid()) && !string.equals(cycles.youtube()) || !this.unexpired(configurationSection2.getString("expiry")))) continue;
            n += Math.max(0, configurationSection2.getInt("allowance") - configurationSection2.getInt("spent"));
        }
        return n;
    }

    PermissionNode grant(Player player, String string, String string2, String string3) {
        String string4 = this.cycleRoot(player.getUniqueId(), string3);
        String string5 = this.platform.data.getString(string4 + ".rank");
        Mode mode = Mode.valueOf(this.platform.data.getString(string4 + ".mode"));
        int n = this.platform.data.getInt(string4 + ".spent");
        this.platform.data.set(string4 + ".spent", (Object)(n + 1));
        this.platform.data.set(string4 + ".grants." + string + ".permission", (Object)string2);
        this.platform.data.set(string4 + ".grants." + string + ".mode", (Object)mode.name());
        this.platform.data.set(string4 + ".grants." + string + ".slot", (Object)n);
        this.platform.data.set(string4 + ".grants." + string + ".window", (Object)RankCosmetics.window(this.started(player.getUniqueId(), string3), Instant.now()));
        this.platform.dirty = true;
        this.platform.saveRequired();
        return RankCosmetics.permissionNode(string2, mode, string3, string5);
    }

    PermissionNode replace(Player player, User user, Selection selection, String string, String string2) {
        Object object2;
        Selection selection2 = this.selection(player, selection.cycle(), selection.slot());
        if (selection2 == null || !selection2.ready()) {
            throw new IllegalStateException(selection2 == null ? "This rank selection is no longer active" : this.changeStatus(selection2));
        }
        String string3 = this.cycleRoot(player.getUniqueId(), selection.cycle());
        String string4 = string3 + ".grants." + selection2.cosmetic();
        String string5 = this.platform.data.getString(string4 + ".permission");
        for (Object object2 : new ArrayList(user.getNodes())) {
            if (!RankCosmetics.rankIssued(object2, string5, selection.cycle())) continue;
            user.data().remove(object2);
        }
        ArrayList arrayList = new ArrayList(this.platform.data.getStringList(string3 + ".retired-permissions"));
        if (!arrayList.contains(string5)) {
            arrayList.add(string5);
        }
        this.platform.data.set(string3 + ".retired-permissions", (Object)arrayList);
        this.platform.data.set(string4, null);
        object2 = string3 + ".grants." + string;
        Mode mode = Mode.valueOf(this.platform.data.getString(string3 + ".mode"));
        String string6 = this.platform.data.getString(string3 + ".rank");
        this.platform.data.set((String)object2 + ".permission", (Object)string2);
        this.platform.data.set((String)object2 + ".mode", (Object)mode.name());
        this.platform.data.set((String)object2 + ".slot", (Object)selection.slot());
        this.platform.data.set((String)object2 + ".window", (Object)RankCosmetics.window(this.started(player.getUniqueId(), selection.cycle()), Instant.now()));
        this.platform.dirty = true;
        this.platform.saveRequired();
        return RankCosmetics.permissionNode(string2, mode, selection.cycle(), string6);
    }

    static boolean rankIssued(Node node, String string, String string3) {
        return node instanceof PermissionNode && node.getValue() && node.getKey().equalsIgnoreCase(string) && node.getContexts().getValues(CONTEXT).stream().anyMatch(string2 -> string2.startsWith(string3 + "_"));
    }

    static PermissionNode permissionNode(String string, Mode mode, String string2, String string3) {
        PermissionNode.Builder builder = (PermissionNode.Builder)PermissionNode.builder((String)string).value(true);
        if (mode == Mode.RANK_LINKED) {
            builder.withContext(CONTEXT, RankCosmetics.context(string2, string3));
        }
        return (PermissionNode)builder.build();
    }

    List<String> filteredCatalog() {
        return this.rewardCatalog.eligible();
    }

    List<String> allCatalog() {
        return this.rewardCatalog.all();
    }

    boolean canSelect(String string) {
        return this.rewardCatalog.canSelect(string);
    }

    void decorateCatalog(RankPlatform.Menu menu) {
        this.rewardCatalog.decorate(menu);
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    int audit() {
        Object object2;
        Object object3;
        Instant instant;
        String string2;
        int n = 0;
        Instant instant2 = Instant.now();
        Instant instant3 = instant2.plusSeconds(3600L);
        InheritanceNode inheritanceNode = (InheritanceNode)((InheritanceNode.Builder)InheritanceNode.builder((String)"abyss").expiry((TemporalAccessor)instant3)).build();
        InheritanceNode inheritanceNode2 = (InheritanceNode)((InheritanceNode.Builder)InheritanceNode.builder((String)"celestial").expiry((TemporalAccessor)instant3)).build();
        InheritanceNode inheritanceNode3 = (InheritanceNode)((InheritanceNode.Builder)InheritanceNode.builder((String)"eternal").expiry((TemporalAccessor)instant3)).build();
        for (String string2 : RankPlatform.RANKS.subList(0, 3)) {
            for (InheritanceNode inheritanceNode4 : List.of(inheritanceNode, inheritanceNode2, inheritanceNode3)) {
                if (RankCosmetics.qualifies(string2, List.of(inheritanceNode4), instant2) != RankPlatform.RANKS.indexOf(inheritanceNode4.getGroupName()) >= RankPlatform.RANKS.indexOf(string2)) {
                    throw new IllegalStateException("Rank cosmetic tier qualification");
                }
                ++n;
            }
        }
        if (RankCosmetics.qualifies("abyss", List.of(), instant2) || RankCosmetics.qualifies("abyss", List.of((InheritanceNode)((InheritanceNode.Builder)InheritanceNode.builder((String)"abyss").expiry((TemporalAccessor)instant2.minusSeconds(1L))).build()), instant2) || RankCosmetics.qualifies("abyss", List.of((InheritanceNode)((InheritanceNode.Builder)InheritanceNode.builder((String)"abyss").withContext("server", "elsewhere")).build()), instant2)) {
            throw new IllegalStateException("Expired / removed / contextual rank still qualifies");
        }
        n += 3;
        if (RankCosmetics.qualifies("youtuber", List.of(inheritanceNode3), instant2) || !RankCosmetics.qualifies("youtuber", List.of((InheritanceNode)InheritanceNode.builder((String)"youtuber").build()), instant2) || RankCosmetics.qualifies("abyss", List.of((InheritanceNode)InheritanceNode.builder((String)"youtuber").build()), instant2)) {
            throw new IllegalStateException("Special rank cosmetic isolation");
        }
        n += 3;
        if (RankCosmetics.live(instant2.minusSeconds(1L).toString(), instant2) || !RankCosmetics.live(instant3.toString(), instant2) || !RankCosmetics.live("permanent", instant2)) {
            throw new IllegalStateException("Cosmetic cycle expiry boundary");
        }
        n += 3;
        String string3 = UUID.randomUUID().toString();
        string2 = RankCosmetics.permissionNode("test.cosmetic", Mode.RANK_LINKED, string3, "abyss");
        PermissionNode permissionNode = RankCosmetics.permissionNode("test.cosmetic", Mode.PERMANENT, string3, "abyss");
        if (string2.getContexts().isEmpty() || !string2.getContexts().contains(CONTEXT, RankCosmetics.context(string3, "abyss")) || !permissionNode.getContexts().isEmpty()) {
            throw new IllegalStateException("Permanent purchase and linked reward were mixed");
        }
        n += 3;
        if (!RankCosmetics.rankIssued((Node)string2, "test.cosmetic", string3) || RankCosmetics.rankIssued((Node)permissionNode, "test.cosmetic", string3) || RankCosmetics.rankIssued((Node)string2, "other.cosmetic", string3) || RankCosmetics.rankIssued((Node)string2, "test.cosmetic", "other-cycle")) {
            throw new IllegalStateException("Replacement revoked unrelated or permanent access");
        }
        n += 4;
        for (int i = 0; i < 4; ++i) {
            instant = instant2.plusSeconds((long)i * 2592000L);
            if (RankCosmetics.window(instant2, instant) != i || !RankCosmetics.nextWindow(instant2, instant).equals(instant2.plusSeconds(((long)i + 1L) * 2592000L))) {
                throw new IllegalStateException("Monthly cosmetic change boundary");
            }
            ++n;
        }
        if (RankCosmetics.window(instant2, instant2.plusSeconds(2591999L)) != 0) {
            throw new IllegalStateException("Cosmetic change unlocked early");
        }
        ++n;
        UUID uUID = UUID.randomUUID();
        instant = (Player)Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (object, method, objectArray) -> {
            if (method.getName().equals("getUniqueId")) {
                return uUID;
            }
            throw new UnsupportedOperationException(method.getName());
        });
        try {
            object3 = this.cycleRoot(uUID, string3);
            this.platform.data.set((String)object3 + ".started", (Object)instant2.toString());
            this.platform.data.set((String)object3 + ".rank", (Object)"abyss");
            this.platform.data.set((String)object3 + ".expiry", (Object)instant3.toString());
            this.platform.data.set((String)object3 + ".mode", (Object)"RANK_LINKED");
            this.platform.data.set((String)object3 + ".allowance", (Object)1);
            this.platform.data.set((String)object3 + ".spent", (Object)0);
            this.contexts.put(uUID, new Cycles(string3, null));
            if (this.available((Player)instant) != 1 || !string3.equals(this.availableCycle((Player)instant))) {
                throw new IllegalStateException("Rank cosmetic allowance");
            }
            ++n;
            object2 = this.grant((Player)instant, "test_cosmetic", "test.cosmetic", string3);
            if (this.available((Player)instant) != 0 || !object2.getContexts().contains(CONTEXT, RankCosmetics.context(string3, "abyss"))) {
                throw new IllegalStateException("Rank cosmetic selection provenance");
            }
            ++n;
            if (this.selections((Player)instant).size() != 1 || this.selections((Player)instant).getFirst().ready()) {
                throw new IllegalStateException("Initial selection change cooldown");
            }
            ++n;
            this.platform.data.set((String)object3 + ".started", (Object)instant2.minusSeconds(2592005L).toString());
            if (!this.selections((Player)instant).getFirst().ready()) {
                throw new IllegalStateException("Next monthly change unavailable");
            }
            ++n;
            this.platform.data.set((String)object3 + ".grants.test_cosmetic.window", (Object)1);
            if (this.selections((Player)instant).getFirst().ready()) {
                throw new IllegalStateException("Same-period cosmetic change allowed twice");
            }
            ++n;
            this.platform.data.set((String)object3 + ".expiry", (Object)instant3.plusSeconds(2592000L).toString());
            if (this.available((Player)instant) != 0 || this.platform.data.getInt((String)object3 + ".spent") != 1) {
                throw new IllegalStateException("Renewal duplicated cosmetic choices");
            }
            ++n;
            this.platform.data.set((String)object3 + ".allowance", (Object)3);
            this.platform.data.set((String)object3 + ".rank", (Object)"celestial");
            if (this.available((Player)instant) != 2) {
                throw new IllegalStateException("Upgrade allowance difference");
            }
            ++n;
            this.contexts.put(uUID, new Cycles(null, null));
            if (this.available((Player)instant) != 0 || this.availableCycle((Player)instant) != null) {
                throw new IllegalStateException("Removed rank retained choices");
            }
            ++n;
            this.contexts.put(uUID, new Cycles(string3, null));
            this.platform.data.set((String)object3 + ".expiry", (Object)instant2.minusSeconds(1L).toString());
            if (this.available((Player)instant) != 0) {
                throw new IllegalStateException("Expired rank retained choices");
            }
            ++n;
            this.platform.data.set((String)object3 + ".mode", (Object)"PERMANENT");
            this.contexts.put(uUID, new Cycles(null, null));
            if (this.available((Player)instant) != 2 || !string3.equals(this.availableCycle((Player)instant))) {
                throw new IllegalStateException("Permanent mode lost unused choices");
            }
            ++n;
            if (!this.recordedLinkedPermission(uUID, "test.cosmetic")) {
                throw new IllegalStateException("Rank-issued cosmetic provenance lost");
            }
            ++n;
            if (this.recordedLinkedPermission(uUID, "unrelated.purchased.cosmetic")) {
                throw new IllegalStateException("Separate purchase marked as rank reward");
            }
            ++n;
        }
        finally {
            this.platform.data.set(this.platform.root(uUID), null);
            this.contexts.remove(uUID);
            this.platform.dirty = true;
            this.platform.saveRequired();
        }
        object3 = instant2.minusSeconds(1L);
        object2 = instant2.plusSeconds(2592000L);
        if (RankCosmetics.live(((Instant)object3).toString(), instant2) || !RankCosmetics.live(((Instant)object2).toString(), instant2) || !RankCosmetics.qualifies("abyss", List.of((InheritanceNode)((InheritanceNode.Builder)InheritanceNode.builder((String)"eternal").expiry((TemporalAccessor)object2)).build()), instant2)) {
            throw new IllegalStateException("Expiry / renewed access / upgrade continuity");
        }
        return (n += 3) + this.rewardCatalog.audit();
    }

    void close() {
        for (EventSubscription<?> eventSubscription : this.subscriptions) {
            eventSubscription.close();
        }
        LuckPermsProvider.get().getContextManager().unregisterCalculator((ContextCalculator)this);
        this.contexts.clear();
    }

    record Cycles(String paid, String youtube, String paidExpiry, String youtubeExpiry) {
        Cycles(String string, String string2) {
            this(string, string2, null, null);
        }
    }

    static enum Mode {
        RANK_LINKED,
        PERMANENT;

    }

    record Selection(String cycle, int slot, String cosmetic, boolean ready, Instant next) {
    }
}

