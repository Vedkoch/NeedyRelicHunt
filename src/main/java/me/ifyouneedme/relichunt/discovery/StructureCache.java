package me.ifyouneedme.relichunt.discovery;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.generator.structure.GeneratedStructure;
import org.bukkit.generator.structure.Structure;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Remembers which structures touch a chunk, so each chunk is asked once. Only chunks that are
 * already loaded are queried.
 */
final class StructureCache {
    private static final int LIMIT = 4096;

    private record Key(UUID world, int x, int z) {
    }

    private record Found(String key, BoundingBox box) {
    }

    private final Map<Key, List<Found>> cache = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, List<Found>> eldest) {
            return size() > LIMIT;
        }
    };

    Set<String> at(Location location) {
        World world = location.getWorld();
        int chunkX = location.getBlockX() >> 4;
        int chunkZ = location.getBlockZ() >> 4;
        if (!world.isChunkLoaded(chunkX, chunkZ)) {
            return Set.of();
        }
        List<Found> found = cache.computeIfAbsent(new Key(world.getUID(), chunkX, chunkZ),
                key -> read(world, chunkX, chunkZ));
        Set<String> result = new HashSet<>();
        for (Found structure : found) {
            if (structure.box().contains(location.getX(), location.getY(), location.getZ())) {
                result.add(structure.key());
            }
        }
        return result;
    }

    private static List<Found> read(World world, int chunkX, int chunkZ) {
        var registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.STRUCTURE);
        List<Found> result = new ArrayList<>();
        for (GeneratedStructure generated : world.getStructures(chunkX, chunkZ)) {
            Structure structure = generated.getStructure();
            NamespacedKey key = registry.getKey(structure);
            if (key != null) {
                result.add(new Found(key.toString(), generated.getBoundingBox()));
            }
        }
        return result;
    }
}
