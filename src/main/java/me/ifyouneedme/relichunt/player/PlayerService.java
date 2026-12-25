package me.ifyouneedme.relichunt.player;

import me.ifyouneedme.relichunt.RelicHuntPlugin;
import me.ifyouneedme.relichunt.storage.DiscoveryRecord;
import me.ifyouneedme.relichunt.storage.InstanceRecord;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Loads and drops per-player state, and plays the effect for a newly held relic. */
public final class PlayerService implements Listener {
    private record Loaded(Map<String, DiscoveryRecord> found, List<InstanceRecord> pending,
                          List<InstanceRecord> carried, Map<String, Long> cooldowns) {
    }

    private final RelicHuntPlugin plugin;
    private final Map<UUID, PlayerData> online = new HashMap<>();
    private final Map<UUID, Long> heldEffects = new HashMap<>();

    public PlayerService(RelicHuntPlugin plugin) {
        this.plugin = plugin;
    }

    public PlayerData get(UUID player) {
        return online.get(player);
    }

    /** @return loaded data, or null after telling the player to wait (and starting a load) */
    public PlayerData require(Player player) {
        PlayerData data = online.get(player.getUniqueId());
        if (data != null && data.loaded()) {
            return data;
        }
        if (data == null) {
            load(player);
        }
        plugin.messages().send(player, "loading");
        return null;
    }

    public void load(Player player) {
        UUID id = player.getUniqueId();
        String name = player.getName();
        PlayerData data = new PlayerData();
        online.put(id, data);
        Set<UUID> carried = plugin.guard().instanceIds(player);
        plugin.whenDone(plugin.storage().query(storage -> {
            storage.upsertPlayer(id, name);
            return new Loaded(storage.discoveries(id), storage.pendingInstances(id),
                    storage.findInstances(carried), storage.loadCooldowns(System.currentTimeMillis()));
        }), loaded -> {
            // A different object means the player left (or rejoined) while we were loading.
            if (online.get(id) != data || !player.isOnline()) {
                return;
            }
            plugin.registry().putAll(loaded.carried());
            plugin.registry().putAll(loaded.pending());
            plugin.cooldowns().restore(loaded.cooldowns());
            data.load(loaded.found(), loaded.pending());
            plugin.guard().scan(player, true);
            plugin.delivery().deliver(player);
        }, () -> {
            if (online.remove(id, data) && player.isOnline()) {
                plugin.messages().send(player, "database-error");
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        load(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        plugin.abilities().end(event.getPlayer());
        plugin.discovery().forgetSession(id);
        online.remove(id);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        var identity = plugin.items().identify(player.getInventory().getItem(event.getNewSlot()));
        if (identity.isEmpty()) {
            return;
        }
        var relic = plugin.bundle().relics().get(identity.get().relic());
        long now = System.currentTimeMillis();
        long wait = plugin.bundle().settings().heldEffectCooldownSeconds() * 1000L;
        if (relic == null || now - heldEffects.getOrDefault(player.getUniqueId(), 0L) < wait) {
            return;
        }
        heldEffects.put(player.getUniqueId(), now);
        me.ifyouneedme.relichunt.util.Effects.particles(player, relic.particles(),
                plugin.bundle().settings().maxParticles());
        me.ifyouneedme.relichunt.util.Effects.sound(player, relic.sound());
    }
}
