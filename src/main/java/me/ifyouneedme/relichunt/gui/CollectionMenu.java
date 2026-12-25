package me.ifyouneedme.relichunt.gui;

import me.ifyouneedme.relichunt.RelicHuntPlugin;
import me.ifyouneedme.relichunt.config.ConfigBundle;
import me.ifyouneedme.relichunt.config.GuiSettings;
import me.ifyouneedme.relichunt.model.AbilityDefinition;
import me.ifyouneedme.relichunt.model.Rarity;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.player.CollectionProgress;
import me.ifyouneedme.relichunt.player.PlayerData;
import me.ifyouneedme.relichunt.storage.DiscoveryRecord;
import me.ifyouneedme.relichunt.storage.LeaderboardEntry;
import me.ifyouneedme.relichunt.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class CollectionMenu {
    private static final int PAGE = 45;

    private final RelicHuntPlugin plugin;

    public CollectionMenu(RelicHuntPlugin plugin) {
        this.plugin = plugin;
    }

    /** @param filter a rarity id, or null for all */
    public void open(Player player, int page, String filter) {
        PlayerData data = plugin.players().require(player);
        if (data == null) {
            return;
        }
        ConfigBundle bundle = plugin.bundle();
        GuiSettings gui = bundle.gui();
        boolean secretRarity = gui.undiscoveredMode() == GuiSettings.UndiscoveredMode.UNIDENTIFIED;

        Comparator<RelicDefinition> byRarity = Comparator
                .<RelicDefinition>comparingInt(r -> bundle.rarities().get(r.rarity()).order())
                .thenComparing(RelicDefinition::id);
        // Unidentified relics are kept apart and unordered so their position reveals nothing.
        Comparator<RelicDefinition> order = secretRarity
                ? Comparator.<RelicDefinition>comparingInt(r -> data.discoveries().containsKey(r.id()) ? 0 : 1)
                .thenComparing((a, b) -> data.discoveries().containsKey(a.id())
                        ? byRarity.compare(a, b)
                        : Integer.compare(a.id().hashCode(), b.id().hashCode()))
                : byRarity;
        List<RelicDefinition> shown = bundle.relics().values().stream()
                .filter(RelicDefinition::enabled)
                .filter(r -> gui.undiscoveredMode() != GuiSettings.UndiscoveredMode.HIDDEN
                        || data.discoveries().containsKey(r.id()))
                .filter(r -> filter == null || (r.rarity().equals(filter)
                        && (!secretRarity || data.discoveries().containsKey(r.id()))))
                .sorted(order)
                .toList();
        int pages = Math.max(1, (shown.size() + PAGE - 1) / PAGE);
        int current = Math.max(0, Math.min(page, pages - 1));

        Menu menu = new Menu(Text.mm(gui.collectionTitle()));
        for (int i = 0; i < PAGE && current * PAGE + i < shown.size(); i++) {
            RelicDefinition relic = shown.get(current * PAGE + i);
            DiscoveryRecord record = data.discoveries().get(relic.id());
            menu.set(i, record == null ? silhouette(relic) : discovered(relic, record));
        }
        for (int slot = PAGE; slot < 54; slot++) {
            menu.set(slot, Menu.icon(gui.filler(), Component.empty(), List.of()));
        }
        if (current > 0) {
            menu.set(45, button(gui.previous(), "<yellow>Previous page"),
                    click -> open(player, current - 1, filter));
        }
        if (current < pages - 1) {
            menu.set(53, button(gui.next(), "<yellow>Next page"), click -> open(player, current + 1, filter));
        }
        List<String> rarities = bundle.rarities().values().stream()
                .sorted(Comparator.comparingInt(Rarity::order)).map(Rarity::id).toList();
        int index = filter == null ? -1 : rarities.indexOf(filter);
        String next = index + 1 < rarities.size() ? rarities.get(index + 1) : null;
        String label = filter == null || !bundle.rarities().containsKey(filter)
                ? "<white>All" : bundle.rarities().get(filter).name();
        menu.set(47, Menu.icon(gui.filter(), Text.mm("<yellow>Filter: " + label),
                List.of(Text.mm("<gray>Click to change"))), click -> open(player, 0, next));

        CollectionProgress progress = CollectionProgress.of(bundle.relics(), bundle.rarities(), data.discoveries());
        int filled = (int) (progress.percent() / 5);
        List<Component> lore = new ArrayList<>();
        lore.add(Text.mm("<green>" + "|".repeat(filled) + "<dark_gray>" + "|".repeat(20 - filled)));
        lore.add(Text.mm("<gray>Discovered: <white>" + progress.discovered() + "/" + progress.available()));
        lore.add(Text.mm("<gray>Completion: <white>" + progress.percent() + "%"));
        lore.add(Text.mm("<gray>Total finds: <white>" + progress.totalDiscoveries()));
        if (progress.rarest() != null) {
            lore.add(Text.mm("<gray>Rarest: ").append(Text.mm(progress.rarest().name())));
        }
        menu.set(49, Menu.icon(gui.progress(),
                Text.mm("<gold>Progress - page " + (current + 1) + "/" + pages), lore));
        menu.set(51, button(gui.leaderboard(), "<gold>Leaderboard"), click -> leaderboard(player));
        player.openInventory(menu.getInventory());
    }

    public void leaderboard(Player player) {
        ConfigBundle bundle = plugin.bundle();
        List<String> ids = bundle.relics().values().stream()
                .filter(RelicDefinition::enabled).map(RelicDefinition::id).toList();
        int limit = bundle.settings().leaderboardSize();
        var id = player.getUniqueId();
        plugin.whenDone(plugin.storage().query(storage -> storage.leaderboard(ids, limit)), entries -> {
            Player online = plugin.getServer().getPlayer(id);
            if (online != null) {
                showLeaderboard(online, entries);
            }
        }, () -> plugin.messages().send(player, "database-error"));
    }

    private void showLeaderboard(Player player, List<LeaderboardEntry> entries) {
        GuiSettings gui = plugin.bundle().gui();
        Menu menu = new Menu(Text.mm("<dark_gray>Discovery Leaderboard"));
        for (int i = 0; i < entries.size() && i < PAGE; i++) {
            LeaderboardEntry entry = entries.get(i);
            ItemStack head = Menu.icon("PLAYER_HEAD",
                    Component.text("#" + (i + 1) + " " + entry.name()),
                    List.of(Text.mm("<gray>Unique relics: <white>" + entry.unique()),
                            Text.mm("<gray>Total finds: <white>" + entry.total())));
            head.editMeta(SkullMeta.class,
                    meta -> meta.setOwningPlayer(Bukkit.getOfflinePlayer(entry.player())));
            menu.set(i, head);
        }
        menu.set(49, button(gui.previous(), "<yellow>Back to collection"), click -> open(player, 0, null));
        player.openInventory(menu.getInventory());
    }

    private ItemStack discovered(RelicDefinition relic, DiscoveryRecord record) {
        ConfigBundle bundle = plugin.bundle();
        ItemStack item = plugin.items().display(relic);
        item.editMeta(meta -> {
            List<Component> lore = new ArrayList<>();
            List<Component> base = meta.lore();
            if (base != null) {
                lore.addAll(base);
            }
            AbilityDefinition ability = bundle.abilities().get(relic.ability());
            if (ability != null && !ability.permission().isEmpty()) {
                lore.add(Text.mm("<dark_gray>Ability requires a permission"));
            }
            lore.add(Component.empty());
            lore.add(Text.mm("<gray>First found: <white>" + Text.date(record.firstDiscovered())));
            lore.add(Text.mm("<gray>Times found: <white>" + record.times()));
            meta.lore(lore);
        });
        return item;
    }

    private ItemStack silhouette(RelicDefinition relic) {
        ConfigBundle bundle = plugin.bundle();
        GuiSettings gui = bundle.gui();
        Component name = gui.undiscoveredMode() == GuiSettings.UndiscoveredMode.NAMED
                ? Text.mm(relic.name()) : Text.mm(gui.silhouetteName());
        List<Component> lore = new ArrayList<>();
        if (gui.undiscoveredMode() != GuiSettings.UndiscoveredMode.UNIDENTIFIED) {
            lore.add(Text.mm(bundle.rarities().get(relic.rarity()).name()));
        }
        gui.silhouetteLore().forEach(line -> lore.add(Text.mm(line)));
        return Menu.icon(gui.silhouetteMaterial(), name, lore);
    }

    private static ItemStack button(String material, String name) {
        return Menu.icon(material, Text.mm(name), List.of());
    }
}
