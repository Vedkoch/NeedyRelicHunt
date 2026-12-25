package me.ifyouneedme.relichunt.config;

import java.util.Set;

public record Zone(String id, String world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                   double chance, int intervalSeconds, Set<String> relics, boolean oncePerPlayer) {
    public boolean contains(String worldName, int x, int y, int z) {
        return world.equals(worldName) && x >= minX && x <= maxX && y >= minY && y <= maxY
                && z >= minZ && z <= maxZ;
    }
}
