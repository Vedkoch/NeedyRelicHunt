package me.ifyouneedme.relichunt.storage;

/** @param instance null unless {@code status == ISSUED} */
public record IssueResult(Status status, InstanceRecord instance, boolean firstDiscovery) {
    public enum Status {
        ISSUED, ALREADY_CLAIMED, LIMIT_PLAYER, LIMIT_GLOBAL
    }

    static IssueResult refused(Status status) {
        return new IssueResult(status, null, false);
    }
}
