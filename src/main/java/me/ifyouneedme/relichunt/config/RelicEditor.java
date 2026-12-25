package me.ifyouneedme.relichunt.config;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Edits the relics.yml document. Only checks value syntax; the result must still pass
 * {@link ConfigLoader} before it is saved.
 */
public final class RelicEditor {
    private enum Kind { TEXT, INTEGER, DECIMAL, BOOL, LIST }

    private static final Map<String, Kind> PROPERTIES = new LinkedHashMap<>();

    static {
        for (String key : List.of("name", "material", "rarity", "ability", "item-model",
                "discovery.time", "discovery.permission")) {
            PROPERTIES.put(key, Kind.TEXT);
        }
        for (String key : List.of("custom-model-data", "max-per-player", "max-global",
                "discovery.min-y", "discovery.max-y")) {
            PROPERTIES.put(key, Kind.INTEGER);
        }
        PROPERTIES.put("weight", Kind.DECIMAL);
        for (String key : List.of("enabled", "visual.glow", "trade.allow-drop", "trade.allow-storage",
                "trade.bound", "trade.keep-on-death")) {
            PROPERTIES.put(key, Kind.BOOL);
        }
        for (String key : List.of("lore", "discovery.sources", "discovery.worlds", "discovery.biomes",
                "discovery.structures", "discovery.requires")) {
            PROPERTIES.put(key, Kind.LIST);
        }
    }

    private RelicEditor() {
    }

    public static List<String> properties() {
        return List.copyOf(PROPERTIES.keySet());
    }

    public static void create(ConfigurationSection document, String id, String rarity) {
        if (!ConfigLoader.validId(id)) {
            throw new IllegalArgumentException("Ids may only use a-z, 0-9, _ and - (max 48)");
        }
        if (document.contains("relics." + id)) {
            throw new IllegalArgumentException("A relic with that id already exists");
        }
        String base = "relics." + id + ".";
        document.set(base + "enabled", false);
        document.set(base + "name", "<white>" + id);
        document.set(base + "lore", new ArrayList<>(List.of("<gray>An unstudied relic.")));
        document.set(base + "material", "AMETHYST_SHARD");
        document.set(base + "rarity", rarity);
        document.set(base + "max-per-player", 1);
        document.set(base + "max-global", 0);
        document.set(base + "discovery.sources", new ArrayList<>(List.of("EXPLORATION")));
    }

    public static void delete(ConfigurationSection document, String id) {
        require(document, id);
        document.set("relics." + id, null);
    }

    /** An empty value removes optional properties. Lists are comma separated; lore uses |. */
    public static void set(ConfigurationSection document, String id, String property, String value) {
        require(document, id);
        Kind kind = PROPERTIES.get(property);
        if (kind == null) {
            throw new IllegalArgumentException("Unknown property: " + property);
        }
        String path = "relics." + id + "." + property;
        String text = value.trim();
        if (text.isEmpty()) {
            document.set(path, null);
            return;
        }
        document.set(path, switch (kind) {
            case TEXT -> text;
            case INTEGER -> parseInt(text);
            case DECIMAL -> parseDouble(text);
            case BOOL -> parseBool(text);
            case LIST -> new ArrayList<>(Arrays.stream(text.split(property.equals("lore") ? "\\|" : ","))
                    .map(String::trim).filter(part -> !part.isEmpty()).toList());
        });
    }

    private static void require(ConfigurationSection document, String id) {
        if (!ConfigLoader.validId(id) || !document.contains("relics." + id)) {
            throw new IllegalArgumentException("Unknown relic: " + id);
        }
    }

    private static int parseInt(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Expected a whole number");
        }
    }

    private static double parseDouble(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Expected a number");
        }
    }

    private static boolean parseBool(String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "true", "yes", "on" -> true;
            case "false", "no", "off" -> false;
            default -> throw new IllegalArgumentException("Expected true or false");
        };
    }
}
