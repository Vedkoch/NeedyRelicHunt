package me.ifyouneedme.relichunt.config;

public record Settings(StorageSettings storage, boolean announcements, boolean announceFirstOnly,
                       int maxParticles, int heldEffectCooldownSeconds, boolean removeInvalidItems,
                       Balance balance, boolean giveCountsAsDiscovery, int leaderboardSize) {

    public record StorageSettings(String type, String tablePrefix, String sqliteFile, String host, int port,
                                  String database, String username, String password, boolean useSsl) {
        public boolean mysql() {
            return type.equals("mysql");
        }
    }

    public record Balance(int maxAmplifier, int maxDurationSeconds, int minCooldownSeconds,
                          double maxDashStrength, double maxEmberRadius) {
    }
}
