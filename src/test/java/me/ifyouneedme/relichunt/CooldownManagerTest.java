package me.ifyouneedme.relichunt;

import me.ifyouneedme.relichunt.ability.CooldownManager;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CooldownManagerTest {
    @Test
    void tracksRemainingTime() {
        CooldownManager cooldowns = new CooldownManager();
        assertEquals(Map.of("a", 6000L), cooldowns.tryAcquire(List.of("a"), 5000, 1000));
        assertEquals(3000, cooldowns.remaining(List.of("a"), 3000));
        assertEquals(0, cooldowns.remaining(List.of("a"), 6000));
    }

    @Test
    void oneBusyKeyBlocksTheWholeAcquisition() {
        CooldownManager cooldowns = new CooldownManager();
        cooldowns.tryAcquire(List.of("a"), 5000, 0);
        assertTrue(cooldowns.tryAcquire(List.of("a", "b"), 5000, 1).isEmpty());
        assertEquals(0, cooldowns.remaining(List.of("b"), 1));
    }

    @Test
    void restoringNeverShortensACooldown() {
        CooldownManager cooldowns = new CooldownManager();
        cooldowns.restore(Map.of("a", 10_000L));
        cooldowns.restore(Map.of("a", 2_000L));
        assertEquals(10_000, cooldowns.remaining(List.of("a"), 0));
    }
}
