package me.ifyouneedme.relichunt.storage;

/** @param firstBy null and {@code firstAt} 0 when never discovered */
public record RelicStats(String relic, int total, int players, long firstAt, String firstBy, int active) {
}
