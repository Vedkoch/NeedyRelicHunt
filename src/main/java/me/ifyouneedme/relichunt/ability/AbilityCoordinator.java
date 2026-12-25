package me.ifyouneedme.relichunt.ability;

import me.ifyouneedme.relichunt.model.AbilityConditions;
import me.ifyouneedme.relichunt.model.AbilityDefinition;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Decides whether an ability may fire and, if so, starts its cooldown. */
public final class AbilityCoordinator {
    public static final String USE_PERMISSION = "relichunt.ability.use";

    private final CooldownManager cooldowns;

    public AbilityCoordinator(CooldownManager cooldowns) {
        this.cooldowns = cooldowns;
    }

    public ActivationResult activate(AbilityDefinition ability, UUID player, UUID instance,
                                     ActivationContext context, long now) {
        ActivationResult.Status refusal = check(ability, context);
        if (refusal != ActivationResult.Status.OK) {
            return new ActivationResult(refusal, 0, Map.of());
        }
        // Per player (swapping items does not help) and per item (nor does passing it around).
        List<String> keys = List.of(CooldownManager.playerKey(player, ability.id()),
                CooldownManager.instanceKey(instance));
        Map<String, Long> started = cooldowns.tryAcquire(keys, ability.cooldownSeconds() * 1000L, now);
        if (started.isEmpty()) {
            return new ActivationResult(ActivationResult.Status.COOLDOWN, cooldowns.remaining(keys, now), Map.of());
        }
        return new ActivationResult(ActivationResult.Status.OK, 0, started);
    }

    private static ActivationResult.Status check(AbilityDefinition ability, ActivationContext context) {
        if (!context.permission().test(USE_PERMISSION)
                || (!ability.permission().isEmpty() && !context.permission().test(ability.permission()))) {
            return ActivationResult.Status.NO_PERMISSION;
        }
        AbilityConditions c = ability.conditions();
        if (!c.worlds().isEmpty() && !c.worlds().contains(context.world())) {
            return ActivationResult.Status.WRONG_WORLD;
        }
        if (c.inWater() && !context.inWater()) {
            return ActivationResult.Status.NEED_WATER;
        }
        if (c.sneaking() && !context.sneaking()) {
            return ActivationResult.Status.NEED_SNEAK;
        }
        if (c.onGround() && !context.onGround()) {
            return ActivationResult.Status.NEED_GROUND;
        }
        if (c.underground() && !context.underground()) {
            return ActivationResult.Status.NEED_UNDERGROUND;
        }
        if (context.health() < c.minHealth()) {
            return ActivationResult.Status.LOW_HEALTH;
        }
        return ActivationResult.Status.OK;
    }
}
