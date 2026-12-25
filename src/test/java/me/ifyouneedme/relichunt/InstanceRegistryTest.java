package me.ifyouneedme.relichunt;

import me.ifyouneedme.relichunt.model.TradeRules;
import me.ifyouneedme.relichunt.relic.InstanceRegistry;
import me.ifyouneedme.relichunt.relic.TradePolicy;
import me.ifyouneedme.relichunt.storage.InstanceRecord;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstanceRegistryTest {
    private final InstanceRegistry registry = new InstanceRegistry();
    private final UUID owner = UUID.randomUUID();
    private final InstanceRecord record = new InstanceRecord(UUID.randomUUID(), "relic", owner, false, false);

    @Test
    void secondCopyIsADuplicate() {
        registry.put(record);
        Set<UUID> seen = new HashSet<>();
        assertEquals(InstanceRegistry.Verdict.VALID, registry.checkUnique(record.id(), "relic", seen));
        assertEquals(InstanceRegistry.Verdict.DUPLICATE, registry.checkUnique(record.id(), "relic", seen));
    }

    @Test
    void forgedAndRenamedItemsAreRejected() {
        registry.put(record);
        assertEquals(InstanceRegistry.Verdict.UNKNOWN, registry.check(UUID.randomUUID(), "relic"));
        assertEquals(InstanceRegistry.Verdict.MISMATCH, registry.check(record.id(), "better_relic"));
    }

    @Test
    void revocationSticksAndCountsStayCorrect() {
        registry.put(record);
        registry.put(record.asDelivered());
        assertEquals(1, registry.activeCount("relic"));
        assertEquals(1, registry.activeCount("relic", owner));
        registry.revoke(List.of(record.id()));
        registry.put(record);
        assertEquals(InstanceRegistry.Verdict.REVOKED, registry.check(record.id(), "relic"));
        assertEquals(0, registry.activeCount("relic"));
        assertEquals(0, registry.activeCount("relic", owner));
    }

    @Test
    void boundRelicsOnlyServeTheirOwner() {
        TradeRules bound = new TradeRules(false, false, true, true);
        assertTrue(TradePolicy.mayHold(bound, owner, owner));
        assertFalse(TradePolicy.mayHold(bound, owner, UUID.randomUUID()));
        assertTrue(TradePolicy.mayHold(TradeRules.OPEN, owner, UUID.randomUUID()));
    }
}
