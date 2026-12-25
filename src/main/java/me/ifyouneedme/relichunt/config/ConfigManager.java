package me.ifyouneedme.relichunt.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** File access for the seven configuration files. Used from the server thread only. */
public final class ConfigManager {
    private static final List<String> FILES = List.of("config.yml", "rarities.yml", "abilities.yml",
            "relics.yml", "discoveries.yml", "gui.yml", "messages.yml");

    private final JavaPlugin plugin;
    private final Validator validator;
    private ConfigBundle bundle;
    private YamlConfiguration messages = new YamlConfiguration();
    private List<String> activeErrors = List.of();

    public ConfigManager(JavaPlugin plugin, Validator validator) {
        this.plugin = plugin;
        this.validator = validator;
    }

    public ConfigBundle bundle() {
        return bundle;
    }

    public YamlConfiguration messages() {
        return messages;
    }

    /** First load: invalid entries are skipped. Unreadable YAML throws. */
    public ConfigLoader.Result loadInitial() throws IOException, InvalidConfigurationException {
        for (String name : FILES) {
            if (!file(name).exists()) {
                plugin.saveResource(name, false);
            }
        }
        YamlConfiguration newMessages = readMessages();
        ConfigLoader.Result result = ConfigLoader.load(documents(null, null), validator);
        if (result.bundle().rarities().isEmpty()) {
            throw new InvalidConfigurationException(String.join("; ", result.errors()));
        }
        apply(result, newMessages);
        return result;
    }

    /** Replaces the active configuration only when every file is valid. */
    public ConfigLoader.Result reload() {
        try {
            for (String name : FILES) {
                if (!file(name).exists()) {
                    plugin.saveResource(name, false);
                }
            }
            YamlConfiguration newMessages = readMessages();
            ConfigLoader.Result result = ConfigLoader.load(documents(null, null), validator);
            if (result.ok()) {
                apply(result, newMessages);
            }
            return result;
        } catch (IOException | InvalidConfigurationException e) {
            return new ConfigLoader.Result(bundle, List.of(String.valueOf(e.getMessage())), List.of());
        }
    }

    /**
     * Applies a change to relics.yml or discoveries.yml. The file is written only if the change
     * introduces no new validation error.
     *
     * @throws IllegalArgumentException with a readable reason when the change is rejected
     */
    public void edit(String fileName, Consumer<YamlConfiguration> change) {
        try {
            YamlConfiguration document = read(fileName);
            change.accept(document);
            ConfigLoader.Result result = ConfigLoader.load(documents(fileName, document), validator);
            List<String> introduced = new ArrayList<>(result.errors());
            introduced.removeAll(activeErrors);
            // Errors already present on disk (and not caused by this edit) do not block it.
            introduced.removeAll(ConfigLoader.load(documents(null, null), validator).errors());
            if (!introduced.isEmpty()) {
                throw new IllegalArgumentException(introduced.getFirst());
            }
            File target = file(fileName);
            File temp = file(fileName + ".tmp");
            document.save(temp);
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            apply(result, messages);
        } catch (IOException | InvalidConfigurationException e) {
            throw new IllegalArgumentException("Could not edit " + fileName + ": " + e.getMessage());
        }
    }

    private void apply(ConfigLoader.Result result, YamlConfiguration newMessages) {
        bundle = result.bundle();
        activeErrors = result.errors();
        messages = newMessages;
    }

    private ConfigLoader.Documents documents(String replaced, YamlConfiguration with)
            throws IOException, InvalidConfigurationException {
        List<YamlConfiguration> loaded = new ArrayList<>();
        for (String name : FILES.subList(0, 6)) {
            loaded.add(name.equals(replaced) ? with : read(name));
        }
        return new ConfigLoader.Documents(loaded.get(0), loaded.get(1), loaded.get(2), loaded.get(3),
                loaded.get(4), loaded.get(5));
    }

    private YamlConfiguration read(String name) throws IOException, InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file(name));
        } catch (InvalidConfigurationException e) {
            throw new InvalidConfigurationException(name + ": " + e.getMessage());
        }
        return yaml;
    }

    private YamlConfiguration readMessages() throws IOException, InvalidConfigurationException {
        YamlConfiguration yaml = read("messages.yml");
        try (InputStream in = plugin.getResource("messages.yml")) {
            if (in != null) {
                yaml.setDefaults(YamlConfiguration.loadConfiguration(
                        new InputStreamReader(in, StandardCharsets.UTF_8)));
            }
        }
        return yaml;
    }

    private File file(String name) {
        return new File(plugin.getDataFolder(), name);
    }
}
