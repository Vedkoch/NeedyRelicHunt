package me.ifyouneedme.relichunt;

import me.ifyouneedme.relichunt.ability.AbilityCoordinator;
import me.ifyouneedme.relichunt.ability.ActivationContext;
import me.ifyouneedme.relichunt.ability.ActivationResult;
import me.ifyouneedme.relichunt.ability.CooldownManager;
import me.ifyouneedme.relichunt.model.AbilityDefinition;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AbilityCoordinatorTest {
    private final AbilityDefinition breath = new Fixtures().load().bundle().abilities().get("tidal_breath");
    private final AbilityCoordinator coordinator = new AbilityCoordinator(new CooldownManager());
    private final UUID player = UUID.randomUUID();
    private final UUID item = UUID.randomUUID();

    private static ActivationContext context(boolean inWater, boolean permitted) {
        return new ActivationContext("world", false, inWater, true, false, 20, permission -> permitted);
    }

    private ActivationResult.Status activate(UUID who, UUID instance, ActivationContext context, long now) {
        return coordinator.activate(breath, who, instance, context, now).status();
    }

    @Test
    void activatesWhenConditionsHold() {
        assertEquals(ActivationResult.Status.OK, activate(player, item, context(true, true), 1000));
    }

    @Test
    void refusalDoesNotStartACooldown() {
        assertEquals(ActivationResult.Status.NEED_WATER, activate(player, item, context(false, true), 1000));
        assertEquals(ActivationResult.Status.NO_PERMISSION, activate(player, item, context(true, false), 1000));
        assertEquals(ActivationResult.Status.OK, activate(player, item, context(true, true), 1000));
    }

    @Test
    void swappingItemsDoesNotBypassCooldown() {
        activate(player, item, context(true, true), 1000);
        assertEquals(ActivationResult.Status.COOLDOWN,
                activate(player, UUID.randomUUID(), context(true, true), 2000));
    }

    @Test
    void passingTheItemOnDoesNotBypassCooldown() {
        activate(player, item, context(true, true), 1000);
        assertEquals(ActivationResult.Status.COOLDOWN,
                activate(UUID.randomUUID(), item, context(true, true), 2000));
    }

    @Test
    void readyAgainAfterCooldown() {
        activate(player, item, context(true, true), 1000);
        long after = 1000 + breath.cooldownSeconds() * 1000L;
        assertEquals(ActivationResult.Status.OK, activate(player, item, context(true, true), after));
    }
}
