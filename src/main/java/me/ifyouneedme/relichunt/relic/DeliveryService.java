package me.ifyouneedme.relichunt.relic;

import me.ifyouneedme.relichunt.RelicHuntPlugin;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.player.PlayerData;
import me.ifyouneedme.relichunt.storage.InstanceRecord;
import me.ifyouneedme.relichunt.util.Messages;
import org.bukkit.entity.Player;

import java.util.List;

/** Hands issued relics to their owner. Anything undeliverable stays pending in the database. */
public final class DeliveryService {
    private final RelicHuntPlugin plugin;

    public DeliveryService(RelicHuntPlugin plugin) {
        this.plugin = plugin;
    }

    public void deliver(Player player) {
        PlayerData data = plugin.players().get(player.getUniqueId());
        if (data == null || !data.loaded() || !player.isOnline() || player.isDead()) {
            return;
        }
        for (InstanceRecord pending : List.copyOf(data.pending().values())) {
            InstanceRecord current = plugin.registry().get(pending.id());
            if (current == null || current.revoked()) {
                data.pending().remove(pending.id());
                continue;
            }
            RelicDefinition relic = plugin.bundle().relics().get(current.relic());
            if (relic == null) {
                continue;
            }
            if (!plugin.guard().holds(player, current.id())) {
                if (player.getInventory().firstEmpty() == -1) {
                    plugin.messages().send(player, "pending");
                    return;
                }
                player.getInventory().addItem(plugin.items().create(relic, current.id()));
                plugin.messages().send(player, "delivered", Messages.styled("relic", relic.name()));
            }
            data.pending().remove(current.id());
            plugin.registry().put(current.asDelivered());
            player.saveData();
            plugin.storage().run(storage -> storage.markDelivered(current.id()));
        }
    }
}
