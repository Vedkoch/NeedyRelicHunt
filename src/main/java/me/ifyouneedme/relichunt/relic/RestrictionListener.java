package me.ifyouneedme.relichunt.relic;

import me.ifyouneedme.relichunt.RelicHuntPlugin;
import me.ifyouneedme.relichunt.gui.Menu;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.model.TradeRules;
import me.ifyouneedme.relichunt.storage.InstanceRecord;
import org.bukkit.Tag;
import org.bukkit.block.Crafter;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareInventoryResultEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.Set;

/** Keeps relics from being consumed, crafted away or moved against their trade rules. */
public final class RestrictionListener implements Listener {
    /** Inventories that can consume or transform items; no relic may enter them. */
    private static final Set<InventoryType> PROCESSING = EnumSet.of(InventoryType.WORKBENCH,
            InventoryType.CRAFTER, InventoryType.ANVIL, InventoryType.GRINDSTONE, InventoryType.SMITHING,
            InventoryType.ENCHANTING, InventoryType.FURNACE, InventoryType.BLAST_FURNACE, InventoryType.SMOKER,
            InventoryType.BREWING, InventoryType.BEACON, InventoryType.MERCHANT, InventoryType.STONECUTTER,
            InventoryType.LOOM, InventoryType.CARTOGRAPHY);

    private final RelicHuntPlugin plugin;

    public RestrictionListener(RelicHuntPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean isRelic(ItemStack item) {
        return plugin.items().identify(item).isPresent();
    }

    private TradeRules rules(ItemStack item) {
        return plugin.items().identify(item)
                .map(identity -> plugin.bundle().relics().get(identity.relic()))
                .map(RelicDefinition::trade)
                .orElse(TradeRules.OPEN);
    }

    private boolean notStorable(ItemStack item) {
        return isRelic(item) && !rules(item).allowStorage();
    }

    /** True when a bound relic belongs to somebody else. */
    private boolean foreign(ItemStack item, Player player) {
        var identity = plugin.items().identify(item);
        if (identity.isEmpty()) {
            return false;
        }
        InstanceRecord record = plugin.registry().get(identity.get().instance());
        return record != null && !TradePolicy.mayHold(rules(item), record.issuedTo(), player.getUniqueId());
    }

    private boolean revoked(ItemStack item) {
        return plugin.items().identify(item).map(identity -> plugin.registry()
                .check(identity.instance(), identity.relic()) == InstanceRegistry.Verdict.REVOKED).orElse(false);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        Inventory top = event.getView().getTopInventory();
        if (top.getHolder(false) instanceof Menu) {
            return;
        }
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        ItemStack hotbar = null;
        if (event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0) {
            hotbar = player.getInventory().getItem(event.getHotbarButton());
        } else if (event.getClick() == ClickType.SWAP_OFFHAND) {
            hotbar = player.getInventory().getItemInOffHand();
        }
        if (revoked(current)) {
            event.setCancelled(true);
            event.setCurrentItem(null);
            plugin.messages().send(player, "relic-removed");
            return;
        }
        if ((isBundle(cursor) && notStorable(current)) || (isBundle(current) && notStorable(cursor))) {
            deny(event, player, "relic-restricted");
            return;
        }
        boolean topClicked = event.getRawSlot() >= 0 && event.getRawSlot() < top.getSize();
        InventoryType type = top.getType();
        if (type == InventoryType.CRAFTING || type == InventoryType.CREATIVE) {
            return;
        }
        if (topClicked && foreign(current, player)) {
            deny(event, player, "relic-bound");
            return;
        }
        if (topClicked ? blocked(cursor, type) || blocked(hotbar, type)
                : event.isShiftClick() && blocked(current, type)) {
            deny(event, player, "relic-restricted");
        }
    }

    private boolean blocked(ItemStack item, InventoryType type) {
        if (!isRelic(item)) {
            return false;
        }
        return PROCESSING.contains(type) || (type != InventoryType.ENDER_CHEST && notStorable(item));
    }

    private void deny(InventoryClickEvent event, Player player, String message) {
        event.setCancelled(true);
        plugin.messages().send(player, message);
    }

    private static boolean isBundle(ItemStack item) {
        return item != null && Tag.ITEMS_BUNDLES.isTagged(item.getType());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (top.getHolder(false) instanceof Menu || top.getType() == InventoryType.CRAFTING) {
            return;
        }
        if (event.getRawSlots().stream().anyMatch(slot -> slot < top.getSize())
                && blocked(event.getOldCursor(), top.getType())) {
            event.setCancelled(true);
        }
    }

    /** Creative clients can clone items; re-check on the next tick. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onCreative(InventoryCreativeEvent event) {
        if (event.getWhoClicked() instanceof Player player && isRelic(event.getCursor())) {
            plugin.getServer().getScheduler().runTask(plugin, () -> plugin.guard().scan(player, true));
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player
                && !(event.getInventory().getHolder(false) instanceof Menu)) {
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                var data = plugin.players().get(player.getUniqueId());
                if (player.isOnline() && data != null && data.loaded()) {
                    plugin.guard().scan(player, false);
                    plugin.delivery().deliver(player);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        ItemStack item = event.getItemDrop().getItemStack();
        // With no free slot a cancelled drop could destroy the item, so it is allowed through.
        if (isRelic(item) && !rules(item).allowDrop() && event.getPlayer().getInventory().firstEmpty() != -1) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "relic-restricted");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        ItemStack item = event.getItem().getItemStack();
        var identity = plugin.items().identify(item);
        if (identity.isEmpty()) {
            return;
        }
        if (!(event.getEntity() instanceof Player player)) {
            event.setCancelled(true);
            return;
        }
        if (revoked(item) || plugin.guard().holds(player, identity.get().instance())) {
            event.setCancelled(true);
            event.getItem().remove();
        } else if (foreign(item, player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (isRelic(event.getEntity().getItemStack())) {
            event.getEntity().setUnlimitedLifetime(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent event) {
        if (notStorable(event.getItem().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (blocked(event.getItem(), event.getDestination().getType())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        if (event.getKeepInventory()) {
            return;
        }
        Iterator<ItemStack> drops = event.getDrops().iterator();
        while (drops.hasNext()) {
            ItemStack item = drops.next();
            TradeRules rules = rules(item);
            if (isRelic(item) && (rules.keepOnDeath() || !rules.allowDrop()) && !foreign(item, event.getPlayer())) {
                drops.remove();
                event.getItemsToKeep().add(item);
            }
        }
    }

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        if (Arrays.stream(event.getInventory().getMatrix()).anyMatch(this::isRelic)) {
            event.getInventory().setResult(null);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent event) {
        if (event.getBlock().getState(false) instanceof Crafter crafter
                && Arrays.stream(crafter.getInventory().getContents()).anyMatch(this::isRelic)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareResult(PrepareInventoryResultEvent event) {
        if (Arrays.stream(event.getInventory().getContents()).anyMatch(this::isRelic)) {
            event.setResult(null);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (isRelic(event.getItemInHand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (isRelic(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (isRelic(event.getItem())) {
            event.setCancelled(true);
        }
    }

    /** Stops relics being fed to or placed on entities. Trading with villagers stays possible. */
    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof AbstractVillager)
                && isRelic(event.getPlayer().getInventory().getItem(event.getHand()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (isRelic(event.getPlayerItem())) {
            event.setCancelled(true);
        }
    }
}
