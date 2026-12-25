package me.ifyouneedme.relichunt.storage;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;

/**
 * Blocking JDBC access over one connection. Not thread safe: confine it to a single thread
 * (see {@link AsyncStorage}). Ownership limits and one-time claims are enforced with conditional
 * writes inside a transaction, so they also hold when several servers share a MySQL database.
 */
public final class RelicStorage implements AutoCloseable {
    @FunctionalInterface
    private interface Work<T> {
        T run() throws SQLException;
    }

    private final String url;
    private final Properties properties;
    private final boolean mysql;
    private final String p;
    private Connection connection;
    private boolean inTransaction;

    private RelicStorage(String url, Properties properties, boolean mysql, String prefix) {
        this.url = url;
        this.properties = properties;
        this.mysql = mysql;
        this.p = prefix;
    }

    public static RelicStorage sqlite(String filePath, String prefix) {
        return new RelicStorage("jdbc:sqlite:" + filePath, new Properties(), false, prefix);
    }

    public static RelicStorage mysql(String host, int port, String database, String user, String password,
                                     boolean ssl, String prefix) {
        Properties properties = new Properties();
        properties.setProperty("user", user);
        properties.setProperty("password", password);
        properties.setProperty("useSSL", Boolean.toString(ssl));
        properties.setProperty("characterEncoding", "utf8");
        properties.setProperty("connectTimeout", "5000");
        properties.setProperty("socketTimeout", "10000");
        return new RelicStorage("jdbc:mysql://" + host + ":" + port + "/" + database, properties, true, prefix);
    }

    private Connection connection() throws SQLException {
        if (connection != null && !connection.isClosed() && (!mysql || connection.isValid(2))) {
            return connection;
        }
        close();
        try {
            Class.forName(mysql ? "com.mysql.cj.jdbc.Driver" : "org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("JDBC driver is not available", e);
        }
        connection = DriverManager.getConnection(url, properties);
        if (!mysql) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA journal_mode=WAL");
                statement.execute("PRAGMA busy_timeout=5000");
            }
        }
        return connection;
    }

    @Override
    public void close() throws SQLException {
        if (connection != null) {
            Connection old = connection;
            connection = null;
            old.close();
        }
    }

    // ---- schema ----------------------------------------------------------------------------

    public void migrate() throws SQLException {
        update("CREATE TABLE IF NOT EXISTS " + p + "schema_version (version INT NOT NULL PRIMARY KEY)");
        int current = queryInt("SELECT COALESCE(MAX(version), 0) FROM " + p + "schema_version");
        List<List<String>> migrations = migrations();
        if (current > migrations.size()) {
            throw new SQLException("Database schema " + current + " is newer than this plugin supports");
        }
        for (int version = current + 1; version <= migrations.size(); version++) {
            int target = version;
            transaction(() -> {
                for (String sql : migrations.get(target - 1)) {
                    try {
                        update(sql);
                    } catch (SQLException e) {
                        // MySQL commits DDL immediately; tolerate an index left by an interrupted run.
                        if (!String.valueOf(e.getMessage()).contains("Duplicate key name")) {
                            throw e;
                        }
                    }
                }
                update("INSERT INTO " + p + "schema_version (version) VALUES (?)", target);
                return null;
            });
        }
    }

    public int schemaVersion() throws SQLException {
        return queryInt("SELECT COALESCE(MAX(version), 0) FROM " + p + "schema_version");
    }

    private List<List<String>> migrations() {
        return List.of(
                List.of(
                        "CREATE TABLE IF NOT EXISTS " + p + "players (uuid VARCHAR(36) NOT NULL PRIMARY KEY, "
                                + "name VARCHAR(32) NOT NULL)",
                        "CREATE TABLE IF NOT EXISTS " + p + "discoveries (uuid VARCHAR(36) NOT NULL, "
                                + "relic_id VARCHAR(48) NOT NULL, first_discovered BIGINT NOT NULL, "
                                + "times INT NOT NULL, PRIMARY KEY (uuid, relic_id))",
                        "CREATE TABLE IF NOT EXISTS " + p + "instances (instance_id VARCHAR(36) NOT NULL "
                                + "PRIMARY KEY, relic_id VARCHAR(48) NOT NULL, issued_to VARCHAR(36) NOT NULL, "
                                + "source VARCHAR(32) NOT NULL, created_at BIGINT NOT NULL, "
                                + "delivered INT NOT NULL, revoked INT NOT NULL)",
                        "CREATE TABLE IF NOT EXISTS " + p + "relic_counters (relic_id VARCHAR(48) NOT NULL "
                                + "PRIMARY KEY, issued INT NOT NULL)",
                        "CREATE TABLE IF NOT EXISTS " + p + "player_counters (uuid VARCHAR(36) NOT NULL, "
                                + "relic_id VARCHAR(48) NOT NULL, owned INT NOT NULL, PRIMARY KEY (uuid, relic_id))",
                        "CREATE TABLE IF NOT EXISTS " + p + "claims (claim_key VARCHAR(191) NOT NULL PRIMARY KEY, "
                                + "uuid VARCHAR(36) NOT NULL, claimed_at BIGINT NOT NULL)",
                        "CREATE TABLE IF NOT EXISTS " + p + "cooldowns (cooldown_key VARCHAR(128) NOT NULL "
                                + "PRIMARY KEY, expires_at BIGINT NOT NULL)",
                        "CREATE TABLE IF NOT EXISTS " + p + "containers (world VARCHAR(100) NOT NULL, "
                                + "x INT NOT NULL, y INT NOT NULL, z INT NOT NULL, relic_id VARCHAR(48) NOT NULL, "
                                + "is_global INT NOT NULL, PRIMARY KEY (world, x, y, z))"),
                List.of("CREATE INDEX " + p + "idx_instances_owner ON " + p + "instances (issued_to)"));
    }

    // ---- players ---------------------------------------------------------------------------

    public void upsertPlayer(UUID player, String name) throws SQLException {
        transaction(() -> {
            if (update("UPDATE " + p + "players SET name = ? WHERE uuid = ?", name, player) == 0) {
                update(insertIgnore("players (uuid, name) VALUES (?, ?)"), player, name);
            }
            return null;
        });
    }

    public Optional<UUID> findPlayer(String name) throws SQLException {
        List<UUID> found = query("SELECT uuid FROM " + p + "players WHERE LOWER(name) = LOWER(?)",
                rs -> UUID.fromString(rs.getString(1)), name);
        return found.stream().findFirst();
    }

    // ---- issuing ---------------------------------------------------------------------------

    public IssueResult issue(IssueRequest request, long now) throws SQLException {
        Connection c = begin();
        boolean committed = false;
        try {
            IssueResult result = issueInTransaction(request, now);
            if (result.status() == IssueResult.Status.ISSUED) {
                c.commit();
                committed = true;
            }
            return result;
        } finally {
            end(c, committed);
        }
    }

    private IssueResult issueInTransaction(IssueRequest r, long now) throws SQLException {
        if (r.claimKey() != null && update(insertIgnore("claims (claim_key, uuid, claimed_at) VALUES (?, ?, ?)"),
                r.claimKey(), r.player(), now) == 0) {
            return IssueResult.refused(IssueResult.Status.ALREADY_CLAIMED);
        }
        update(insertIgnore("relic_counters (relic_id, issued) VALUES (?, 0)"), r.relic());
        int global = r.maxGlobal() > 0
                ? update("UPDATE " + p + "relic_counters SET issued = issued + 1 WHERE relic_id = ? AND issued < ?",
                r.relic(), r.maxGlobal())
                : update("UPDATE " + p + "relic_counters SET issued = issued + 1 WHERE relic_id = ?", r.relic());
        if (global == 0) {
            return IssueResult.refused(IssueResult.Status.LIMIT_GLOBAL);
        }
        update(insertIgnore("player_counters (uuid, relic_id, owned) VALUES (?, ?, 0)"), r.player(), r.relic());
        int own = r.maxPerPlayer() > 0
                ? update("UPDATE " + p + "player_counters SET owned = owned + 1 "
                + "WHERE uuid = ? AND relic_id = ? AND owned < ?", r.player(), r.relic(), r.maxPerPlayer())
                : update("UPDATE " + p + "player_counters SET owned = owned + 1 WHERE uuid = ? AND relic_id = ?",
                r.player(), r.relic());
        if (own == 0) {
            return IssueResult.refused(IssueResult.Status.LIMIT_PLAYER);
        }
        UUID id = UUID.randomUUID();
        update("INSERT INTO " + p + "instances (instance_id, relic_id, issued_to, source, created_at, delivered, "
                + "revoked) VALUES (?, ?, ?, ?, ?, 0, 0)", id, r.relic(), r.player(), r.source(), now);
        boolean first = false;
        if (r.recordDiscovery() && update("UPDATE " + p + "discoveries SET times = times + 1 "
                + "WHERE uuid = ? AND relic_id = ?", r.player(), r.relic()) == 0) {
            update("INSERT INTO " + p + "discoveries (uuid, relic_id, first_discovered, times) VALUES (?, ?, ?, 1)",
                    r.player(), r.relic(), now);
            first = true;
        }
        return new IssueResult(IssueResult.Status.ISSUED,
                new InstanceRecord(id, r.relic(), r.player(), false, false), first);
    }

    public void markDelivered(UUID instance) throws SQLException {
        update("UPDATE " + p + "instances SET delivered = 1 WHERE instance_id = ?", instance);
    }

    public List<InstanceRecord> loadInstances() throws SQLException {
        return query(selectInstances(), RelicStorage::instance);
    }

    public List<InstanceRecord> findInstances(Collection<UUID> ids) throws SQLException {
        List<InstanceRecord> result = new ArrayList<>();
        for (UUID id : ids) {
            result.addAll(query(selectInstances() + " WHERE instance_id = ?", RelicStorage::instance, id));
        }
        return result;
    }

    public List<InstanceRecord> pendingInstances(UUID player) throws SQLException {
        return query(selectInstances() + " WHERE issued_to = ? AND delivered = 0 AND revoked = 0",
                RelicStorage::instance, player);
    }

    private String selectInstances() {
        return "SELECT instance_id, relic_id, issued_to, delivered, revoked FROM " + p + "instances";
    }

    private static InstanceRecord instance(ResultSet rs) throws SQLException {
        return new InstanceRecord(UUID.fromString(rs.getString(1)), rs.getString(2),
                UUID.fromString(rs.getString(3)), rs.getInt(4) != 0, rs.getInt(5) != 0);
    }

    // ---- revocation ------------------------------------------------------------------------

    /** Revokes relics originally issued to a player. @param relic null for all of them */
    public List<UUID> revoke(UUID player, String relic) throws SQLException {
        return transaction(() -> revokeInTransaction(player, relic));
    }

    /** Clears a player's collection and claims and revokes every relic issued to them. */
    public List<UUID> reset(UUID player) throws SQLException {
        return transaction(() -> {
            List<UUID> revoked = revokeInTransaction(player, null);
            update("DELETE FROM " + p + "discoveries WHERE uuid = ?", player);
            update("DELETE FROM " + p + "claims WHERE uuid = ?", player);
            update("DELETE FROM " + p + "player_counters WHERE uuid = ?", player);
            return revoked;
        });
    }

    private List<UUID> revokeInTransaction(UUID player, String relic) throws SQLException {
        String sql = selectInstances() + " WHERE issued_to = ? AND revoked = 0";
        List<InstanceRecord> records = relic == null
                ? query(sql, RelicStorage::instance, player)
                : query(sql + " AND relic_id = ?", RelicStorage::instance, player, relic);
        List<UUID> ids = new ArrayList<>();
        for (InstanceRecord record : records) {
            if (update("UPDATE " + p + "instances SET revoked = 1 WHERE instance_id = ? AND revoked = 0",
                    record.id()) == 0) {
                continue;
            }
            update("UPDATE " + p + "relic_counters SET issued = issued - 1 WHERE relic_id = ? AND issued > 0",
                    record.relic());
            update("UPDATE " + p + "player_counters SET owned = owned - 1 "
                    + "WHERE uuid = ? AND relic_id = ? AND owned > 0", player, record.relic());
            ids.add(record.id());
        }
        return ids;
    }

    // ---- statistics ------------------------------------------------------------------------

    public Map<String, DiscoveryRecord> discoveries(UUID player) throws SQLException {
        Map<String, DiscoveryRecord> result = new LinkedHashMap<>();
        for (DiscoveryRecord record : query("SELECT relic_id, first_discovered, times FROM " + p
                        + "discoveries WHERE uuid = ? ORDER BY first_discovered",
                rs -> new DiscoveryRecord(rs.getString(1), rs.getLong(2), rs.getInt(3)), player)) {
            result.put(record.relic(), record);
        }
        return result;
    }

    public RelicStats relicStats(String relic) throws SQLException {
        int[] totals = query("SELECT COALESCE(SUM(times), 0), COUNT(*) FROM " + p
                + "discoveries WHERE relic_id = ?", rs -> new int[]{rs.getInt(1), rs.getInt(2)}, relic).getFirst();
        List<Map.Entry<Long, String>> first = query("SELECT d.first_discovered, pl.name FROM " + p
                        + "discoveries d LEFT JOIN " + p + "players pl ON pl.uuid = d.uuid WHERE d.relic_id = ? "
                        + "ORDER BY d.first_discovered LIMIT 1",
                rs -> Map.entry(rs.getLong(1), String.valueOf(rs.getString(2))), relic);
        int active = queryInt("SELECT COUNT(*) FROM " + p + "instances WHERE relic_id = ? AND revoked = 0", relic);
        return new RelicStats(relic, totals[0], totals[1], first.isEmpty() ? 0 : first.getFirst().getKey(),
                first.isEmpty() ? null : first.getFirst().getValue(), active);
    }

    /** Ranked by distinct relics; ties go to whoever reached that number first. */
    public List<LeaderboardEntry> leaderboard(Collection<String> relics, int limit) throws SQLException {
        if (relics.isEmpty()) {
            return List.of();
        }
        String marks = String.join(",", relics.stream().map(id -> "?").toList());
        List<Object> args = new ArrayList<>(relics);
        args.add(limit);
        return query("SELECT d.uuid, pl.name, COUNT(*) AS unique_count, SUM(d.times) AS total_count, "
                        + "MAX(d.first_discovered) AS reached FROM " + p + "discoveries d LEFT JOIN " + p
                        + "players pl ON pl.uuid = d.uuid WHERE d.relic_id IN (" + marks + ") "
                        + "GROUP BY d.uuid, pl.name ORDER BY unique_count DESC, reached ASC LIMIT ?",
                rs -> new LeaderboardEntry(UUID.fromString(rs.getString(1)),
                        rs.getString(2) == null ? "unknown" : rs.getString(2), rs.getInt(3), rs.getInt(4)),
                args.toArray());
    }

    // ---- cooldowns -------------------------------------------------------------------------

    public void saveCooldowns(Map<String, Long> cooldowns) throws SQLException {
        transaction(() -> {
            for (var entry : cooldowns.entrySet()) {
                if (update("UPDATE " + p + "cooldowns SET expires_at = ? WHERE cooldown_key = ?",
                        entry.getValue(), entry.getKey()) == 0) {
                    update(insertIgnore("cooldowns (cooldown_key, expires_at) VALUES (?, ?)"),
                            entry.getKey(), entry.getValue());
                }
            }
            return null;
        });
    }

    /** Deletes expired rows and returns the rest. */
    public Map<String, Long> loadCooldowns(long now) throws SQLException {
        update("DELETE FROM " + p + "cooldowns WHERE expires_at <= ?", now);
        Map<String, Long> result = new HashMap<>();
        for (var entry : query("SELECT cooldown_key, expires_at FROM " + p + "cooldowns",
                rs -> Map.entry(rs.getString(1), rs.getLong(2)))) {
            result.put(entry.getKey(), entry.getValue());
        }
        return result;
    }

    // ---- containers ------------------------------------------------------------------------

    public List<ContainerRecord> containers() throws SQLException {
        return query("SELECT world, x, y, z, relic_id, is_global FROM " + p + "containers",
                rs -> new ContainerRecord(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4),
                        rs.getString(5), rs.getInt(6) != 0));
    }

    public void saveContainer(ContainerRecord r) throws SQLException {
        transaction(() -> {
            deleteContainer(r.world(), r.x(), r.y(), r.z());
            update("INSERT INTO " + p + "containers (world, x, y, z, relic_id, is_global) VALUES (?, ?, ?, ?, ?, ?)",
                    r.world(), r.x(), r.y(), r.z(), r.relic(), r.global() ? 1 : 0);
            return null;
        });
    }

    public void deleteContainer(String world, int x, int y, int z) throws SQLException {
        update("DELETE FROM " + p + "containers WHERE world = ? AND x = ? AND y = ? AND z = ?", world, x, y, z);
    }

    // ---- helpers ---------------------------------------------------------------------------

    private String insertIgnore(String rest) {
        return (mysql ? "INSERT IGNORE INTO " : "INSERT OR IGNORE INTO ") + p + rest;
    }

    private <T> T transaction(Work<T> work) throws SQLException {
        Connection c = begin();
        boolean committed = false;
        try {
            T result = work.run();
            c.commit();
            committed = true;
            return result;
        } finally {
            end(c, committed);
        }
    }

    private Connection begin() throws SQLException {
        Connection c = connection();
        c.setAutoCommit(false);
        inTransaction = true;
        return c;
    }

    private void end(Connection c, boolean committed) throws SQLException {
        inTransaction = false;
        try {
            if (!committed) {
                c.rollback();
            }
        } finally {
            c.setAutoCommit(true);
        }
    }

    private PreparedStatement prepare(String sql, Object... args) throws SQLException {
        // Inside a transaction the connection must never be silently replaced.
        Connection c = inTransaction ? connection : connection();
        PreparedStatement statement = c.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) {
            Object value = args[i];
            statement.setObject(i + 1, value instanceof UUID uuid ? uuid.toString() : value);
        }
        return statement;
    }

    private int update(String sql, Object... args) throws SQLException {
        try (PreparedStatement statement = prepare(sql, args)) {
            return statement.executeUpdate();
        }
    }

    @FunctionalInterface
    private interface RowMapper<T> {
        T map(ResultSet rs) throws SQLException;
    }

    private <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) throws SQLException {
        try (PreparedStatement statement = prepare(sql, args); ResultSet rs = statement.executeQuery()) {
            List<T> result = new ArrayList<>();
            while (rs.next()) {
                result.add(mapper.map(rs));
            }
            return result;
        }
    }

    private int queryInt(String sql, Object... args) throws SQLException {
        return query(sql, rs -> rs.getInt(1), args).getFirst();
    }
}
