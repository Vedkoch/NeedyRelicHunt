package me.ifyouneedme.relichunt.config;

import me.ifyouneedme.relichunt.model.DiscoverySource;

import java.util.Map;
import java.util.Set;

public record DiscoverySettings(boolean whitelist, Set<String> worldList, Map<DiscoverySource, Source> sources,
                                Set<String> treasureLootTables, int intervalSeconds, int minDistance,
                                Set<String> gameModes, boolean ignoreFlying,
                                boolean searchEnabled, int searchCooldownSeconds, double searchMultiplier,
                                Map<String, Zone> zones, Map<String, Point> points) {

    public record Source(boolean enabled, double chance) {
    }

    public boolean worldAllowed(String world) {
        return whitelist == worldList.contains(world);
    }

    public Source source(DiscoverySource source) {
        return sources.getOrDefault(source, new Source(false, 0));
    }
}
