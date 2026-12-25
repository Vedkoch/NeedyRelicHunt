package me.ifyouneedme.relichunt.command;

import me.ifyouneedme.relichunt.RelicHuntPlugin;
import me.ifyouneedme.relichunt.config.ConfigBundle;
import me.ifyouneedme.relichunt.config.ConfigLoader;
import me.ifyouneedme.relichunt.config.Point;
import me.ifyouneedme.relichunt.config.RelicEditor;
import me.ifyouneedme.relichunt.config.Zone;
import me.ifyouneedme.relichunt.model.Rarity;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.player.CollectionProgress;
import me.ifyouneedme.relichunt.storage.ContainerRecord;
import me.ifyouneedme.relichunt.storage.DiscoveryRecord;
import me.ifyouneedme.relichunt.util.Messages;
import me.ifyouneedme.relichunt.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class RelicHuntCommand implements TabExecutor {
    private record Sub(String permission, String usage) {
    }

    private static final Map<String, Sub> SUBS = new LinkedHashMap<>();

    static {
        SUBS.put("collection", new Sub("relichunt.collection", "collection"));
        SUBS.put("discover", new Sub("relichunt.discover", "discover"));
        SUBS.put("claim", new Sub("relichunt.claim", "claim"));
        SUBS.put("stats", new Sub("relichunt.stats", "stats [player|top]"));
        SUBS.put("give", new Sub("relichunt.admin.give", "give <player> <relic> [force]"));
        SUBS.put("create", new Sub("relichunt.admin.create", "create <id>"));
        SUBS.put("delete", new Sub("relichunt.admin.delete", "delete <id> [confirm]"));
        SUBS.put("editor", new Sub("relichunt.admin.editor", "editor [id] [set <property> <value>]"));
        SUBS.put("reload", new Sub("relichunt.admin.reload", "reload"));
        SUBS.put("admin", new Sub("relichunt.admin.manage", "admin <remove|reset|stats|container|location>"));
        SUBS.put("help", new Sub("relichunt.use", "help"));
    }

    private final RelicHuntPlugin plugin;

    public RelicHuntCommand(RelicHuntPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("relichunt.use")) {
            plugin.messages().send(sender, "no-permission");
            return true;
        }
        String name = args.length > 0 ? args[0].toLowerCase(Locale.ROOT)
                : sender instanceof Player && sender.hasPermission("relichunt.collection") ? "collection" : "help";
        Sub sub = SUBS.get(name);
        if (sub == null) {
            plugin.messages().send(sender, "unknown-command");
        } else if (!sender.hasPermission(sub.permission())) {
            plugin.messages().send(sender, "no-permission");
        } else {
            switch (name) {
                case "collection" -> asPlayer(sender, player -> plugin.collection().open(player, 0, null));
                case "discover" -> asPlayer(sender, plugin.discovery()::search);
                case "claim" -> asPlayer(sender, this::claim);
                case "stats" -> stats(sender, args);
                case "give" -> give(sender, args);
                case "create" -> {
                    if (args.length != 2) {
                        usage(sender, sub.usage());
                    } else {
                        plugin.admin().create(sender, args[1]);
                    }
                }
                case "delete" -> delete(sender, args);
                case "editor" -> editor(sender, args);
                case "reload" -> reload(sender);
                case "admin" -> admin(sender, args);
                default -> help(sender);
            }
        }
        return true;
    }

    private void asPlayer(CommandSender sender, java.util.function.Consumer<Player> action) {
        if (sender instanceof Player player) {
            action.accept(player);
        } else {
            plugin.messages().send(sender, "players-only");
        }
    }

    private void usage(CommandSender sender, String usage) {
        plugin.messages().send(sender, "usage", Messages.text("usage", "/relichunt " + usage));
    }

    private void confirm(CommandSender sender, String command) {
        plugin.messages().send(sender, "confirm", Messages.text("command", command));
    }

    private void help(CommandSender sender) {
        sender.sendMessage(Text.mm("<gold>Needy RelicHunt commands"));
        SUBS.values().stream().filter(sub -> sender.hasPermission(sub.permission()))
                .forEach(sub -> sender.sendMessage(Component.text("/relichunt " + sub.usage())));
    }

    private void claim(Player player) {
        var data = plugin.players().require(player);
        if (data == null) {
            return;
        }
        if (data.pending().isEmpty()) {
            plugin.messages().send(player, "nothing-pending");
        } else {
            plugin.delivery().deliver(player);
        }
    }

    private void stats(CommandSender sender, String[] args) {
        if (args.length > 1 && args[1].equalsIgnoreCase("top")) {
            leaderboard(sender);
            return;
        }
        String target = args.length > 1 ? args[1] : sender instanceof Player p ? p.getName() : null;
        if (target == null) {
            usage(sender, "stats <player|top>");
            return;
        }
        if (!target.equalsIgnoreCase(sender.getName()) && !sender.hasPermission("relichunt.stats.others")) {
            plugin.messages().send(sender, "no-permission");
            return;
        }
        plugin.admin().withPlayer(sender, target, id -> plugin.whenDone(
                plugin.storage().query(storage -> storage.discoveries(id)),
                found -> showStats(sender, target, found),
                () -> plugin.messages().send(sender, "database-error")));
    }

    private void showStats(CommandSender sender, String name, Map<String, DiscoveryRecord> found) {
        ConfigBundle bundle = plugin.bundle();
        CollectionProgress progress = CollectionProgress.of(bundle.relics(), bundle.rarities(), found);
        sender.sendMessage(Component.text("Relic statistics for " + name));
        sender.sendMessage(Component.text("Collection: " + progress.discovered() + "/" + progress.available()
                + " (" + progress.percent() + "%), total finds: " + progress.totalDiscoveries()));
        if (progress.rarest() != null) {
            sender.sendMessage(Component.text("Rarest: ").append(Text.mm(progress.rarest().name())));
        }
        found.values().forEach(record -> {
            RelicDefinition relic = bundle.relics().get(record.relic());
            if (relic != null) {
                sender.sendMessage(Component.text(" - ").append(Text.mm(relic.name()))
                        .append(Component.text(" x" + record.times() + ", first "
                                + Text.date(record.firstDiscovered()))));
            }
        });
    }

    private void leaderboard(CommandSender sender) {
        ConfigBundle bundle = plugin.bundle();
        List<String> ids = bundle.relics().values().stream()
                .filter(RelicDefinition::enabled).map(RelicDefinition::id).toList();
        plugin.whenDone(plugin.storage().query(
                storage -> storage.leaderboard(ids, bundle.settings().leaderboardSize())), entries -> {
            sender.sendMessage(Component.text("Discovery leaderboard"));
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.get(i);
                sender.sendMessage(Component.text("#" + (i + 1) + " " + entry.name() + " - "
                        + entry.unique() + " unique, " + entry.total() + " total"));
            }
        }, () -> plugin.messages().send(sender, "database-error"));
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 3 || args.length > 4 || (args.length == 4 && !args[3].equalsIgnoreCase("force"))) {
            usage(sender, "give <player> <relic> [force]");
            return;
        }
        Player target = plugin.getServer().getPlayerExact(args[1]);
        if (target == null) {
            plugin.messages().send(sender, "player-offline", Messages.text("player", args[1]));
            return;
        }
        plugin.admin().give(sender, target, args[2], args.length == 4);
    }

    private void delete(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender, "delete <id> [confirm]");
        } else if (!plugin.bundle().relics().containsKey(args[1])) {
            plugin.messages().send(sender, "unknown-relic", Messages.text("relic", args[1]));
        } else if (args.length < 3 || !args[2].equalsIgnoreCase("confirm")) {
            confirm(sender, "/relichunt delete " + args[1] + " confirm");
        } else {
            plugin.menus().closeAll();
            plugin.admin().delete(sender, args[1]);
        }
    }

    private void editor(CommandSender sender, String[] args) {
        if (args.length == 1) {
            asPlayer(sender, player -> plugin.editor().list(player, 0));
        } else if (args.length == 2) {
            asPlayer(sender, player -> plugin.editor().detail(player, args[1]));
        } else if (args.length >= 4 && args[2].equalsIgnoreCase("set")) {
            // An omitted value clears an optional property.
            String value = String.join(" ", Arrays.copyOfRange(args, 4, args.length));
            plugin.admin().editRelics(sender,
                    document -> RelicEditor.set(document, args[1], args[3], value));
        } else {
            usage(sender, "editor [id] [set <property> <value>]");
        }
    }

    private void reload(CommandSender sender) {
        ConfigLoader.Result result = plugin.configs().reload();
        result.warnings().forEach(plugin.getLogger()::warning);
        if (!result.ok()) {
            plugin.messages().send(sender, "reload-failed");
            result.errors().stream().limit(10).forEach(
                    error -> plugin.messages().send(sender, "config-error", Messages.text("error", error)));
            result.errors().forEach(plugin.getLogger()::warning);
            return;
        }
        plugin.menus().closeAll();
        plugin.discovery().forgetAllSessions();
        plugin.messages().send(sender, "reload-success");
        if (!result.warnings().isEmpty()) {
            plugin.messages().send(sender, "reload-warnings", Messages.text("count", result.warnings().size()));
        }
    }

    private void admin(CommandSender sender, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        switch (action) {
            case "remove" -> {
                if (args.length != 4) {
                    usage(sender, "admin remove <player> <relic|all>");
                } else {
                    plugin.admin().remove(sender, args[2], args[3].equalsIgnoreCase("all") ? null : args[3]);
                }
            }
            case "reset" -> {
                if (args.length < 3) {
                    usage(sender, "admin reset <player> [confirm]");
                } else if (args.length < 4 || !args[3].equalsIgnoreCase("confirm")) {
                    confirm(sender, "/relichunt admin reset " + args[2] + " confirm");
                } else {
                    plugin.admin().reset(sender, args[2]);
                }
            }
            case "stats" -> adminStats(sender, args);
            case "container" -> container(sender, args);
            case "location" -> location(sender, args);
            default -> usage(sender, "admin <remove|reset|stats|container|location>");
        }
    }

    private void adminStats(CommandSender sender, String[] args) {
        ConfigBundle bundle = plugin.bundle();
        if (args.length < 3) {
            double total = bundle.rarities().values().stream().mapToDouble(Rarity::weight).sum();
            sender.sendMessage(Component.text("Relics: " + bundle.relics().size() + ". Rarity weights (share if "
                    + "every rarity is eligible):"));
            bundle.rarities().values().forEach(rarity -> sender.sendMessage(Component.text(String.format(
                    Locale.ROOT, " %s: %.2f%%", rarity.id(), rarity.weight() * 100 / total))));
            sender.sendMessage(Component.text("Use /relichunt admin stats <relic> for one relic."));
            return;
        }
        RelicDefinition relic = bundle.relics().get(args[2]);
        if (relic == null) {
            plugin.messages().send(sender, "unknown-relic", Messages.text("relic", args[2]));
            return;
        }
        plugin.whenDone(plugin.storage().query(storage -> storage.relicStats(relic.id())), stats -> {
            sender.sendMessage(Text.mm(relic.name()));
            sender.sendMessage(Component.text("Discoveries: " + stats.total() + " by " + stats.players()
                    + " player(s)"));
            sender.sendMessage(Component.text("Active items: " + stats.active()
                    + (relic.maxGlobal() > 0 ? "/" + relic.maxGlobal() : "")));
            if (stats.firstAt() > 0) {
                sender.sendMessage(Component.text("First found: " + Text.date(stats.firstAt()) + " by "
                        + stats.firstBy()));
            }
        }, () -> plugin.messages().send(sender, "database-error"));
    }

    private void container(CommandSender sender, String[] args) {
        String action = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        if (action.equals("list")) {
            plugin.containers().all().forEach(c -> sender.sendMessage(Component.text(c.world() + " " + c.x()
                    + " " + c.y() + " " + c.z() + " -> " + c.relic() + (c.global() ? " (global)" : ""))));
            sender.sendMessage(Component.text(plugin.containers().all().size() + " container(s)"));
            return;
        }
        asPlayer(sender, player -> {
            Block block = player.getTargetBlockExact(6);
            if (action.equals("remove")) {
                plugin.messages().send(player, block != null && plugin.containers().remove(block)
                        ? "container-removed" : "container-none");
                return;
            }
            if (!action.equals("add") || args.length < 4 || args.length > 5
                    || (args.length == 5 && !isMode(args[4]))) {
                usage(player, "admin container <add <relic> [per-player|global]|remove|list>");
            } else if (!plugin.bundle().relics().containsKey(args[3])) {
                plugin.messages().send(player, "unknown-relic", Messages.text("relic", args[3]));
            } else if (block == null) {
                plugin.messages().send(player, "container-none");
            } else {
                plugin.containers().add(new ContainerRecord(block.getWorld().getName(), block.getX(),
                        block.getY(), block.getZ(), args[3],
                        args.length == 5 && args[4].equalsIgnoreCase("global")));
                plugin.messages().send(player, "container-added");
            }
        });
    }

    private static boolean isMode(String mode) {
        return mode.equalsIgnoreCase("global") || mode.equalsIgnoreCase("per-player");
    }

    private void location(CommandSender sender, String[] args) {
        String action = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        switch (action) {
            case "list" -> {
                for (Point p : plugin.bundle().discovery().points().values()) {
                    sender.sendMessage(Component.text("point " + p.id() + ": " + p.world() + " " + p.x() + " "
                            + p.y() + " " + p.z() + " -> " + p.relic()));
                }
                for (Zone z : plugin.bundle().discovery().zones().values()) {
                    sender.sendMessage(Component.text("zone " + z.id() + ": " + z.world() + " "
                            + z.minX() + "," + z.minY() + "," + z.minZ() + " to "
                            + z.maxX() + "," + z.maxY() + "," + z.maxZ()));
                }
                sender.sendMessage(Component.text(plugin.bundle().discovery().points().size() + " point(s), "
                        + plugin.bundle().discovery().zones().size() + " zone(s)"));
            }
            case "remove" -> {
                if (args.length != 4) {
                    usage(sender, "admin location remove <id>");
                    return;
                }
                String id = args[3];
                boolean point = plugin.bundle().discovery().points().containsKey(id);
                if (!point && !plugin.bundle().discovery().zones().containsKey(id)) {
                    plugin.messages().send(sender, "location-unknown", Messages.text("id", id));
                    return;
                }
                if (plugin.admin().edit(sender, "discoveries.yml",
                        d -> d.set((point ? "points." : "zones.") + id, null), false)) {
                    plugin.messages().send(sender, "location-removed", Messages.text("id", id));
                }
            }
            case "addpoint" -> asPlayer(sender, player -> addPoint(player, args));
            case "addzone" -> asPlayer(sender, player -> addZone(player, args));
            default -> usage(sender, "admin location <addpoint|addzone|remove|list>");
        }
    }

    private boolean freeId(Player player, String id) {
        var discovery = plugin.bundle().discovery();
        if (ConfigLoader.validId(id) && !discovery.points().containsKey(id) && !discovery.zones().containsKey(id)) {
            return true;
        }
        plugin.messages().send(player, "edit-failed",
                Messages.text("error", "Invalid or already used location id"));
        return false;
    }

    private void addPoint(Player player, String[] args) {
        String usage = "admin location addpoint <id> <relic> [radius] [per-player|global]";
        if (args.length < 5 || args.length > 7 || (args.length == 7 && !isMode(args[6]))) {
            usage(player, usage);
            return;
        }
        String id = args[3];
        if (!plugin.bundle().relics().containsKey(args[4])) {
            plugin.messages().send(player, "unknown-relic", Messages.text("relic", args[4]));
            return;
        }
        Integer radius = args.length > 5 ? number(args[5]) : Integer.valueOf(2);
        if (radius == null || radius < 0 || radius > 64) {
            usage(player, usage);
            return;
        }
        if (!freeId(player, id)) {
            return;
        }
        Location at = player.getLocation();
        String mode = args.length == 7 ? args[6].toLowerCase(Locale.ROOT) : "per-player";
        if (plugin.admin().edit(player, "discoveries.yml", document -> {
            String base = "points." + id + ".";
            document.set(base + "world", at.getWorld().getName());
            document.set(base + "x", at.getBlockX());
            document.set(base + "y", at.getBlockY());
            document.set(base + "z", at.getBlockZ());
            document.set(base + "radius", radius);
            document.set(base + "relic", args[4]);
            document.set(base + "mode", mode);
        }, false)) {
            plugin.messages().send(player, "location-added", Messages.text("id", id));
        }
    }

    private void addZone(Player player, String[] args) {
        String usage = "admin location addzone <id> <radius 1-256> [chance 0-1]";
        if (args.length < 5 || args.length > 6) {
            usage(player, usage);
            return;
        }
        String id = args[3];
        Integer radius = number(args[4]);
        double chance;
        try {
            chance = args.length == 6 ? Double.parseDouble(args[5]) : 0.1;
        } catch (NumberFormatException e) {
            chance = -1;
        }
        if (radius == null || radius < 1 || radius > 256 || !(chance >= 0 && chance <= 1)) {
            usage(player, usage);
            return;
        }
        if (!freeId(player, id)) {
            return;
        }
        Location at = player.getLocation();
        double finalChance = chance;
        if (plugin.admin().edit(player, "discoveries.yml", document -> {
            String base = "zones." + id + ".";
            document.set(base + "world", at.getWorld().getName());
            document.set(base + "min", List.of(at.getBlockX() - radius, at.getBlockY() - radius,
                    at.getBlockZ() - radius));
            document.set(base + "max", List.of(at.getBlockX() + radius, at.getBlockY() + radius,
                    at.getBlockZ() + radius));
            document.set(base + "chance", finalChance);
            document.set(base + "interval-seconds", 30);
            document.set(base + "relics", new ArrayList<String>());
            document.set(base + "once-per-player", true);
        }, false)) {
            plugin.messages().send(player, "location-added", Messages.text("id", id));
        }
    }

    private static Integer number(String text) {
        try {
            return Integer.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ---- tab completion --------------------------------------------------------------------

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("relichunt.use") || args.length == 0) {
            return List.of();
        }
        if (args.length == 1) {
            return filter(SUBS.entrySet().stream()
                    .filter(e -> sender.hasPermission(e.getValue().permission()))
                    .map(Map.Entry::getKey).toList(), args[0]);
        }
        String name = args[0].toLowerCase(Locale.ROOT);
        Sub sub = SUBS.get(name);
        if (sub == null || !sender.hasPermission(sub.permission())) {
            return List.of();
        }
        List<String> relics = List.copyOf(plugin.bundle().relics().keySet());
        List<String> options = switch (name) {
            case "stats" -> {
                if (args.length != 2) {
                    yield List.of();
                }
                List<String> list = new ArrayList<>(List.of("top"));
                if (sender.hasPermission("relichunt.stats.others")) {
                    list.addAll(players());
                } else {
                    list.add(sender.getName());
                }
                yield list;
            }
            case "give" -> args.length == 2 ? players() : args.length == 3 ? relics
                    : args.length == 4 ? List.of("force") : List.of();
            case "create" -> args.length == 2 ? List.of("<id>") : List.of();
            case "delete" -> args.length == 2 ? relics : args.length == 3 ? List.of("confirm") : List.of();
            case "editor" -> args.length == 2 ? relics : args.length == 3 ? List.of("set")
                    : args.length == 4 ? RelicEditor.properties()
                    : args.length == 5 ? values(args[3]) : List.of();
            case "admin" -> adminOptions(args, relics);
            default -> List.of();
        };
        return filter(options, args[args.length - 1]);
    }

    private List<String> adminOptions(String[] args, List<String> relics) {
        if (args.length == 2) {
            return List.of("remove", "reset", "stats", "container", "location");
        }
        return switch (args[1].toLowerCase(Locale.ROOT)) {
            case "remove" -> {
                if (args.length == 3) {
                    yield players();
                }
                List<String> list = new ArrayList<>(relics);
                list.add("all");
                yield args.length == 4 ? list : List.of();
            }
            case "reset" -> args.length == 3 ? players() : args.length == 4 ? List.of("confirm") : List.of();
            case "stats" -> args.length == 3 ? relics : List.of();
            case "container" -> args.length == 3 ? List.of("add", "remove", "list")
                    : !args[2].equalsIgnoreCase("add") ? List.of()
                    : args.length == 4 ? relics : args.length == 5 ? List.of("per-player", "global") : List.of();
            case "location" -> {
                if (args.length == 3) {
                    yield List.of("addpoint", "addzone", "remove", "list");
                }
                if (args[2].equalsIgnoreCase("remove") && args.length == 4) {
                    List<String> ids = new ArrayList<>(plugin.bundle().discovery().points().keySet());
                    ids.addAll(plugin.bundle().discovery().zones().keySet());
                    yield ids;
                }
                if (args[2].equalsIgnoreCase("addpoint")) {
                    yield args.length == 5 ? relics : args.length == 6 ? List.of("2", "5")
                            : args.length == 7 ? List.of("per-player", "global") : List.of();
                }
                yield args[2].equalsIgnoreCase("addzone") && args.length == 5
                        ? List.of("8", "16", "32") : List.of();
            }
            default -> List.of();
        };
    }

    private List<String> values(String property) {
        return switch (property) {
            case "rarity" -> List.copyOf(plugin.bundle().rarities().keySet());
            case "ability" -> List.copyOf(plugin.bundle().abilities().keySet());
            case "enabled", "visual.glow", "trade.allow-drop", "trade.allow-storage", "trade.bound",
                 "trade.keep-on-death" -> List.of("true", "false");
            case "discovery.time" -> List.of("ANY", "DAY", "NIGHT");
            default -> List.of();
        };
    }

    private List<String> players() {
        return plugin.getServer().getOnlinePlayers().stream().map(Player::getName).toList();
    }

    private static List<String> filter(List<String> options, String typed) {
        String prefix = typed.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
}
