package me.ifyouneedme.relichunt.discovery;

import me.ifyouneedme.relichunt.model.DiscoveryConditions;
import me.ifyouneedme.relichunt.model.DiscoverySource;
import me.ifyouneedme.relichunt.model.Rarity;
import me.ifyouneedme.relichunt.model.RelicDefinition;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.random.RandomGenerator;

/** Pure selection logic: roll the chance, then a rarity by weight, then a relic of that rarity. */
public final class DiscoveryEngine {
    private DiscoveryEngine() {
    }

    public static boolean matches(RelicDefinition relic, DiscoveryContext context) {
        DiscoveryConditions c = relic.discovery();
        return (c.worlds().isEmpty() || c.worlds().contains(context.world()))
                && (c.biomes().isEmpty() || c.biomes().contains(context.biome()))
                && (c.structures().isEmpty() || c.structures().stream().anyMatch(context.structures()::contains))
                && context.y() >= c.minY() && context.y() <= c.maxY()
                && c.time().matches(context.worldTime())
                && (c.permission().isEmpty() || context.permission().test(c.permission()))
                && context.discovered().containsAll(c.requires());
    }

    public static List<RelicDefinition> eligible(Collection<RelicDefinition> relics, DiscoverySource source,
                                                 DiscoveryContext context, Predicate<RelicDefinition> available) {
        return relics.stream()
                .filter(RelicDefinition::enabled)
                .filter(r -> r.discovery().sources().contains(source))
                .filter(r -> matches(r, context))
                .filter(available)
                .toList();
    }

    public static Optional<RelicDefinition> roll(List<RelicDefinition> eligible, Map<String, Rarity> rarities,
                                                 double chance, RandomGenerator random) {
        if (eligible.isEmpty() || random.nextDouble() >= chance) {
            return Optional.empty();
        }
        Map<String, List<RelicDefinition>> byRarity = new LinkedHashMap<>();
        for (RelicDefinition relic : eligible) {
            if (rarities.containsKey(relic.rarity())) {
                byRarity.computeIfAbsent(relic.rarity(), key -> new ArrayList<>()).add(relic);
            }
        }
        if (byRarity.isEmpty()) {
            return Optional.empty();
        }
        String rarity = weighted(List.copyOf(byRarity.keySet()), id -> rarities.get(id).weight(), random);
        return Optional.of(weighted(byRarity.get(rarity), RelicDefinition::weight, random));
    }

    private static <T> T weighted(List<T> options, ToDoubleFunction<T> weight, RandomGenerator random) {
        double total = options.stream().mapToDouble(weight).sum();
        double pick = random.nextDouble() * total;
        for (T option : options) {
            pick -= weight.applyAsDouble(option);
            if (pick < 0) {
                return option;
            }
        }
        return options.getLast();
    }
}
