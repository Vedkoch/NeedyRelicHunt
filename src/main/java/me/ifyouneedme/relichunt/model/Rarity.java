package me.ifyouneedme.relichunt.model;

/**
 * @param order higher means rarer
 * @param sound may be null
 */
public record Rarity(String id, String name, double weight, int order, boolean announce, SoundSpec sound) {
}
