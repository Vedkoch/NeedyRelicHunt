package me.ifyouneedme.relichunt.model;

public record TradeRules(boolean allowDrop, boolean allowStorage, boolean bound, boolean keepOnDeath) {
    public static final TradeRules OPEN = new TradeRules(true, true, false, false);
}
