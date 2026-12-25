package me.ifyouneedme.relichunt.command;

import me.ifyouneedme.relichunt.RelicHuntPlugin;
import me.ifyouneedme.relichunt.config.RelicEditor;
import me.ifyouneedme.relichunt.model.DiscoverySource;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.player.PlayerData;
import me.ifyouneedme.relichunt.storage.IssueRequest;
import me.ifyouneedme.relichunt.storage.IssueResult;
import me.ifyouneedme.relichunt.util.Messages;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Administrative actions shared by commands and the editor. */
public final class AdminService {
    private final RelicHuntPlugin plugin;

    public AdminService(RelicHuntPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean edit(CommandSender sender, String file, Consumer<YamlConfiguration> change, boolean report) {
        try {
            plugin.configs().edit(file, change);
        } catch (IllegalArgumentException e) {
            plugin.messages().send(sender, "edit-failed", Messages.text("error", e.getMessage()));
            return false;
        }
        plugin.discovery().forgetAllSessions();
        if (report) {
            plugin.messages().send(sender, "saved");
        }
        return true;
    }

    public boolean editRelics(CommandSender sender, Consumer<YamlConfiguration> change) {
        return edit(sender, "relics.yml", change, true);
    }

    public void create(CommandSender sender, String id) {
        String rarity = plugin.bundle().rarities().keySet().iterator().next();
        if (edit(sender, "relics.yml", document -> RelicEditor.create(document, id, rarity), false)) {
            plugin.messages().send(sender, "created", Messages.text("relic", id));
        }
    }

    public boolean delete(CommandSender sender, String id) {
        if (!edit(sender, "relics.yml", document -> RelicEditor.delete(document, id), false)) {
            return false;
        }
        plugin.messages().send(sender, "deleted", Messages.text("relic", id));
        return true;
    }

    /** @param force ignore the ownership limits */
    public void give(CommandSender sender, Player target, String relicId, boolean force) {
        RelicDefinition relic = plugin.bundle().relics().get(relicId);
        if (relic == null) {
            plugin.messages().send(sender, "unknown-relic", Messages.text("relic", relicId));
            return;
        }
        PlayerData data = plugin.players().get(target.getUniqueId());
        if (data == null || !data.loaded()) {
            plugin.messages().send(sender, "loading");
            return;
        }
        UUID id = target.getUniqueId();
        String targetName = target.getName();
        boolean record = plugin.bundle().settings().giveCountsAsDiscovery();
        IssueRequest request = new IssueRequest(id, relic.id(), force ? 0 : relic.maxPerPlayer(),
                force ? 0 : relic.maxGlobal(), null, DiscoverySource.ADMIN.name(), record);
        long now = System.currentTimeMillis();
        plugin.whenDone(plugin.storage().query(storage -> storage.issue(request, now)), result -> {
            plugin.discovery().finish(id, relic, DiscoverySource.ADMIN, result, now, record);
            var name = Messages.styled("relic", relic.name());
            if (result.status() == IssueResult.Status.ISSUED) {
                plugin.messages().send(sender, "given", name, Messages.text("player", targetName));
            } else if (!sender.equals(target)) {
                plugin.messages().send(sender, result.status() == IssueResult.Status.LIMIT_GLOBAL
                        ? "limit-global" : "limit-player", name);
            }
        }, () -> plugin.messages().send(sender, "database-error"));
    }

    /** Revokes relics issued to a player, wherever the items are now. */
    public void remove(CommandSender sender, String playerName, String relic) {
        withPlayer(sender, playerName, id -> plugin.whenDone(
                plugin.storage().query(storage -> storage.revoke(id, relic)), revoked -> {
                    applyRevocation(id, revoked);
                    plugin.messages().send(sender, "removed", Messages.text("count", revoked.size()),
                            Messages.text("player", playerName));
                }, () -> plugin.messages().send(sender, "database-error")));
    }

    public void reset(CommandSender sender, String playerName) {
        withPlayer(sender, playerName, id -> plugin.whenDone(
                plugin.storage().query(storage -> storage.reset(id)), revoked -> {
                    PlayerData data = plugin.players().get(id);
                    if (data != null) {
                        data.clear();
                    }
                    plugin.discovery().forgetSession(id);
                    applyRevocation(id, revoked);
                    plugin.messages().send(sender, "reset-done", Messages.text("count", revoked.size()),
                            Messages.text("player", playerName));
                }, () -> plugin.messages().send(sender, "database-error")));
    }

    private void applyRevocation(UUID owner, List<UUID> revoked) {
        plugin.registry().revoke(revoked);
        PlayerData data = plugin.players().get(owner);
        if (data != null) {
            revoked.forEach(data.pending()::remove);
        }
        plugin.menus().closeAll();
        for (Player online : plugin.getServer().getOnlinePlayers()) {
            plugin.guard().scan(online, false);
        }
    }

    /** Resolves an online player, or one who has joined before, then continues on the server thread. */
    public void withPlayer(CommandSender sender, String name, Consumer<UUID> action) {
        Player online = plugin.getServer().getPlayerExact(name);
        if (online != null) {
            action.accept(online.getUniqueId());
            return;
        }
        plugin.whenDone(plugin.storage().query(storage -> storage.findPlayer(name)), found -> {
            if (found.isPresent()) {
                action.accept(found.get());
            } else {
                plugin.messages().send(sender, "unknown-player", Messages.text("player", name));
            }
        }, () -> plugin.messages().send(sender, "database-error"));
    }
}
