package me.ifyouneedme.relichunt;

import me.ifyouneedme.relichunt.config.ConfigBundle;
import me.ifyouneedme.relichunt.discovery.DiscoveryContext;
import me.ifyouneedme.relichunt.discovery.DiscoveryEngine;
import me.ifyouneedme.relichunt.model.DiscoverySource;
import me.ifyouneedme.relichunt.model.RelicDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscoveryEngineTest {
    private final ConfigBundle bundle = new Fixtures().load().bundle();

    private static DiscoveryContext context(String world, int y, String biome, Set<String> structures,
                                            long time, Set<String> discovered) {
        return new DiscoveryContext(world, y, biome, structures, time, permission -> true, discovered);
    }

    private List<String> eligible(DiscoverySource source, DiscoveryContext context) {
        return DiscoveryEngine.eligible(bundle.relics().values(), source, context, relic -> true)
                .stream().map(RelicDefinition::id).toList();
    }

    @Test
    void conditionsFilterByWorldBiomeAndHeight() {
        var ocean = context("world", 80, "minecraft:ocean", Set.of(), 1000, Set.of());
        assertEquals(List.of("tidecaller_pearl", "zephyr_feather", "cartographers_lens"),
                eligible(DiscoverySource.EXPLORATION, ocean));
        var nether = context("world_nether", 40, "minecraft:nether_wastes", Set.of(), 1000, Set.of());
        assertEquals(List.of("cartographers_lens", "cinder_heart"),
                eligible(DiscoverySource.EXPLORATION, nether));
    }

    @Test
    void structureRelicsNeedAMatchingStructure() {
        var none = context("world", 20, "minecraft:plains", Set.of(), 1000, Set.of());
        assertTrue(!eligible(DiscoverySource.STRUCTURE, none).contains("wardens_keystone"));
        var inside = context("world", 20, "minecraft:plains", Set.of("minecraft:stronghold"), 1000, Set.of());
        assertTrue(eligible(DiscoverySource.STRUCTURE, inside).contains("wardens_keystone"));
    }

    @Test
    void prerequisitesAndNightAreEnforced() {
        Set<String> found = Set.of("cartographers_lens", "wardens_keystone");
        assertTrue(!eligible(DiscoverySource.EXPLORATION,
                context("world", 64, "minecraft:plains", Set.of(), 18000, Set.of())).contains("first_star"));
        assertTrue(!eligible(DiscoverySource.EXPLORATION,
                context("world", 64, "minecraft:plains", Set.of(), 1000, found)).contains("first_star"));
        assertTrue(eligible(DiscoverySource.EXPLORATION,
                context("world", 64, "minecraft:plains", Set.of(), 18000, found)).contains("first_star"));
    }

    @Test
    void unavailableRelicsAreExcluded() {
        var context = context("world", 80, "minecraft:ocean", Set.of(), 1000, Set.of());
        assertTrue(DiscoveryEngine.eligible(bundle.relics().values(), DiscoverySource.EXPLORATION, context,
                relic -> false).isEmpty());
    }

    @Test
    void chanceBoundsTheRoll() {
        List<RelicDefinition> all = List.copyOf(bundle.relics().values());
        Random random = new Random(1);
        for (int i = 0; i < 200; i++) {
            assertTrue(DiscoveryEngine.roll(all, bundle.rarities(), 0, random).isEmpty());
            assertTrue(DiscoveryEngine.roll(all, bundle.rarities(), 1, random).isPresent());
        }
        assertTrue(DiscoveryEngine.roll(List.of(), bundle.rarities(), 1, random).isEmpty());
    }

    @Test
    void rarityWeightsDriveFrequency() {
        List<RelicDefinition> pool = List.of(bundle.relics().get("zephyr_feather"),
                bundle.relics().get("first_star"));
        Random random = new Random(42);
        int common = 0;
        int rolls = 20_000;
        for (int i = 0; i < rolls; i++) {
            if (DiscoveryEngine.roll(pool, bundle.rarities(), 1, random).orElseThrow()
                    .id().equals("zephyr_feather")) {
                common++;
            }
        }
        // Expected share is 50 / 50.6.
        assertEquals(50 / 50.6, common / (double) rolls, 0.005);
    }
}
