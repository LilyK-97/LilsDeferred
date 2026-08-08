package dev.lily.lilsdeferred.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;

public final class SchemaMigrator {

    private static final int CURRENT_SCHEMA_VERSION = 3;

    private final DatabaseManager databaseManager;

    public SchemaMigrator(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    public CompletableFuture<Void> migrate() {

        return databaseManager.transaction(connection -> {

            int currentVersion = getCurrentVersion(connection);

            if (currentVersion > CURRENT_SCHEMA_VERSION) throw new SQLException("Database schema version " + currentVersion + " is newer than supported version " + CURRENT_SCHEMA_VERSION + ".");

            while (currentVersion < CURRENT_SCHEMA_VERSION) {

                int nextVersion = currentVersion + 1;

                applyMigration(connection, nextVersion);

                setCurrentVersion(connection, nextVersion);

                currentVersion = nextVersion;
            }

            return null;
        });
    }

    private void applyMigration(Connection connection, int version) throws SQLException {

        switch (version) {

            case 1 -> migrateToVersion1(connection);

            case 2 -> migrateToVersion2(connection);

            case 3 -> migrateToVersion3(connection);

            default -> throw new SQLException("No migration exists for schema version " + version + ".");
        }
    }

    private void migrateToVersion1(Connection connection) throws SQLException {

        try (Statement statement = connection.createStatement()) {

            statement.execute("""
                    CREATE TABLE deferred_tasks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,

                        trigger_type TEXT NOT NULL,
                        status TEXT NOT NULL,

                        target_uuid TEXT,
                        target_name TEXT,

                        action_type TEXT NOT NULL,
                        payload TEXT NOT NULL,

                        execute_after INTEGER,

                        created_at INTEGER NOT NULL,
                        started_at INTEGER,
                        completed_at INTEGER,

                        attempts INTEGER NOT NULL DEFAULT 0,
                        last_error TEXT
                    )
                    """);

            statement.execute("""
                    CREATE INDEX idx_deferred_tasks_due
                    ON deferred_tasks (
                        status,
                        trigger_type,
                        execute_after
                    )
                    """);

            statement.execute("""
                    CREATE INDEX idx_deferred_tasks_player
                    ON deferred_tasks (
                        target_uuid,
                        status,
                        trigger_type
                    )
                    """);
        }
    }

    private void migrateToVersion2(Connection connection) throws SQLException {

        try (Statement statement = connection.createStatement()) {

            statement.execute("""
                CREATE INDEX idx_deferred_tasks_history_cleanup
                ON deferred_tasks (
                    status,
                    completed_at
                )
                """);
        }
    }

    private void migrateToVersion3(Connection connection) throws SQLException {

        try (Statement statement = connection.createStatement()) {

            statement.execute("""
                CREATE INDEX idx_deferred_tasks_created
                ON deferred_tasks (
                    created_at DESC,
                    id DESC
                )
                """);
        }
    }

    private int getCurrentVersion(Connection connection) throws SQLException {

        try (
                Statement statement = connection.createStatement();
                ResultSet resultSet = statement.executeQuery("PRAGMA user_version")
        ) {

            if (!resultSet.next()) throw new SQLException("Could not read SQLite schema version.");

            return resultSet.getInt(1);
        }
    }

    private void setCurrentVersion(Connection connection, int version) throws SQLException {

        try (Statement statement = connection.createStatement()) {

            statement.execute("PRAGMA user_version = " + version);
        }
    }
}