package me.ifyouneedme.relichunt.storage;

import java.util.UUID;

public record ContainerRecord(String world, int x, int y, int z, String relic, boolean global) {
    public String position() {
        return position(world, x, y, z);
    }

    public static String position(String world, int x, int y, int z) {
        return world + ";" + x + ";" + y + ";" + z;
    }

    /** The relic id is part of the key, so re-using a block for another relic starts fresh. */
    public String claimKey(UUID player) {
        String key = "box:" + Integer.toHexString(world.hashCode()) + ":" + x + ":" + y + ":" + z + ":" + relic;
        return global ? key : key + ":" + player;
    }
}
