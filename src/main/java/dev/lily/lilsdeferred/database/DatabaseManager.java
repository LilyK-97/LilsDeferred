package dev.lily.lilsdeferred.database;

import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class DatabaseManager {

    private static final long SHUTDOWN_TIMEOUT_SECONDS = 10;

    private final JavaPlugin plugin;
    private final Path databasePath;
    private final int busyTimeoutMillis;

    private final ExecutorService executor;

    private final AtomicBoolean started = new AtomicBoolean(false);

    private final AtomicBoolean acceptingTasks = new AtomicBoolean(false);

    private Connection connection;

    public DatabaseManager(JavaPlugin plugin, Path databasePath, int busyTimeoutMillis) {
        this.plugin = plugin;
        this.databasePath = databasePath;
        this.busyTimeoutMillis = busyTimeoutMillis;

        this.executor = Executors.newSingleThreadExecutor(runnable -> {

            Thread thread = new Thread(runnable, "LilsDeferred-Database");

            thread.setDaemon(true);

            return thread;
        });
    }

    public CompletableFuture<Void> start() {

        if (!started.compareAndSet(false, true)) {
            return CompletableFuture.failedFuture(new IllegalStateException("DatabaseManager has already been started."));
        }

        return CompletableFuture.runAsync(() -> {

            try {

                initialiseDatabase();

                acceptingTasks.set(true);

            } catch (Exception exception) {

                throw new CompletionException("Failed to initialise SQLite database.", exception);
            }

        }, executor);
    }

    public <T> CompletableFuture<T> supply(DatabaseFunction<T> operation) {

        if (!acceptingTasks.get()) {
            return CompletableFuture.failedFuture(new IllegalStateException("Database is not accepting tasks."));
        }

        return CompletableFuture.supplyAsync(() -> {

            try {

                return operation.apply(requireConnection());

            } catch (SQLException exception) {

                throw new CompletionException(exception);
            }

        }, executor);
    }

    public CompletableFuture<Void> run(DatabaseConsumer operation) {

        return supply(connection -> {

            operation.accept(connection);

            return null;
        });
    }

    public <T> CompletableFuture<T> transaction(DatabaseFunction<T> operation) {

        return supply(connection -> {

            boolean originalAutoCommit = connection.getAutoCommit();

            connection.setAutoCommit(false);

            try {

                T result = operation.apply(connection);

                connection.commit();

                return result;

            } catch (SQLException | RuntimeException exception) {

                try {
                    connection.rollback();
                } catch (SQLException rollbackException) {
                    exception.addSuppressed(rollbackException);
                }

                throw exception;

            } finally {

                connection.setAutoCommit(originalAutoCommit);
            }
        });
    }

    public boolean isReady() {
        return acceptingTasks.get();
    }

    public Path getDatabasePath() {
        return databasePath;
    }

    public void close() {

        acceptingTasks.set(false);

        if (!started.get()) {
            executor.shutdownNow();
            return;
        }

        CompletableFuture<Void> closeFuture = CompletableFuture.runAsync(this::closeConnection, executor);

        try {

            closeFuture.get(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

        } catch (Exception exception) {

            plugin.getLogger().warning("Database connection did not close cleanly: " + exception.getMessage());
        }

        executor.shutdown();

        try {

            if (!executor.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {

                plugin.getLogger().warning("Database executor did not stop in time.");

                executor.shutdownNow();
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            executor.shutdownNow();
        }
    }

    private void initialiseDatabase() throws Exception {

        Path parent = databasePath.getParent();

        if (parent != null) Files.createDirectories(parent);

        Class.forName("org.sqlite.JDBC");

        connection = DriverManager.getConnection("jdbc:sqlite:" + databasePath.toAbsolutePath());

        configureConnection(connection);
    }

    private void configureConnection(Connection connection) throws SQLException {

        try (Statement statement = connection.createStatement()) {

            statement.execute("PRAGMA journal_mode = WAL");

            statement.execute("PRAGMA synchronous = NORMAL");

            statement.execute("PRAGMA foreign_keys = ON");

            statement.execute("PRAGMA busy_timeout = " + busyTimeoutMillis);
        }
    }

    private Connection requireConnection() throws SQLException {

        if (connection == null || connection.isClosed()) throw new SQLException("SQLite connection is not available.");

        return connection;
    }

    private void closeConnection() {

        if (connection == null) return;

        try {

            if (!connection.isClosed()) connection.close();

        } catch (SQLException exception) {

            plugin.getLogger().warning("Failed to close SQLite connection: " + exception.getMessage());

        } finally {

            connection = null;
        }
    }

    @FunctionalInterface
    public interface DatabaseFunction<T> {

        T apply(Connection connection) throws SQLException;
    }

    @FunctionalInterface
    public interface DatabaseConsumer {

        void accept(Connection connection) throws SQLException;
    }
}