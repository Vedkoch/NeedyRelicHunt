package me.ifyouneedme.relichunt.discovery;

import java.util.Set;
import java.util.function.Predicate;

/** Everything about a player's situation that discovery conditions can look at. */
public record DiscoveryContext(String world, int y, String biome, Set<String> structures, long worldTime,
                               Predicate<String> permission, Set<String> discovered) {
}
