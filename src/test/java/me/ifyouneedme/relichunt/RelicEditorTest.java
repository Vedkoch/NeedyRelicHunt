package me.ifyouneedme.relichunt;

import me.ifyouneedme.relichunt.config.RelicEditor;
import me.ifyouneedme.relichunt.model.DiscoverySource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RelicEditorTest {
    @Test
    void createdRelicIsValidAndStartsDisabled() {
        Fixtures files = new Fixtures();
        RelicEditor.create(files.relics, "new_relic", "common");
        var result = files.load();
        assertTrue(result.ok(), result.errors().toString());
        assertFalse(result.bundle().relics().get("new_relic").enabled());
    }

    @Test
    void propertiesCanBeEdited() {
        Fixtures files = new Fixtures();
        RelicEditor.create(files.relics, "new_relic", "common");
        RelicEditor.set(files.relics, "new_relic", "max-global", "3");
        RelicEditor.set(files.relics, "new_relic", "lore", "one | two");
        RelicEditor.set(files.relics, "new_relic", "enabled", "true");
        RelicEditor.set(files.relics, "new_relic", "discovery.sources", "CAVE,ZONE");
        var relic = files.load().bundle().relics().get("new_relic");
        assertEquals(3, relic.maxGlobal());
        assertEquals(List.of("one", "two"), relic.lore());
        assertTrue(relic.enabled());
        assertEquals(Set.of(DiscoverySource.CAVE, DiscoverySource.ZONE), relic.discovery().sources());
    }

    @Test
    void deletionRemovesTheRelic() {
        Fixtures files = new Fixtures();
        RelicEditor.delete(files.relics, "zephyr_feather");
        assertFalse(files.load().bundle().relics().containsKey("zephyr_feather"));
    }

    @Test
    void badRequestsAreRefused() {
        Fixtures files = new Fixtures();
        assertThrows(IllegalArgumentException.class,
                () -> RelicEditor.create(files.relics, "zephyr_feather", "common"));
        assertThrows(IllegalArgumentException.class, () -> RelicEditor.create(files.relics, "a.b", "common"));
        assertThrows(IllegalArgumentException.class, () -> RelicEditor.delete(files.relics, "missing"));
        assertThrows(IllegalArgumentException.class,
                () -> RelicEditor.set(files.relics, "zephyr_feather", "max-global", "many"));
        assertThrows(IllegalArgumentException.class,
                () -> RelicEditor.set(files.relics, "zephyr_feather", "unknown", "1"));
    }
}
