package me.ifyouneedme.relichunt.player;

import me.ifyouneedme.relichunt.storage.DiscoveryRecord;
import me.ifyouneedme.relichunt.storage.InstanceRecord;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Cached state of one online player. Server thread only. */
public final class PlayerData {
    private final Map<String, DiscoveryRecord> discoveries = new LinkedHashMap<>();
    private final Map<UUID, InstanceRecord> pending = new LinkedHashMap<>();
    private boolean loaded;

    public boolean loaded() {
        return loaded;
    }

    public void load(Map<String, DiscoveryRecord> found, Iterable<InstanceRecord> waiting) {
        discoveries.clear();
        discoveries.putAll(found);
        pending.clear();
        waiting.forEach(record -> pending.put(record.id(), record));
        loaded = true;
    }

    public Map<String, DiscoveryRecord> discoveries() {
        return Collections.unmodifiableMap(discoveries);
    }

    public Map<UUID, InstanceRecord> pending() {
        return pending;
    }

    public void recordDiscovery(String relic, long when) {
        discoveries.merge(relic, new DiscoveryRecord(relic, when, 1),
                (old, fresh) -> new DiscoveryRecord(relic, old.firstDiscovered(), old.times() + 1));
    }

    public void clear() {
        discoveries.clear();
        pending.clear();
    }
}
