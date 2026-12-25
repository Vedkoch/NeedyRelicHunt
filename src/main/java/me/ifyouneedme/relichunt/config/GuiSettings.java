package me.ifyouneedme.relichunt.config;

import java.util.List;

public record GuiSettings(String collectionTitle, UndiscoveredMode undiscoveredMode, String silhouetteMaterial,
                          String silhouetteName, List<String> silhouetteLore, String filler, String previous,
                          String next, String filter, String progress, String leaderboard, String editorTitle) {
    public enum UndiscoveredMode {
        HIDDEN, UNIDENTIFIED, RARITY, NAMED
    }
}
