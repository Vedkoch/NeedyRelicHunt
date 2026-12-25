package me.ifyouneedme.relichunt.relic;

import me.ifyouneedme.relichunt.RelicHuntPlugin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Removes revoked and duplicated relics from player inventories. */
public final class InventoryGuard {
    private final RelicHuntPlugin plugin;

    public InventoryGuard(RelicHuntPlugin plugin) {
        this.plugin = plugin;
    }

    /** Whether an item with this verdict must be destroyed. */
    public boolean mustRemove(InstanceRegistry.Verdict verdict) {
        return switch (verdict) {
            case VALID -> false;
            case REVOKED, DUPLICATE -> true;
            case UNKNOWN, MISMATCH -> plugin.bundle().settings().removeInvalidItems();
        };
    }

    /** @param crossCheck also remove copies of relics another online player is already holding */
    public void scan(Player player, boolean crossCheck) {
        Set<UUID> seen = new HashSet<>();
        boolean removed = scan(player, player.getInventory(), seen, crossCheck);
        removed |= scan(player, player.getEnderChest(), seen, crossCheck);
        var cursor = plugin.items().identify(player.getItemOnCursor());
        if (cursor.isPresent() && mustRemove(plugin.registry()
                .checkUnique(cursor.get().instance(), cursor.get().relic(), seen))) {
            player.setItemOnCursor(null);
            removed = true;
        }
        if (removed) {
            plugin.messages().send(player, "relic-removed");
        }
    }

    private boolean scan(Player player, Inventory inventory, Set<UUID> seen, boolean crossCheck) {
        boolean removed = false;
        ItemStack[] contents = inventory.getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack item = contents[slot];
            var identity = plugin.items().identify(item);
            if (identity.isEmpty()) {
                continue;
            }
            UUID instance = identity.get().instance();
            InstanceRegistry.Verdict verdict = plugin.registry()
                    .checkUnique(instance, identity.get().relic(), seen);
            if (verdict == InstanceRegistry.Verdict.VALID && crossCheck && heldByAnother(player, instance)) {
                verdict = InstanceRegistry.Verdict.DUPLICATE;
            }
            if (mustRemove(verdict)) {
                plugin.getLogger().warning("Removed a " + verdict + " relic (" + identity.get().relic() + ", "
                        + instance + ") from " + player.getName());
                inventory.setItem(slot, null);
                removed = true;
            } else if (verdict == InstanceRegistry.Verdict.VALID && item.getAmount() > 1) {
                item.setAmount(1);
                inventory.setItem(slot, item);
            }
        }
        return removed;
    }

    public boolean heldByAnother(Player player, UUID instance) {
        return plugin.getServer().getOnlinePlayers().stream()
                .anyMatch(other -> !other.getUniqueId().equals(player.getUniqueId()) && holds(other, instance));
    }

    public boolean holds(Player player, UUID instance) {
        return contains(player.getInventory().getContents(), instance)
                || contains(player.getEnderChest().getContents(), instance)
                || contains(new ItemStack[]{player.getItemOnCursor()}, instance);
    }

    private boolean contains(ItemStack[] items, UUID instance) {
        for (ItemStack item : items) {
            var identity = plugin.items().identify(item);
            if (identity.isPresent() && identity.get().instance().equals(instance)) {
                return true;
            }
        }
        return false;
    }

    public Set<UUID> instanceIds(Player player) {
        Set<UUID> ids = new HashSet<>();
        for (Inventory inventory : new Inventory[]{player.getInventory(), player.getEnderChest()}) {
            for (ItemStack item : inventory.getContents()) {
                plugin.items().identify(item).ifPresent(identity -> ids.add(identity.instance()));
            }
        }
        return ids;
    }
}
