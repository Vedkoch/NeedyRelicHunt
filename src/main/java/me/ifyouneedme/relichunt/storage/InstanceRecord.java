package me.ifyouneedme.relichunt.storage;

import java.util.UUID;

/** One issued relic item. */
public record InstanceRecord(UUID id, String relic, UUID issuedTo, boolean delivered, boolean revoked) {
    public InstanceRecord asDelivered() {
        return new InstanceRecord(id, relic, issuedTo, true, revoked);
    }

    public InstanceRecord asRevoked() {
        return new InstanceRecord(id, relic, issuedTo, delivered, true);
    }
}
