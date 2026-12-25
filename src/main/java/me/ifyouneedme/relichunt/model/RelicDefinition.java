package me.ifyouneedme.relichunt.model;

import java.util.List;

/**
 * @param customModelData null when unset
 * @param itemModel       empty when unset
 * @param ability         ability id, empty when the relic has none
 * @param weight          relative weight among relics of the same rarity
 */
public record RelicDefinition(String id, boolean enabled, String name, List<String> lore, String material,
                              Integer customModelData, String itemModel, String rarity, String ability,
                              double weight, int maxPerPlayer, int maxGlobal, TradeRules trade,
                              boolean glow, ParticleSpec particles, SoundSpec sound,
                              DiscoveryConditions discovery) {
}
