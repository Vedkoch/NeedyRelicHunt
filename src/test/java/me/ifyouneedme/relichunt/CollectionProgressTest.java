package me.ifyouneedme.relichunt;

import me.ifyouneedme.relichunt.config.ConfigBundle;
import me.ifyouneedme.relichunt.player.CollectionProgress;
import me.ifyouneedme.relichunt.player.PlayerData;
import me.ifyouneedme.relichunt.storage.DiscoveryRecord;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CollectionProgressTest {
    private final ConfigBundle bundle = new Fixtures().load().bundle();

    private CollectionProgress of(Map<String, DiscoveryRecord> found) {
        return CollectionProgress.of(bundle.relics(), bundle.rarities(), found);
    }

    @Test
    void emptyCollection() {
        CollectionProgress progress = of(Map.of());
        assertEquals(0, progress.discovered());
        assertEquals(7, progress.available());
        assertEquals(0.0, progress.percent());
        assertNull(progress.rarest());
    }

    @Test
    void countsPercentageAndRarest() {
        CollectionProgress progress = of(Map.of(
                "zephyr_feather", new DiscoveryRecord("zephyr_feather", 1, 3),
                "umbral_shard", new DiscoveryRecord("umbral_shard", 2, 1),
                "deleted_relic", new DiscoveryRecord("deleted_relic", 3, 9)));
        assertEquals(2, progress.discovered());
        assertEquals(4, progress.totalDiscoveries());
        assertEquals(28.5, progress.percent());
        assertEquals("umbral_shard", progress.rarest().id());
    }

    @Test
    void repeatDiscoveriesKeepTheFirstTime() {
        PlayerData data = new PlayerData();
        data.load(Map.of(), List.of());
        data.recordDiscovery("zephyr_feather", 100);
        data.recordDiscovery("zephyr_feather", 200);
        assertEquals(new DiscoveryRecord("zephyr_feather", 100, 2), data.discoveries().get("zephyr_feather"));
    }
}
