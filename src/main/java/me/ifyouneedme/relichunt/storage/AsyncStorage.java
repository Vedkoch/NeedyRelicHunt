package me.ifyouneedme.relichunt.storage;

import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Runs all database work, in submission order, on one dedicated thread. */
public final class AsyncStorage implements AutoCloseable {
    @FunctionalInterface
    public interface Query<T> {
        T apply(RelicStorage storage) throws SQLException;
    }

    @FunctionalInterface
    public interface Command {
        void apply(RelicStorage storage) throws SQLException;
    }

    private final RelicStorage storage;
    private final Logger logger;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "NeedyRelicHunt-Database");
        thread.setDaemon(true);
        return thread;
    });

    public AsyncStorage(RelicStorage storage, Logger logger) {
        this.storage = storage;
        this.logger = logger;
    }

    public <T> CompletableFuture<T> query(Query<T> query) {
        CompletableFuture<T> future = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                try {
                    future.complete(query.apply(storage));
                } catch (Throwable e) {
                    logger.log(Level.SEVERE, "Database operation failed", e);
                    future.completeExceptionally(e);
                }
            });
        } catch (RejectedExecutionException e) {
            future.completeExceptionally(e);
        }
        return future;
    }

    public CompletableFuture<Void> run(Command command) {
        return query(s -> {
            command.apply(s);
            return null;
        });
    }

    /** Finishes queued writes, then closes the connection. */
    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(15, TimeUnit.SECONDS)) {
                logger.severe("Database queue did not drain in time");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        try {
            storage.close();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Could not close the database", e);
        }
    }
}
