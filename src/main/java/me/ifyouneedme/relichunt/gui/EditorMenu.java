package me.ifyouneedme.relichunt.gui;

import me.ifyouneedme.relichunt.RelicHuntPlugin;
import me.ifyouneedme.relichunt.config.ConfigBundle;
import me.ifyouneedme.relichunt.config.RelicEditor;
import me.ifyouneedme.relichunt.model.DiscoverySource;
import me.ifyouneedme.relichunt.model.Rarity;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** In-game relic editor. Text values are edited with /relichunt editor <id> set. */
public final class EditorMenu {
    private static final int PAGE = 45;
    private static final String PERMISSION = "relichunt.admin.editor";

    private final RelicHuntPlugin plugin;

    public EditorMenu(RelicHuntPlugin plugin) {
        this.plugin = plugin;
    }

    public void list(Player player, int page) {
        if (!player.hasPermission(PERMISSION)) {
            return;
        }
        List<RelicDefinition> relics = List.copyOf(plugin.bundle().relics().values());
        int pages = Math.max(1, (relics.size() + PAGE - 1) / PAGE);
        int current = Math.max(0, Math.min(page, pages - 1));
        Menu menu = new Menu(Text.mm(plugin.bundle().gui().editorTitle()));
        for (int i = 0; i < PAGE && current * PAGE + i < relics.size(); i++) {
            RelicDefinition relic = relics.get(current * PAGE + i);
            ItemStack item = plugin.items().display(relic);
            item.editMeta(meta -> meta.lore(List.of(Text.mm("<gray>id: <white>" + relic.id()),
                    Text.mm(relic.enabled() ? "<green>enabled" : "<red>disabled"),
                    Text.mm("<yellow>Click to edit"))));
            menu.set(i, item, click -> detail(player, relic.id()));
        }
        if (current > 0) {
            menu.set(45, icon("ARROW", "<yellow>Previous page"), click -> list(player, current - 1));
        }
        if (current < pages - 1) {
            menu.set(53, icon("ARROW", "<yellow>Next page"), click -> list(player, current + 1));
        }
        player.openInventory(menu.getInventory());
    }

    public void detail(Player player, String id) {
        if (!player.hasPermission(PERMISSION)) {
            return;
        }
        ConfigBundle bundle = plugin.bundle();
        RelicDefinition relic = bundle.relics().get(id);
        if (relic == null) {
            plugin.messages().send(player, "unknown-relic",
                    me.ifyouneedme.relichunt.util.Messages.text("relic", id));
            return;
        }
        Menu menu = new Menu(Text.mm("<dark_gray>Editing " + id));
        menu.set(4, plugin.items().display(relic));
        menu.set(8, icon("WRITABLE_BOOK", "<gold>Text properties",
                "<gray>/rh editor " + id + " set <property> <value>",
                "<gray>name, lore (split with |), weight,",
                "<gray>discovery.worlds, discovery.biomes, ..."));

        toggle(menu, player, id, 10, "enabled", relic.enabled());
        List<String> rarities = bundle.rarities().values().stream()
                .sorted(Comparator.comparingInt(Rarity::order)).map(Rarity::id).toList();
        String nextRarity = rarities.get((rarities.indexOf(relic.rarity()) + 1) % rarities.size());
        menu.set(11, icon("DIAMOND", "<yellow>Rarity: " + relic.rarity(), "<gray>Click for " + nextRarity),
                click -> change(player, id, "rarity", nextRarity));
        menu.set(12, icon(relic.material(), "<yellow>Material: " + relic.material(),
                "<gray>Click while holding the new material"), click -> {
            ItemStack held = player.getInventory().getItemInMainHand();
            if (!held.isEmpty()) {
                change(player, id, "material", held.getType().name());
            }
        });
        List<String> abilities = new ArrayList<>();
        abilities.add("");
        abilities.addAll(bundle.abilities().keySet());
        String nextAbility = abilities.get((abilities.indexOf(relic.ability()) + 1) % abilities.size());
        menu.set(13, icon("BLAZE_POWDER",
                        "<yellow>Ability: " + (relic.ability().isEmpty() ? "none" : relic.ability()),
                        "<gray>Click for " + (nextAbility.isEmpty() ? "none" : nextAbility)),
                click -> change(player, id, "ability", nextAbility));
        toggle(menu, player, id, 14, "visual.glow", relic.glow());

        toggle(menu, player, id, 19, "trade.allow-drop", relic.trade().allowDrop());
        toggle(menu, player, id, 20, "trade.allow-storage", relic.trade().allowStorage());
        toggle(menu, player, id, 21, "trade.bound", relic.trade().bound());
        toggle(menu, player, id, 22, "trade.keep-on-death", relic.trade().keepOnDeath());

        number(menu, player, id, 28, "max-per-player", relic.maxPerPlayer());
        number(menu, player, id, 29, "max-global", relic.maxGlobal());

        int slot = 37;
        for (DiscoverySource source : List.of(DiscoverySource.EXPLORATION, DiscoverySource.STRUCTURE,
                DiscoverySource.TREASURE, DiscoverySource.CAVE, DiscoverySource.ZONE)) {
            boolean on = relic.discovery().sources().contains(source);
            List<DiscoverySource> updated = new ArrayList<>(relic.discovery().sources());
            if (on) {
                updated.remove(source);
            } else {
                updated.add(source);
            }
            String value = updated.stream().map(Enum::name).collect(Collectors.joining(","));
            menu.set(slot++, icon(on ? "LIME_DYE" : "GRAY_DYE",
                            (on ? "<green>" : "<gray>") + "Source " + source.name()),
                    click -> change(player, id, "discovery.sources", value));
        }

        menu.set(45, icon("ARROW", "<yellow>Back"), click -> list(player, 0));
        menu.set(49, icon("CHEST", "<green>Give one to yourself"), click -> {
            if (player.hasPermission("relichunt.admin.give")) {
                plugin.admin().give(player, player, id, false);
            } else {
                plugin.messages().send(player, "no-permission");
            }
        });
        menu.set(53, icon("BARRIER", "<red>Delete relic", "<gray>Shift-click to delete"), click -> {
            if (!click.isShiftClick()) {
                return;
            }
            if (!player.hasPermission("relichunt.admin.delete")) {
                plugin.messages().send(player, "no-permission");
                return;
            }
            if (plugin.admin().delete(player, id)) {
                list(player, 0);
            }
        });
        player.openInventory(menu.getInventory());
    }

    private void toggle(Menu menu, Player player, String id, int slot, String property, boolean value) {
        menu.set(slot, icon(value ? "LIME_DYE" : "GRAY_DYE",
                        (value ? "<green>" : "<gray>") + property + ": " + value, "<gray>Click to toggle"),
                click -> change(player, id, property, Boolean.toString(!value)));
    }

    private void number(Menu menu, Player player, String id, int slot, String property, int value) {
        Consumer<ClickType> action = click -> {
            int step = (click.isRightClick() ? -1 : 1) * (click.isShiftClick() ? 10 : 1);
            change(player, id, property, Integer.toString(Math.max(0, value + step)));
        };
        menu.set(slot, icon("PAPER", "<yellow>" + property + ": " + (value == 0 ? "unlimited" : value),
                "<gray>Left +1, right -1, shift for 10"), action);
    }

    private void change(Player player, String id, String property, String value) {
        if (player.hasPermission(PERMISSION)
                && plugin.admin().editRelics(player, document -> RelicEditor.set(document, id, property, value))) {
            detail(player, id);
        }
    }

    private static ItemStack icon(String material, String name, String... lore) {
        List<Component> lines = new ArrayList<>();
        for (String line : lore) {
            // Plain text: the hints contain angle brackets that are not formatting tags.
            lines.add(Component.text(line.replace("<gray>", "")));
        }
        return Menu.icon(material, Text.mm(name), lines);
    }
}
