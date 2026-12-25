package me.ifyouneedme.relichunt.model;

import java.util.List;
import java.util.Map;

/**
 * @param permission may be empty
 * @param particles  may be null
 * @param sound      may be null
 */
public record AbilityDefinition(String id, String name, String description, AbilityType type,
                                int cooldownSeconds, int durationSeconds, String permission,
                                AbilityConditions conditions, List<EffectSpec> effects,
                                Map<String, Double> settings, ParticleSpec particles, SoundSpec sound) {
    public double setting(String key, double fallback) {
        return settings.getOrDefault(key, fallback);
    }
}
