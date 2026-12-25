package me.ifyouneedme.relichunt.storage;

import java.util.UUID;

/**
 * @param maxPerPlayer    0 = unlimited
 * @param maxGlobal       0 = unlimited
 * @param claimKey        null, or a key that may only ever be used once
 * @param recordDiscovery whether this counts towards the collection
 */
public record IssueRequest(UUID player, String relic, int maxPerPlayer, int maxGlobal, String claimKey,
                           String source, boolean recordDiscovery) {
}
