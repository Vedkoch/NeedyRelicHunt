package me.ifyouneedme.relichunt.storage;

import java.util.UUID;

public record LeaderboardEntry(UUID player, String name, int unique, int total) {
}
