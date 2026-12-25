package me.ifyouneedme.relichunt;

import me.ifyouneedme.relichunt.storage.AsyncStorage;
import me.ifyouneedme.relichunt.storage.ContainerRecord;
import me.ifyouneedme.relichunt.storage.IssueRequest;
import me.ifyouneedme.relichunt.storage.IssueResult;
import me.ifyouneedme.relichunt.storage.RelicStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs against a real SQLite file. */
class RelicStorageTest {
    @TempDir
    Path directory;

    private RelicStorage storage;
    private final UUID alex = UUID.randomUUID();
    private final UUID steve = UUID.randomUUID();

    private RelicStorage open() throws SQLException {
        RelicStorage opened = RelicStorage.sqlite(directory.resolve("test.db").toString(), "rh_");
        opened.migrate();
        return opened;
    }

    @BeforeEach
    void setUp() throws SQLException {
        storage = open();
    }

    @AfterEach
    void tearDown() throws SQLException {
        storage.close();
    }

    private IssueResult issue(UUID player, String relic, int perPlayer, int global, String claim)
            throws SQLException {
        return storage.issue(new IssueRequest(player, relic, perPlayer, global, claim, "TEST", true), 1000);
    }

    @Test
    void migrationsAreRepeatable() throws SQLException {
        storage.migrate();
        assertEquals(2, storage.schemaVersion());
    }

    @Test
    void dataSurvivesReopening() throws SQLException {
        storage.upsertPlayer(alex, "Alex");
        UUID instance = issue(alex, "relic", 1, 0, null).instance().id();
        storage.saveCooldowns(Map.of("p:test", 5000L));
        storage.close();
        storage = open();
        assertEquals(1, storage.discoveries(alex).get("relic").times());
        assertEquals(instance, storage.pendingInstances(alex).getFirst().id());
        assertEquals(alex, storage.findPlayer("alex").orElseThrow());
        assertEquals(5000L, storage.loadCooldowns(1000).get("p:test"));
        storage.markDelivered(instance);
        assertTrue(storage.pendingInstances(alex).isEmpty());
        assertTrue(storage.loadCooldowns(6000).isEmpty());
    }

    @Test
    void playerAndGlobalLimitsHold() throws SQLException {
        assertEquals(IssueResult.Status.ISSUED, issue(alex, "relic", 1, 1, null).status());
        assertEquals(IssueResult.Status.LIMIT_GLOBAL, issue(steve, "relic", 1, 1, null).status());
        assertEquals(IssueResult.Status.ISSUED, issue(alex, "other", 1, 0, null).status());
        assertEquals(IssueResult.Status.LIMIT_PLAYER, issue(alex, "other", 1, 0, null).status());
        assertEquals(2, storage.loadInstances().size());
    }

    @Test
    void aClaimWorksOnce() throws SQLException {
        assertEquals(IssueResult.Status.ISSUED, issue(alex, "relic", 0, 0, "box:1").status());
        assertEquals(IssueResult.Status.ALREADY_CLAIMED, issue(steve, "relic", 0, 0, "box:1").status());
        assertEquals(1, storage.loadInstances().size());
    }

    @Test
    void refusedIssueRollsEverythingBack() throws SQLException {
        issue(alex, "relic", 1, 5, null);
        assertEquals(IssueResult.Status.LIMIT_PLAYER, issue(alex, "relic", 1, 2, "claim").status());
        // Neither the claim nor a global slot may have been used up.
        assertEquals(IssueResult.Status.ISSUED, issue(steve, "relic", 1, 2, "claim").status());
    }

    @Test
    void firstDiscoveryIsFlaggedOnce() throws SQLException {
        assertTrue(issue(alex, "relic", 0, 0, null).firstDiscovery());
        assertTrue(!issue(alex, "relic", 0, 0, null).firstDiscovery());
        assertEquals(2, storage.discoveries(alex).get("relic").times());
    }

    @Test
    void revokeFreesTheLimitButKeepsProgress() throws SQLException {
        UUID instance = issue(alex, "relic", 1, 1, null).instance().id();
        assertEquals(List.of(instance), storage.revoke(alex, "relic"));
        assertEquals(1, storage.discoveries(alex).size());
        assertEquals(IssueResult.Status.ISSUED, issue(steve, "relic", 1, 1, null).status());
        assertTrue(storage.revoke(alex, null).isEmpty());
    }

    @Test
    void resetClearsOnlyThatPlayer() throws SQLException {
        issue(alex, "relic", 1, 0, "alex-claim");
        issue(steve, "relic", 1, 0, "steve-claim");
        assertEquals(1, storage.reset(alex).size());
        assertTrue(storage.discoveries(alex).isEmpty());
        assertEquals(1, storage.discoveries(steve).size());
        assertEquals(IssueResult.Status.ISSUED, issue(alex, "relic", 1, 0, "alex-claim").status());
    }

    @Test
    void statisticsAndLeaderboard() throws SQLException {
        storage.upsertPlayer(alex, "Alex");
        storage.upsertPlayer(steve, "Steve");
        issue(alex, "one", 0, 0, null);
        issue(steve, "one", 0, 0, null);
        issue(steve, "two", 0, 0, null);
        var board = storage.leaderboard(List.of("one", "two"), 10);
        assertEquals("Steve", board.getFirst().name());
        assertEquals(2, board.getFirst().unique());
        var stats = storage.relicStats("one");
        assertEquals(2, stats.total());
        assertEquals(2, stats.players());
        assertEquals(2, stats.active());
        assertNotNull(stats.firstBy());
    }

    @Test
    void containersCanBeReplacedAndRemoved() throws SQLException {
        storage.saveContainer(new ContainerRecord("world", 1, 2, 3, "one", false));
        storage.saveContainer(new ContainerRecord("world", 1, 2, 3, "two", true));
        assertEquals(List.of(new ContainerRecord("world", 1, 2, 3, "two", true)), storage.containers());
        storage.deleteContainer("world", 1, 2, 3);
        assertTrue(storage.containers().isEmpty());
    }

    @Test
    void concurrentRequestsCannotExceedALimit() throws Exception {
        RelicStorage separate = RelicStorage.sqlite(directory.resolve("async.db").toString(), "rh_");
        separate.migrate();
        try (AsyncStorage async = new AsyncStorage(separate, Logger.getAnonymousLogger())) {
            var requests = java.util.stream.IntStream.range(0, 20)
                    .mapToObj(i -> async.query(db -> db.issue(new IssueRequest(UUID.randomUUID(), "relic", 1, 3,
                            null, "TEST", true), i)))
                    .toList();
            int issued = 0;
            for (var request : requests) {
                if (request.get(10, TimeUnit.SECONDS).status() == IssueResult.Status.ISSUED) {
                    issued++;
                }
            }
            assertEquals(3, issued);
        }
    }
}
