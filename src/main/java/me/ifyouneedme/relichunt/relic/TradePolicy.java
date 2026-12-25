package me.ifyouneedme.relichunt.relic;

import me.ifyouneedme.relichunt.model.TradeRules;

import java.util.UUID;

public final class TradePolicy {
    private TradePolicy() {
    }

    /** Bound relics may only be used or picked up by the player they were issued to. */
    public static boolean mayHold(TradeRules rules, UUID issuedTo, UUID player) {
        return !rules.bound() || issuedTo.equals(player);
    }
}
