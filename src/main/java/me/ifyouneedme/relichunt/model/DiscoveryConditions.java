package me.ifyouneedme.relichunt.model;

import java.util.Set;

/** Empty sets mean "no restriction", except {@code sources}: no source means never rolled. */
public record DiscoveryConditions(Set<DiscoverySource> sources, Set<String> worlds, Set<String> biomes,
                                  Set<String> structures, int minY, int maxY, TimeCondition time,
                                  String permission, Set<String> requires) {
}
