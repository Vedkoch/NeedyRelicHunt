package me.ifyouneedme.relichunt.relic;

import me.ifyouneedme.relichunt.storage.InstanceRecord;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** In-memory view of every issued relic, used to authenticate items. Server thread only. */
public final class InstanceRegistry {
    public enum Verdict {
        VALID, UNKNOWN, MISMATCH, REVOKED, DUPLICATE
    }

    private final Map<UUID, InstanceRecord> records = new HashMap<>();
    private final Map<String, Integer> globalCounts = new HashMap<>();
    private final Map<String, Integer> playerCounts = new HashMap<>();

    public void putAll(Collection<InstanceRecord> incoming) {
        incoming.forEach(this::put);
    }

    /** Merges a record. A revocation is permanent and never undone by older data. */
    public void put(InstanceRecord record) {
        InstanceRecord old = records.get(record.id());
        if (old != null && old.revoked()) {
            return;
        }
        records.put(record.id(), record);
        if (old != null) {
            count(old, -1);
        }
        if (!record.revoked()) {
            count(record, 1);
        }
    }

    public void revoke(Collection<UUID> ids) {
        for (UUID id : ids) {
            InstanceRecord record = records.get(id);
            if (record != null) {
                put(record.asRevoked());
            }
        }
    }

    private void count(InstanceRecord record, int delta) {
        globalCounts.merge(record.relic(), delta, Integer::sum);
        playerCounts.merge(record.relic() + "/" + record.issuedTo(), delta, Integer::sum);
    }

    public InstanceRecord get(UUID id) {
        return records.get(id);
    }

    public Verdict check(UUID instance, String relic) {
        InstanceRecord record = records.get(instance);
        if (record == null) {
            return Verdict.UNKNOWN;
        }
        if (!record.relic().equals(relic)) {
            return Verdict.MISMATCH;
        }
        return record.revoked() ? Verdict.REVOKED : Verdict.VALID;
    }

    /** Like {@link #check}, additionally rejecting an instance already present in {@code seen}. */
    public Verdict checkUnique(UUID instance, String relic, Set<UUID> seen) {
        Verdict verdict = check(instance, relic);
        if (verdict == Verdict.VALID && !seen.add(instance)) {
            return Verdict.DUPLICATE;
        }
        return verdict;
    }

    public int activeCount(String relic) {
        return globalCounts.getOrDefault(relic, 0);
    }

    public int activeCount(String relic, UUID player) {
        return playerCounts.getOrDefault(relic + "/" + player, 0);
    }
}
