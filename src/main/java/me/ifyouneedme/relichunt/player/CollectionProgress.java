package me.ifyouneedme.relichunt.player;

import me.ifyouneedme.relichunt.model.Rarity;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import me.ifyouneedme.relichunt.storage.DiscoveryRecord;

import java.util.Map;

/**
 * Completion over the currently enabled relics (deleted or disabled ones do not count).
 *
 * @param rarest null when nothing has been discovered
 */
public record CollectionProgress(int discovered, int available, int totalDiscoveries, RelicDefinition rarest) {
    public static CollectionProgress of(Map<String, RelicDefinition> relics, Map<String, Rarity> rarities,
                                        Map<String, DiscoveryRecord> found) {
        int discovered = 0;
        int available = 0;
        int total = 0;
        RelicDefinition rarest = null;
        for (RelicDefinition relic : relics.values()) {
            DiscoveryRecord record = found.get(relic.id());
            if (record != null) {
                total += record.times();
                if (rarest == null || rarer(rarities.get(relic.rarity()), rarities.get(rarest.rarity()))) {
                    rarest = relic;
                }
            }
            if (relic.enabled()) {
                available++;
                if (record != null) {
                    discovered++;
                }
            }
        }
        return new CollectionProgress(discovered, available, total, rarest);
    }

    private static boolean rarer(Rarity a, Rarity b) {
        return a.order() != b.order() ? a.order() > b.order() : a.weight() < b.weight();
    }

    /** Percentage rounded down to one decimal, so 100 only means complete. */
    public double percent() {
        return available == 0 ? 0 : Math.floor(discovered * 1000.0 / available) / 10.0;
    }
}
