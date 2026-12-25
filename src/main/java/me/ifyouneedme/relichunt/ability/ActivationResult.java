package me.ifyouneedme.relichunt.ability;

import java.util.Map;

/**
 * @param remainingMillis set for {@code COOLDOWN}
 * @param started         new cooldown expiries, set for {@code OK}
 */
public record ActivationResult(Status status, long remainingMillis, Map<String, Long> started) {
    public enum Status {
        OK, COOLDOWN, NO_PERMISSION, WRONG_WORLD, NEED_WATER, NEED_SNEAK, NEED_GROUND, NEED_UNDERGROUND,
        LOW_HEALTH
    }
}
