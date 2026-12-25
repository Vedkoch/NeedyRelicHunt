package me.ifyouneedme.relichunt;

import me.ifyouneedme.relichunt.config.ConfigLoader;
import me.ifyouneedme.relichunt.config.Validator;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Loads the shipped configuration files and stands in for server registry lookups. */
public final class Fixtures {
    public static final Validator VALIDATOR = new Validator() {
        @Override
        public boolean isItemMaterial(String name) {
            return name.matches("[A-Z_]+") && !name.equals("NOT_A_MATERIAL");
        }

        @Override
        public boolean isParticle(String name) {
            return name.matches("[A-Z_]+") && !name.equals("NOT_A_PARTICLE");
        }

        @Override
        public boolean isPotionEffect(String key) {
            return key.startsWith("minecraft:") && !key.equals("minecraft:not_an_effect");
        }
    };

    public YamlConfiguration config = resource("config.yml");
    public YamlConfiguration rarities = resource("rarities.yml");
    public YamlConfiguration abilities = resource("abilities.yml");
    public YamlConfiguration relics = resource("relics.yml");
    public YamlConfiguration discoveries = resource("discoveries.yml");
    public YamlConfiguration gui = resource("gui.yml");

    public ConfigLoader.Result load() {
        return ConfigLoader.load(new ConfigLoader.Documents(config, rarities, abilities, relics, discoveries, gui),
                VALIDATOR);
    }

    private static YamlConfiguration resource(String name) {
        try (InputStream in = Fixtures.class.getResourceAsStream("/" + name)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + name);
            }
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            return yaml;
        } catch (IOException | InvalidConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }
}
