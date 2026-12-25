package me.ifyouneedme.relichunt.config;

import java.util.UUID;

public record Point(String id, String world, int x, int y, int z, int radius, String relic, boolean global) {
    public boolean contains(String worldName, int px, int py, int pz) {
        if (!world.equals(worldName)) {
            return false;
        }
        long dx = px - x;
        long dy = py - y;
        long dz = pz - z;
        return dx * dx + dy * dy + dz * dz <= (long) radius * radius;
    }

    public String claimKey(UUID player) {
        return global ? "point:" + id : "point:" + id + ":" + player;
    }
}
