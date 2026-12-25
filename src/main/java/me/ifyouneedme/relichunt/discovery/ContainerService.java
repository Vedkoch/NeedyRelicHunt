package me.ifyouneedme.relichunt.discovery;

import me.ifyouneedme.relichunt.RelicHuntPlugin;
import me.ifyouneedme.relichunt.model.DiscoverySource;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.player.PlayerData;
import me.ifyouneedme.relichunt.storage.ContainerRecord;
import me.ifyouneedme.relichunt.util.Messages;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Admin-placed relic containers: any block, claimed by right-clicking it. */
public final class ContainerService implements Listener {
    private final RelicHuntPlugin plugin;
    private final Map<String, ContainerRecord> containers = new HashMap<>();

    public ContainerService(RelicHuntPlugin plugin) {
        this.plugin = plugin;
    }

    public void load(List<ContainerRecord> records) {
        records.forEach(record -> containers.put(record.position(), record));
    }

    public Collection<ContainerRecord> all() {
        return containers.values();
    }

    public void add(ContainerRecord record) {
        containers.put(record.position(), record);
        plugin.storage().run(storage -> storage.saveContainer(record));
    }

    public boolean remove(Block block) {
        ContainerRecord removed = containers.remove(position(block));
        if (removed == null) {
            return false;
        }
        plugin.storage().run(storage ->
                storage.deleteContainer(removed.world(), removed.x(), removed.y(), removed.z()));
        return true;
    }

    private static String position(Block block) {
        return ContainerRecord.position(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
    }

    private boolean isContainer(Block block) {
        return !containers.isEmpty() && containers.containsKey(position(block));
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null || !isContainer(block)) {
            return;
        }
        // Respect protection plugins that already denied the interaction.
        boolean denied = event.useInteractedBlock() == org.bukkit.event.Event.Result.DENY;
        event.setCancelled(true);
        if (denied || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        PlayerData data = plugin.players().require(player);
        if (data == null || !player.hasPermission("relichunt.discover")
                || !plugin.bundle().discovery().worldAllowed(block.getWorld().getName())) {
            return;
        }
        ContainerRecord record = containers.get(position(block));
        RelicDefinition relic = plugin.bundle().relics().get(record.relic());
        if (relic == null || !relic.enabled()) {
            plugin.messages().send(player, "relic-inert");
        } else if (!data.discoveries().keySet().containsAll(relic.discovery().requires())
                || (!relic.discovery().permission().isEmpty()
                && !player.hasPermission(relic.discovery().permission()))) {
            plugin.messages().send(player, "requirement", Messages.styled("relic", relic.name()));
        } else {
            plugin.discovery().award(player, relic, DiscoverySource.CONTAINER,
                    record.claimKey(player.getUniqueId()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (isContainer(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::isContainer);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::isContainer);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (isContainer(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(this::isContainer)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(this::isContainer)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent event) {
        if (isContainer(event.getBlock())) {
            event.setCancelled(true);
        }
    }
}
