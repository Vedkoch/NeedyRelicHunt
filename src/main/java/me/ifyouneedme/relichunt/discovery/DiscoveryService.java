package me.ifyouneedme.relichunt.discovery;

import me.ifyouneedme.relichunt.RelicHuntPlugin;
import me.ifyouneedme.relichunt.ability.CooldownManager;
import me.ifyouneedme.relichunt.config.ConfigBundle;
import me.ifyouneedme.relichunt.config.DiscoverySettings;
import me.ifyouneedme.relichunt.config.Point;
import me.ifyouneedme.relichunt.config.Zone;
import me.ifyouneedme.relichunt.model.DiscoverySource;
import me.ifyouneedme.relichunt.model.Rarity;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.player.PlayerData;
import me.ifyouneedme.relichunt.storage.IssueRequest;
import me.ifyouneedme.relichunt.storage.IssueResult;
import me.ifyouneedme.relichunt.util.Effects;
import me.ifyouneedme.relichunt.util.Messages;
import me.ifyouneedme.relichunt.util.Text;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.world.LootGenerateEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/** Event-driven discovery: nothing here runs on a timer. */
public final class DiscoveryService implements Listener {
    private record LastRoll(long time, String world, int x, int z) {
    }

    private final RelicHuntPlugin plugin;
    private final StructureCache structures = new StructureCache();
    /** Players with a discovery currently being written. */
    private final Set<UUID> busy = new HashSet<>();
    /** One-time claims already attempted this session, to avoid repeating database writes. */
    private final Map<UUID, Set<String>> attempted = new HashMap<>();
    // Deliberately kept across relogs so reconnecting does not grant extra rolls.
    private final Map<UUID, LastRoll> lastRoll = new HashMap<>();
    private final Map<String, Long> lastZoneRoll = new HashMap<>();

    public DiscoveryService(RelicHuntPlugin plugin) {
        this.plugin = plugin;
    }

    public void forgetSession(UUID player) {
        attempted.remove(player);
    }

    public void forgetAllSessions() {
        attempted.clear();
    }

    private boolean permitted(Player player) {
        DiscoverySettings settings = plugin.bundle().discovery();
        return player.hasPermission("relichunt.discover")
                && settings.worldAllowed(player.getWorld().getName())
                && settings.gameModes().contains(player.getGameMode().name())
                && !(settings.ignoreFlying() && (player.isFlying() || player.isGliding()));
    }

    private DiscoveryContext context(Player player, Location at, PlayerData data) {
        Block block = at.getBlock();
        boolean needStructures = plugin.bundle().relics().values().stream()
                .anyMatch(r -> !r.discovery().structures().isEmpty()
                        || r.discovery().sources().contains(DiscoverySource.STRUCTURE));
        return new DiscoveryContext(at.getWorld().getName(), at.getBlockY(),
                block.getBiome().getKey().toString(), needStructures ? structures.at(at) : Set.of(),
                at.getWorld().getTime(), player::hasPermission, data.discoveries().keySet());
    }

    private Predicate<RelicDefinition> available(UUID player) {
        return relic -> (relic.maxGlobal() == 0 || plugin.registry().activeCount(relic.id()) < relic.maxGlobal())
                && (relic.maxPerPlayer() == 0
                || plugin.registry().activeCount(relic.id(), player) < relic.maxPerPlayer());
    }

    private static List<DiscoverySource> sourcesAt(Location at, DiscoveryContext context) {
        List<DiscoverySource> sources = new ArrayList<>();
        if (!context.structures().isEmpty()) {
            sources.add(DiscoverySource.STRUCTURE);
        }
        Block block = at.getBlock();
        if (block.getLightFromSky() == 0 && at.getBlockY() < at.getWorld().getSeaLevel()) {
            sources.add(DiscoverySource.CAVE);
        }
        sources.add(DiscoverySource.EXPLORATION);
        return sources;
    }

    private boolean roll(Player player, Location at, List<DiscoverySource> requested, PlayerData data,
                         double multiplier) {
        ConfigBundle bundle = plugin.bundle();
        DiscoveryContext context = context(player, at, data);
        for (DiscoverySource source : requested == null ? sourcesAt(at, context) : requested) {
            DiscoverySettings.Source settings = bundle.discovery().source(source);
            if (!settings.enabled()) {
                continue;
            }
            var eligible = DiscoveryEngine.eligible(bundle.relics().values(), source, context,
                    available(player.getUniqueId()));
            var pick = DiscoveryEngine.roll(eligible, bundle.rarities(),
                    Math.min(1, settings.chance() * multiplier), ThreadLocalRandom.current());
            if (pick.isPresent()) {
                return award(player, pick.get(), source, null);
            }
        }
        return false;
    }

    /** The /relichunt discover command. */
    public void search(Player player) {
        PlayerData data = plugin.players().require(player);
        if (data == null) {
            return;
        }
        DiscoverySettings settings = plugin.bundle().discovery();
        if (!settings.searchEnabled()) {
            plugin.messages().send(player, "search-disabled");
            return;
        }
        if (!permitted(player)) {
            plugin.messages().send(player, "search-restricted");
            return;
        }
        long now = System.currentTimeMillis();
        List<String> key = List.of(CooldownManager.searchKey(player.getUniqueId()));
        Map<String, Long> started = plugin.cooldowns()
                .tryAcquire(key, settings.searchCooldownSeconds() * 1000L, now);
        if (started.isEmpty()) {
            plugin.messages().send(player, "search-cooldown",
                    Messages.text("time", Text.duration(plugin.cooldowns().remaining(key, now))));
            return;
        }
        plugin.storage().run(storage -> storage.saveCooldowns(started));
        if (!roll(player, player.getLocation(), null, data, settings.searchMultiplier())) {
            plugin.messages().send(player, "search-nothing");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) {
            return;
        }
        Player player = event.getPlayer();
        PlayerData data = plugin.players().get(player.getUniqueId());
        if (data == null || !data.loaded() || !permitted(player)) {
            return;
        }
        Location to = event.getTo();
        checkPoints(player, to);
        checkZones(player, to, data);
        checkExploration(player, to, data);
    }

    private void checkPoints(Player player, Location to) {
        for (Point point : plugin.bundle().discovery().points().values()) {
            if (point.contains(to.getWorld().getName(), to.getBlockX(), to.getBlockY(), to.getBlockZ())) {
                RelicDefinition relic = plugin.bundle().relics().get(point.relic());
                String claim = point.claimKey(player.getUniqueId());
                if (relic != null && relic.enabled() && !wasAttempted(player, claim)
                        && available(player.getUniqueId()).test(relic)) {
                    award(player, relic, DiscoverySource.COORDINATE, claim);
                }
            }
        }
    }

    private void checkZones(Player player, Location to, PlayerData data) {
        ConfigBundle bundle = plugin.bundle();
        long now = System.currentTimeMillis();
        for (Zone zone : bundle.discovery().zones().values()) {
            if (!zone.contains(to.getWorld().getName(), to.getBlockX(), to.getBlockY(), to.getBlockZ())) {
                continue;
            }
            String claim = zone.oncePerPlayer() ? "zone:" + zone.id() + ":" + player.getUniqueId() : null;
            String stamp = player.getUniqueId() + ":" + zone.id();
            if ((claim != null && wasAttempted(player, claim))
                    || now - lastZoneRoll.getOrDefault(stamp, 0L) < zone.intervalSeconds() * 1000L) {
                continue;
            }
            lastZoneRoll.put(stamp, now);
            DiscoveryContext context = context(player, to, data);
            Predicate<RelicDefinition> available = available(player.getUniqueId());
            List<RelicDefinition> eligible = zone.relics().isEmpty()
                    ? DiscoveryEngine.eligible(bundle.relics().values(), DiscoverySource.ZONE, context, available)
                    : bundle.relics().values().stream()
                    .filter(r -> zone.relics().contains(r.id()) && r.enabled())
                    .filter(r -> DiscoveryEngine.matches(r, context))
                    .filter(available)
                    .toList();
            DiscoveryEngine.roll(eligible, bundle.rarities(), zone.chance(), ThreadLocalRandom.current())
                    .ifPresent(relic -> award(player, relic, DiscoverySource.ZONE, claim));
        }
    }

    private void checkExploration(Player player, Location to, PlayerData data) {
        DiscoverySettings settings = plugin.bundle().discovery();
        long now = System.currentTimeMillis();
        LastRoll last = lastRoll.get(player.getUniqueId());
        if (last != null) {
            if (now - last.time() < settings.intervalSeconds() * 1000L) {
                return;
            }
            long dx = to.getBlockX() - last.x();
            long dz = to.getBlockZ() - last.z();
            long min = settings.minDistance();
            if (last.world().equals(to.getWorld().getName()) && dx * dx + dz * dz < min * min) {
                return;
            }
        }
        lastRoll.put(player.getUniqueId(),
                new LastRoll(now, to.getWorld().getName(), to.getBlockX(), to.getBlockZ()));
        // The first sample only sets the starting position.
        if (last != null) {
            roll(player, to, null, data, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLoot(LootGenerateEvent event) {
        if (event.isPlugin() || !(event.getEntity() instanceof Player player)) {
            return;
        }
        String table = event.getLootTable().getKey().toString();
        PlayerData data = plugin.players().get(player.getUniqueId());
        if (data != null && data.loaded() && permitted(player)
                && plugin.bundle().discovery().treasureLootTables().contains(table)) {
            Location at = event.getLootContext().getLocation();
            roll(player, at, List.of(DiscoverySource.TREASURE), data, 1);
        }
    }

    private boolean wasAttempted(Player player, String claim) {
        return attempted.getOrDefault(player.getUniqueId(), Set.of()).contains(claim);
    }

    /**
     * Issues a relic to a player. Limits and one-time claims are decided by the database.
     *
     * @return whether a request was submitted
     */
    public boolean award(Player player, RelicDefinition relic, DiscoverySource source, String claimKey) {
        UUID id = player.getUniqueId();
        PlayerData data = plugin.players().get(id);
        if (data == null || !data.loaded() || !busy.add(id)) {
            return false;
        }
        if (claimKey != null) {
            attempted.computeIfAbsent(id, key -> new HashSet<>()).add(claimKey);
        }
        long now = System.currentTimeMillis();
        IssueRequest request = new IssueRequest(id, relic.id(), relic.maxPerPlayer(), relic.maxGlobal(),
                claimKey, source.name(), true);
        plugin.whenDone(plugin.storage().query(storage -> storage.issue(request, now)), result -> {
            busy.remove(id);
            finish(id, relic, source, result, now, true);
        }, () -> {
            busy.remove(id);
            if (claimKey != null) {
                attempted.getOrDefault(id, new HashSet<>()).remove(claimKey);
            }
            Player online = plugin.getServer().getPlayer(id);
            if (online != null) {
                plugin.messages().send(online, "database-error");
            }
        });
        return true;
    }

    /** Applies a database result to the caches and tells the player. Server thread only. */
    public void finish(UUID id, RelicDefinition relic, DiscoverySource source, IssueResult result, long when,
                       boolean recorded) {
        Player player = plugin.getServer().getPlayer(id);
        var name = Messages.styled("relic", relic.name());
        if (result.status() != IssueResult.Status.ISSUED) {
            boolean quiet = source == DiscoverySource.COORDINATE || source == DiscoverySource.ZONE;
            if (player != null) {
                switch (result.status()) {
                    case ALREADY_CLAIMED -> {
                        if (!quiet) {
                            plugin.messages().send(player, "already-claimed");
                        }
                    }
                    case LIMIT_PLAYER -> plugin.messages().send(player, "limit-player", name);
                    case LIMIT_GLOBAL -> plugin.messages().send(player, "limit-global", name);
                    case ISSUED -> {
                    }
                }
            }
            return;
        }
        plugin.registry().put(result.instance());
        PlayerData data = plugin.players().get(id);
        if (data != null && data.loaded()) {
            if (recorded) {
                data.recordDiscovery(relic.id(), when);
            }
            data.pending().put(result.instance().id(), result.instance());
        }
        if (player == null) {
            return;
        }
        if (source != DiscoverySource.ADMIN) {
            celebrate(player, relic, result.firstDiscovery());
        }
        plugin.delivery().deliver(player);
    }

    private void celebrate(Player player, RelicDefinition relic, boolean first) {
        ConfigBundle bundle = plugin.bundle();
        Rarity rarity = bundle.rarities().get(relic.rarity());
        var name = Messages.styled("relic", relic.name());
        var rank = Messages.styled("rarity", rarity == null ? relic.rarity() : rarity.name());
        plugin.messages().send(player, first ? "discovered" : "discovered-again", name, rank);
        player.showTitle(Title.title(plugin.messages().render("title", name, rank),
                plugin.messages().render("subtitle", name, rank)));
        int cap = bundle.settings().maxParticles();
        Effects.particles(player, relic.particles(), cap);
        Effects.sound(player, relic.sound());
        if (rarity != null) {
            Effects.sound(player, rarity.sound());
            if (bundle.settings().announcements() && rarity.announce()
                    && (first || !bundle.settings().announceFirstOnly())) {
                plugin.getServer().broadcast(plugin.messages().render("announcement",
                        Messages.text("player", player.getName()), name, rank));
            }
        }
    }
}
