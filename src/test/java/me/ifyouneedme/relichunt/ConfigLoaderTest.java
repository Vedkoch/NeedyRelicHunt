package me.ifyouneedme.relichunt;

import me.ifyouneedme.relichunt.config.ConfigLoader;
import me.ifyouneedme.relichunt.model.DiscoverySource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigLoaderTest {
    private static boolean mentions(List<String> messages, String text) {
        return messages.stream().anyMatch(message -> message.contains(text));
    }

    @Test
    void shippedFilesLoadCleanly() {
        ConfigLoader.Result result = new Fixtures().load();
        assertEquals(List.of(), result.errors());
        assertEquals(List.of(), result.warnings());
        assertEquals(6, result.bundle().rarities().size());
        assertEquals(6, result.bundle().abilities().size());
        assertEquals(7, result.bundle().relics().size());
        assertTrue(result.bundle().discovery().source(DiscoverySource.TREASURE).enabled());
        assertTrue(result.bundle().discovery().treasureLootTables().contains("minecraft:chests/buried_treasure"));
    }

    @Test
    void customRarityAndRelicAreAccepted() {
        Fixtures files = new Fixtures();
        files.rarities.set("rarities.cosmic.weight", 0.1);
        files.relics.set("relics.custom.material", "STICK");
        files.relics.set("relics.custom.rarity", "cosmic");
        ConfigLoader.Result result = files.load();
        assertTrue(result.ok(), result.errors().toString());
        assertEquals("cosmic", result.bundle().relics().get("custom").rarity());
    }

    @Test
    void invalidRelicsAreSkippedAndReported() {
        Fixtures files = new Fixtures();
        files.relics.set("relics.zephyr_feather.material", "NOT_A_MATERIAL");
        files.relics.set("relics.cinder_heart.rarity", "nope");
        files.relics.set("relics.umbral_shard.ability", "nope");
        files.relics.set("relics.first_star.max-global", -1);
        ConfigLoader.Result result = files.load();
        assertFalse(result.ok());
        for (String id : List.of("zephyr_feather", "cinder_heart", "umbral_shard", "first_star")) {
            assertTrue(mentions(result.errors(), id), id);
            assertFalse(result.bundle().relics().containsKey(id), id);
        }
        assertTrue(result.bundle().relics().containsKey("tidecaller_pearl"));
    }

    @Test
    void badIdsWeightsEffectsAndParticlesAreErrors() {
        Fixtures files = new Fixtures();
        files.relics.set("relics.Bad Id.material", "STICK");
        files.rarities.set("rarities.common.weight", 0);
        files.abilities.set("abilities.veil.effects", List.of(Map.of("type", "minecraft:not_an_effect")));
        files.abilities.set("abilities.gale_step.particles.type", "NOT_A_PARTICLE");
        ConfigLoader.Result result = files.load();
        assertTrue(mentions(result.errors(), "Bad Id"));
        assertTrue(mentions(result.errors(), "common"));
        assertTrue(mentions(result.errors(), "not_an_effect"));
        assertTrue(mentions(result.errors(), "NOT_A_PARTICLE"));
    }

    @Test
    void overpoweredValuesAreClamped() {
        Fixtures files = new Fixtures();
        files.abilities.set("abilities.gale_step.cooldown-seconds", 0);
        files.abilities.set("abilities.gale_step.duration-seconds", 999999);
        files.abilities.set("abilities.gale_step.settings.strength", 50);
        files.abilities.set("abilities.gale_step.effects",
                List.of(Map.of("type", "minecraft:speed", "amplifier", 200)));
        ConfigLoader.Result result = files.load();
        var ability = result.bundle().abilities().get("gale_step");
        assertEquals(5, ability.cooldownSeconds());
        assertEquals(300, ability.durationSeconds());
        assertEquals(1.8, ability.setting("strength", 0));
        assertEquals(1, ability.effects().getFirst().amplifier());
        assertFalse(result.warnings().isEmpty());
    }

    @Test
    void unsafeStorageSettingsAreRejected() {
        Fixtures files = new Fixtures();
        files.config.set("storage.table-prefix", "x; DROP TABLE y");
        files.config.set("storage.sqlite.file", "../outside.db");
        ConfigLoader.Result result = files.load();
        assertEquals("rh_", result.bundle().settings().storage().tablePrefix());
        assertEquals("relics.db", result.bundle().settings().storage().sqliteFile());
        assertEquals(2, result.errors().size());
    }

    @Test
    void malformedLocationsAreErrors() {
        Fixtures files = new Fixtures();
        files.discoveries.set("zones.broken.world", "world");
        files.discoveries.set("points.broken.world", "world");
        ConfigLoader.Result result = files.load();
        assertTrue(mentions(result.errors(), "zone broken"));
        assertTrue(mentions(result.errors(), "point broken"));
    }
}
