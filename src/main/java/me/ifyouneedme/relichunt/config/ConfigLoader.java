package me.ifyouneedme.relichunt.config;

import me.ifyouneedme.relichunt.model.AbilityConditions;
import me.ifyouneedme.relichunt.model.AbilityDefinition;
import me.ifyouneedme.relichunt.model.AbilityType;
import me.ifyouneedme.relichunt.model.DiscoveryConditions;
import me.ifyouneedme.relichunt.model.DiscoverySource;
import me.ifyouneedme.relichunt.model.EffectSpec;
import me.ifyouneedme.relichunt.model.ParticleSpec;
import me.ifyouneedme.relichunt.model.Rarity;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.model.SoundSpec;
import me.ifyouneedme.relichunt.model.TimeCondition;
import me.ifyouneedme.relichunt.model.TradeRules;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns raw YAML into typed definitions. Invalid entries are left out and reported in
 * {@link Result#errors()}; out-of-range values are clamped and reported as warnings.
 */
public final class ConfigLoader {
    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,48}");
    private static final Pattern TABLE_PREFIX = Pattern.compile("[A-Za-z0-9_]{0,24}");
    private static final Pattern SOUND_KEY = Pattern.compile("([a-z0-9_.-]+:)?[a-z0-9_./-]+");

    /** Raw documents, one per configuration file. */
    public record Documents(ConfigurationSection config, ConfigurationSection rarities,
                            ConfigurationSection abilities, ConfigurationSection relics,
                            ConfigurationSection discoveries, ConfigurationSection gui) {
    }

    public record Result(ConfigBundle bundle, List<String> errors, List<String> warnings) {
        public boolean ok() {
            return errors.isEmpty();
        }
    }

    private final Validator validator;
    private final List<String> errors = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    private ConfigLoader(Validator validator) {
        this.validator = validator;
    }

    public static Result load(Documents documents, Validator validator) {
        ConfigLoader loader = new ConfigLoader(validator);
        Settings settings = loader.settings(documents.config());
        Map<String, Rarity> rarities = loader.rarities(documents.rarities());
        Map<String, AbilityDefinition> abilities = loader.abilities(documents.abilities(), settings.balance());
        Map<String, RelicDefinition> relics = loader.relics(documents.relics(), rarities, abilities);
        DiscoverySettings discovery = loader.discovery(documents.discoveries(), relics);
        GuiSettings gui = loader.gui(documents.gui());
        ConfigBundle bundle = new ConfigBundle(settings, rarities, abilities, relics, discovery, gui);
        return new Result(bundle, List.copyOf(loader.errors), List.copyOf(loader.warnings));
    }

    public static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    private Settings settings(ConfigurationSection c) {
        String type = c.getString("storage.type", "sqlite").toLowerCase(Locale.ROOT);
        if (!type.equals("sqlite") && !type.equals("mysql")) {
            errors.add("config.yml: storage.type must be sqlite or mysql");
            type = "sqlite";
        }
        String prefix = c.getString("storage.table-prefix", "rh_");
        if (!TABLE_PREFIX.matcher(prefix).matches()) {
            errors.add("config.yml: storage.table-prefix may only contain letters, digits and _");
            prefix = "rh_";
        }
        String file = c.getString("storage.sqlite.file", "relics.db");
        if (file.isBlank() || file.contains("..") || file.contains("/") || file.contains("\\")) {
            errors.add("config.yml: storage.sqlite.file must be a plain file name");
            file = "relics.db";
        }
        Settings.StorageSettings storage = new Settings.StorageSettings(type, prefix, file,
                c.getString("storage.mysql.host", "localhost"), c.getInt("storage.mysql.port", 3306),
                c.getString("storage.mysql.database", "relichunt"),
                c.getString("storage.mysql.username", "relichunt"),
                c.getString("storage.mysql.password", ""), c.getBoolean("storage.mysql.use-ssl", false));
        Settings.Balance balance = new Settings.Balance(
                (int) clamp(c.getInt("balance.max-effect-amplifier", 1), 0, 4, "balance.max-effect-amplifier"),
                (int) clamp(c.getInt("balance.max-duration-seconds", 300), 1, 3600, "balance.max-duration-seconds"),
                (int) clamp(c.getInt("balance.min-cooldown-seconds", 5), 1, 86400, "balance.min-cooldown-seconds"),
                clamp(c.getDouble("balance.max-dash-strength", 1.8), 0, 4, "balance.max-dash-strength"),
                clamp(c.getDouble("balance.max-ember-radius", 8), 0, 24, "balance.max-ember-radius"));
        return new Settings(storage,
                c.getBoolean("announcements.enabled", true),
                c.getBoolean("announcements.first-discovery-only", true),
                (int) clamp(c.getInt("effects.max-particles", 60), 0, 500, "effects.max-particles"),
                (int) clamp(c.getInt("effects.held-effect-cooldown-seconds", 5), 1, 3600,
                        "effects.held-effect-cooldown-seconds"),
                c.getBoolean("security.remove-invalid-items", false),
                balance,
                c.getBoolean("give-counts-as-discovery", false),
                (int) clamp(c.getInt("leaderboard-size", 10), 1, 45, "leaderboard-size"));
    }

    private Map<String, Rarity> rarities(ConfigurationSection root) {
        Map<String, Rarity> result = new LinkedHashMap<>();
        for (var entry : entries(root, "rarities", "rarities.yml").entrySet()) {
            String id = entry.getKey();
            ConfigurationSection s = entry.getValue();
            double weight = s.getDouble("weight", -1);
            if (!(weight > 0) || Double.isInfinite(weight)) {
                errors.add("rarities.yml: " + id + " needs a weight above 0");
                continue;
            }
            result.put(id, new Rarity(id, s.getString("name", id), weight, s.getInt("order", 0),
                    s.getBoolean("announce", false), sound(s.getConfigurationSection("sound"), "rarity " + id)));
        }
        if (result.isEmpty()) {
            errors.add("rarities.yml: no valid rarity is defined");
        }
        return Collections.unmodifiableMap(result);
    }

    private Map<String, AbilityDefinition> abilities(ConfigurationSection root, Settings.Balance balance) {
        Map<String, AbilityDefinition> result = new LinkedHashMap<>();
        for (var entry : entries(root, "abilities", "abilities.yml").entrySet()) {
            String id = entry.getKey();
            ConfigurationSection s = entry.getValue();
            String where = "abilities.yml: " + id;
            AbilityType type = enumValue(AbilityType.class, s.getString("type", "potion"));
            if (type == null) {
                errors.add(where + " has an unknown type");
                continue;
            }
            int cooldown = (int) clamp(s.getInt("cooldown-seconds", 60), balance.minCooldownSeconds(),
                    604800, where + " cooldown-seconds");
            int duration = (int) clamp(s.getInt("duration-seconds", 10), 0, balance.maxDurationSeconds(),
                    where + " duration-seconds");
            List<EffectSpec> effects = new ArrayList<>();
            boolean bad = false;
            for (Map<?, ?> map : s.getMapList("effects")) {
                String key = String.valueOf(map.get("type"));
                if (!validator.isPotionEffect(key)) {
                    errors.add(where + " has an unknown effect: " + key);
                    bad = true;
                    continue;
                }
                Object raw = map.get("amplifier");
                int amplifier = raw instanceof Number number ? number.intValue() : 0;
                effects.add(new EffectSpec(key,
                        (int) clamp(amplifier, 0, balance.maxAmplifier(), where + " amplifier")));
            }
            if (bad) {
                continue;
            }
            Map<String, Double> values = new LinkedHashMap<>();
            ConfigurationSection extra = s.getConfigurationSection("settings");
            if (extra != null) {
                for (String key : extra.getKeys(false)) {
                    Object raw = extra.get(key);
                    if (raw instanceof Boolean flag) {
                        values.put(key, flag ? 1.0 : 0.0);
                    } else if (raw instanceof Number number && Double.isFinite(number.doubleValue())) {
                        values.put(key, number.doubleValue());
                    } else {
                        errors.add(where + " settings." + key + " must be a number or boolean");
                    }
                }
            }
            limit(values, "strength", balance.maxDashStrength(), where);
            limit(values, "vertical", 1.0, where);
            limit(values, "radius", balance.maxEmberRadius(), where);
            limit(values, "fire-seconds", 10, where);
            ConfigurationSection cond = s.getConfigurationSection("conditions");
            AbilityConditions conditions = cond == null ? AbilityConditions.NONE : new AbilityConditions(
                    cond.getBoolean("sneaking"), cond.getBoolean("in-water"), cond.getBoolean("on-ground"),
                    cond.getBoolean("underground"), cond.getDouble("min-health", 0), strings(cond, "worlds"));
            result.put(id, new AbilityDefinition(id, s.getString("name", id), s.getString("description", ""),
                    type, cooldown, duration, s.getString("permission", ""), conditions, List.copyOf(effects),
                    Map.copyOf(values), particles(s.getConfigurationSection("particles"), where),
                    sound(s.getConfigurationSection("sound"), where)));
        }
        return Collections.unmodifiableMap(result);
    }

    private Map<String, RelicDefinition> relics(ConfigurationSection root, Map<String, Rarity> rarities,
                                                Map<String, AbilityDefinition> abilities) {
        Map<String, RelicDefinition> result = new LinkedHashMap<>();
        Map<String, ConfigurationSection> raw = entries(root, "relics", "relics.yml");
        for (var entry : raw.entrySet()) {
            String id = entry.getKey();
            ConfigurationSection s = entry.getValue();
            String where = "relics.yml: " + id;
            int before = errors.size();
            String material = s.getString("material", "").toUpperCase(Locale.ROOT);
            if (!validator.isItemMaterial(material)) {
                errors.add(where + " has an invalid material: '" + material + "'");
            }
            String rarity = s.getString("rarity", "");
            if (!rarities.containsKey(rarity)) {
                errors.add(where + " uses an unknown rarity: '" + rarity + "'");
            }
            String ability = s.getString("ability", "");
            if (!ability.isEmpty() && !abilities.containsKey(ability)) {
                errors.add(where + " uses an unknown ability: '" + ability + "'");
            }
            double weight = s.getDouble("weight", 1);
            if (!(weight > 0) || Double.isInfinite(weight)) {
                errors.add(where + " weight must be above 0");
            }
            int maxPlayer = s.getInt("max-per-player", 1);
            int maxGlobal = s.getInt("max-global", 0);
            if (maxPlayer < 0 || maxGlobal < 0) {
                errors.add(where + " ownership limits cannot be negative");
            }
            Integer modelData = null;
            if (s.contains("custom-model-data")) {
                if (s.isInt("custom-model-data")) {
                    modelData = s.getInt("custom-model-data");
                } else {
                    errors.add(where + " custom-model-data must be a whole number");
                }
            }
            String itemModel = s.getString("item-model", "");
            if (!itemModel.isEmpty() && !SOUND_KEY.matcher(itemModel).matches()) {
                errors.add(where + " item-model is not a valid namespaced key");
            }
            DiscoveryConditions discovery = conditions(s.getConfigurationSection("discovery"), where);
            for (String required : discovery.requires()) {
                if (required.equals(id) || !raw.containsKey(required)) {
                    errors.add(where + " requires an invalid relic: " + required);
                }
            }
            ParticleSpec particles = particles(s.getConfigurationSection("visual.particles"), where);
            SoundSpec sound = sound(s.getConfigurationSection("visual.sound"), where);
            if (errors.size() > before) {
                continue;
            }
            TradeRules trade = new TradeRules(s.getBoolean("trade.allow-drop", true),
                    s.getBoolean("trade.allow-storage", true), s.getBoolean("trade.bound", false),
                    s.getBoolean("trade.keep-on-death", false));
            result.put(id, new RelicDefinition(id, s.getBoolean("enabled", true), s.getString("name", id),
                    List.copyOf(s.getStringList("lore")), material, modelData, itemModel, rarity, ability, weight,
                    maxPlayer, maxGlobal, trade, s.getBoolean("visual.glow", false), particles, sound, discovery));
        }
        return Collections.unmodifiableMap(result);
    }

    private DiscoveryConditions conditions(ConfigurationSection s, String where) {
        if (s == null) {
            return new DiscoveryConditions(Set.of(), Set.of(), Set.of(), Set.of(), Integer.MIN_VALUE,
                    Integer.MAX_VALUE, TimeCondition.ANY, "", Set.of());
        }
        Set<DiscoverySource> sources = EnumSet.noneOf(DiscoverySource.class);
        for (String name : s.getStringList("sources")) {
            DiscoverySource source = enumValue(DiscoverySource.class, name);
            if (source == null) {
                errors.add(where + " has an unknown discovery source: " + name);
            } else {
                sources.add(source);
            }
        }
        TimeCondition time = enumValue(TimeCondition.class, s.getString("time", "ANY"));
        if (time == null) {
            errors.add(where + " time must be ANY, DAY or NIGHT");
            time = TimeCondition.ANY;
        }
        int minY = s.getInt("min-y", Integer.MIN_VALUE);
        int maxY = s.getInt("max-y", Integer.MAX_VALUE);
        if (minY > maxY) {
            errors.add(where + " min-y is above max-y");
        }
        return new DiscoveryConditions(Collections.unmodifiableSet(sources), strings(s, "worlds"),
                namespaced(strings(s, "biomes")), namespaced(strings(s, "structures")), minY, maxY, time,
                s.getString("permission", ""), strings(s, "requires"));
    }

    private DiscoverySettings discovery(ConfigurationSection c, Map<String, RelicDefinition> relics) {
        String mode = c.getString("worlds.mode", "blacklist").toLowerCase(Locale.ROOT);
        if (!mode.equals("blacklist") && !mode.equals("whitelist")) {
            errors.add("discoveries.yml: worlds.mode must be blacklist or whitelist");
        }
        Map<DiscoverySource, DiscoverySettings.Source> sources = new EnumMap<>(DiscoverySource.class);
        for (DiscoverySource source : List.of(DiscoverySource.EXPLORATION, DiscoverySource.STRUCTURE,
                DiscoverySource.CAVE, DiscoverySource.TREASURE)) {
            String path = "sources." + source.name().toLowerCase(Locale.ROOT);
            sources.put(source, new DiscoverySettings.Source(c.getBoolean(path + ".enabled", false),
                    clamp(c.getDouble(path + ".chance", 0), 0, 1, "discoveries.yml " + path + ".chance")));
        }
        Set<String> modes = new LinkedHashSet<>();
        for (String name : c.getStringList("movement.game-modes")) {
            modes.add(name.toUpperCase(Locale.ROOT));
        }
        if (modes.isEmpty()) {
            modes.add("SURVIVAL");
        }

        Map<String, Zone> zones = new LinkedHashMap<>();
        for (var entry : entries(c, "zones", "discoveries.yml").entrySet()) {
            ConfigurationSection s = entry.getValue();
            String where = "discoveries.yml: zone " + entry.getKey();
            List<Integer> min = s.getIntegerList("min");
            List<Integer> max = s.getIntegerList("max");
            String world = s.getString("world", "");
            if (world.isEmpty() || min.size() != 3 || max.size() != 3) {
                errors.add(where + " needs a world and min/max with three numbers each");
                continue;
            }
            Set<String> listed = strings(s, "relics");
            if (!relics.keySet().containsAll(listed)) {
                warnings.add(where + " lists relics that do not exist");
            }
            zones.put(entry.getKey(), new Zone(entry.getKey(), world,
                    Math.min(min.get(0), max.get(0)), Math.min(min.get(1), max.get(1)),
                    Math.min(min.get(2), max.get(2)), Math.max(min.get(0), max.get(0)),
                    Math.max(min.get(1), max.get(1)), Math.max(min.get(2), max.get(2)),
                    clamp(s.getDouble("chance", 0.1), 0, 1, where + " chance"),
                    (int) clamp(s.getInt("interval-seconds", 30), 1, 86400, where + " interval-seconds"),
                    listed, s.getBoolean("once-per-player", true)));
        }

        Map<String, Point> points = new LinkedHashMap<>();
        for (var entry : entries(c, "points", "discoveries.yml").entrySet()) {
            ConfigurationSection s = entry.getValue();
            String where = "discoveries.yml: point " + entry.getKey();
            String world = s.getString("world", "");
            String relic = s.getString("relic", "");
            String pointMode = s.getString("mode", "per-player").toLowerCase(Locale.ROOT);
            if (world.isEmpty() || !s.isInt("x") || !s.isInt("y") || !s.isInt("z")) {
                errors.add(where + " needs a world and whole-number x, y, z");
            } else if (!pointMode.equals("per-player") && !pointMode.equals("global")) {
                errors.add(where + " mode must be per-player or global");
            } else {
                if (!relics.containsKey(relic)) {
                    warnings.add(where + " refers to a missing relic: " + relic);
                }
                points.put(entry.getKey(), new Point(entry.getKey(), world, s.getInt("x"), s.getInt("y"),
                        s.getInt("z"), (int) clamp(s.getInt("radius", 2), 0, 64, where + " radius"), relic,
                        pointMode.equals("global")));
            }
        }

        return new DiscoverySettings(mode.equals("whitelist"), strings(c, "worlds.list"),
                Collections.unmodifiableMap(sources),
                namespaced(strings(c, "sources.treasure.loot-tables")),
                (int) clamp(c.getInt("movement.interval-seconds", 20), 1, 3600, "movement.interval-seconds"),
                (int) clamp(c.getInt("movement.min-distance", 48), 0, 10000, "movement.min-distance"),
                Collections.unmodifiableSet(modes), c.getBoolean("movement.ignore-flying", true),
                c.getBoolean("search.enabled", true),
                (int) clamp(c.getInt("search.cooldown-seconds", 600), 1, 604800, "search.cooldown-seconds"),
                clamp(c.getDouble("search.chance-multiplier", 2), 0, 100, "search.chance-multiplier"),
                Collections.unmodifiableMap(zones), Collections.unmodifiableMap(points));
    }

    private GuiSettings gui(ConfigurationSection c) {
        GuiSettings.UndiscoveredMode mode = enumValue(GuiSettings.UndiscoveredMode.class,
                c.getString("collection.undiscovered-mode", "rarity"));
        if (mode == null) {
            errors.add("gui.yml: undiscovered-mode must be hidden, unidentified, rarity or named");
            mode = GuiSettings.UndiscoveredMode.UNIDENTIFIED;
        }
        return new GuiSettings(c.getString("collection.title", "Relic Collection"), mode,
                material(c, "collection.silhouette-material", "GRAY_DYE"),
                c.getString("collection.silhouette-name", "<dark_gray>???"),
                List.copyOf(c.getStringList("collection.silhouette-lore")),
                material(c, "collection.filler-material", "BLACK_STAINED_GLASS_PANE"),
                material(c, "collection.previous-material", "ARROW"),
                material(c, "collection.next-material", "ARROW"),
                material(c, "collection.filter-material", "HOPPER"),
                material(c, "collection.progress-material", "BOOK"),
                material(c, "collection.leaderboard-material", "GOLD_INGOT"),
                c.getString("editor.title", "Relic Editor"));
    }

    private String material(ConfigurationSection c, String path, String fallback) {
        String name = c.getString(path, fallback).toUpperCase(Locale.ROOT);
        if (validator.isItemMaterial(name)) {
            return name;
        }
        errors.add("gui.yml: invalid material at " + path);
        return fallback;
    }

    private ParticleSpec particles(ConfigurationSection s, String where) {
        if (s == null) {
            return null;
        }
        String type = s.getString("type", "").toUpperCase(Locale.ROOT);
        if (!validator.isParticle(type)) {
            errors.add(where + " has an unsupported particle: '" + type + "'");
            return null;
        }
        int color = 0xFFFFFF;
        String hex = s.getString("color", "#FFFFFF");
        if (hex.matches("#[0-9a-fA-F]{6}")) {
            color = Integer.parseInt(hex.substring(1), 16);
        } else {
            errors.add(where + " particle color must look like #RRGGBB");
        }
        return new ParticleSpec(type, (int) clamp(s.getInt("count", 10), 0, 500, where + " particle count"),
                clamp(s.getDouble("radius", 0.5), 0, 8, where + " particle radius"),
                clamp(s.getDouble("speed", 0.01), 0, 2, where + " particle speed"), color);
    }

    private SoundSpec sound(ConfigurationSection s, String where) {
        if (s == null) {
            return null;
        }
        String key = s.getString("key", "");
        if (!SOUND_KEY.matcher(key).matches()) {
            errors.add(where + " has an invalid sound key: '" + key + "'");
            return null;
        }
        return new SoundSpec(key, (float) clamp(s.getDouble("volume", 1), 0, 4, where + " sound volume"),
                (float) clamp(s.getDouble("pitch", 1), 0.5, 2, where + " sound pitch"));
    }

    /** Child sections of {@code root.key}, skipping (and reporting) malformed ids. */
    private Map<String, ConfigurationSection> entries(ConfigurationSection root, String key, String file) {
        Map<String, ConfigurationSection> result = new LinkedHashMap<>();
        ConfigurationSection parent = root.getConfigurationSection(key);
        if (parent == null) {
            if (root.contains(key)) {
                errors.add(file + ": '" + key + "' must be a section");
            }
            return result;
        }
        for (String id : parent.getKeys(false)) {
            ConfigurationSection child = parent.getConfigurationSection(id);
            if (!validId(id)) {
                errors.add(file + ": invalid id '" + id + "' (use a-z, 0-9, _ and -)");
            } else if (child == null) {
                errors.add(file + ": " + id + " must be a section");
            } else {
                result.put(id, child);
            }
        }
        return result;
    }

    private double clamp(double value, double min, double max, String what) {
        double clamped = Double.isNaN(value) ? min : Math.max(min, Math.min(max, value));
        if (clamped != value) {
            warnings.add(what + " was out of range and set to " + clamped);
        }
        return clamped;
    }

    private void limit(Map<String, Double> values, String key, double max, String where) {
        Double value = values.get(key);
        if (value != null) {
            values.put(key, clamp(value, 0, max, where + " settings." + key));
        }
    }

    private static Set<String> strings(ConfigurationSection s, String path) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(s.getStringList(path)));
    }

    private static Set<String> namespaced(Set<String> keys) {
        Set<String> result = new LinkedHashSet<>();
        for (String key : keys) {
            String lower = key.toLowerCase(Locale.ROOT);
            result.add(lower.contains(":") ? lower : "minecraft:" + lower);
        }
        return Collections.unmodifiableSet(result);
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String name) {
        for (E value : type.getEnumConstants()) {
            if (value.name().equalsIgnoreCase(name)) {
                return value;
            }
        }
        return null;
    }
}
