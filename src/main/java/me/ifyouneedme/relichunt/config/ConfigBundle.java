package me.ifyouneedme.relichunt.config;

import me.ifyouneedme.relichunt.model.AbilityDefinition;
import me.ifyouneedme.relichunt.model.Rarity;
import me.ifyouneedme.relichunt.model.RelicDefinition;

import java.util.Map;
import java.util.Optional;

/** Immutable snapshot of every configuration file; swapped atomically on reload. */
public record ConfigBundle(Settings settings, Map<String, Rarity> rarities,
                           Map<String, AbilityDefinition> abilities, Map<String, RelicDefinition> relics,
                           DiscoverySettings discovery, GuiSettings gui) {
    public Optional<RelicDefinition> relic(String id) {
        return Optional.ofNullable(relics.get(id));
    }

    public Optional<AbilityDefinition> abilityOf(RelicDefinition relic) {
        return Optional.ofNullable(abilities.get(relic.ability()));
    }
}
