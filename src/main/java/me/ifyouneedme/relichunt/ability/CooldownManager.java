package me.ifyouneedme.relichunt.ability;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Absolute expiry times, so relogging, restarting or reloading never shortens a cooldown. */
public final class CooldownManager {
    private final Map<String, Long> expiry = new HashMap<>();

    public static String playerKey(UUID player, String ability) {
        return "p:" + player + ":" + ability;
    }

    public static String searchKey(UUID player) {
        return "s:" + player;
    }

    public static String instanceKey(UUID instance) {
        return "i:" + instance;
    }

    public synchronized long remaining(Collection<String> keys, long now) {
        long longest = 0;
        for (String key : keys) {
            longest = Math.max(longest, expiry.getOrDefault(key, 0L) - now);
        }
        return longest;
    }

    /**
     * Atomically starts a cooldown on all keys if none is running.
     *
     * @return the new expiry per key, or an empty map when still cooling down
     */
    public synchronized Map<String, Long> tryAcquire(Collection<String> keys, long durationMillis, long now) {
        if (remaining(keys, now) > 0) {
            return Map.of();
        }
        Map<String, Long> started = new LinkedHashMap<>();
        for (String key : keys) {
            expiry.put(key, now + durationMillis);
            started.put(key, now + durationMillis);
        }
        return started;
    }

    /** Merges stored values, keeping whichever expiry is later. */
    public synchronized void restore(Map<String, Long> stored) {
        stored.forEach((key, value) -> expiry.merge(key, value, Math::max));
    }
}
