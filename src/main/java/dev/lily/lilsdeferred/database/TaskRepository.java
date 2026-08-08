package dev.lily.lilsdeferred.database;

import dev.lily.lilsdeferred.action.ActionType;
import dev.lily.lilsdeferred.model.DeferredTask;
import dev.lily.lilsdeferred.model.NewDeferredTask;
import dev.lily.lilsdeferred.model.TaskStatus;
import dev.lily.lilsdeferred.model.TriggerType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class TaskRepository {

    private final DatabaseManager databaseManager;

    public TaskRepository(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
    }

    public CompletableFuture<DeferredTask> insert(NewDeferredTask task) {

        return databaseManager.supply(connection -> {

            String sql = """
                    INSERT INTO deferred_tasks (
                        trigger_type,
                        status,
                        target_uuid,
                        target_name,
                        action_type,
                        payload,
                        execute_after,
                        created_at,
                        attempts
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0)
                    """;

            try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

                statement.setString(1, task.triggerType().name());

                statement.setString(2, TaskStatus.PENDING.name());

                setNullableUuid(statement, 3, task.targetUuid());

                statement.setString(4, task.targetName());

                statement.setString(5, task.actionType().name());

                statement.setString(6, task.payload());

                setNullableInstant(statement, 7, task.executeAfter());

                statement.setLong(8, task.createdAt().toEpochMilli());

                int affected = statement.executeUpdate();

                if (affected != 1) throw new SQLException("Expected one inserted deferred task, got " + affected + ".");

                try (ResultSet keys = statement.getGeneratedKeys()) {

                    if (!keys.next()) throw new SQLException("SQLite did not return a generated task ID.");

                    long id = keys.getLong(1);

                    return new DeferredTask(
                            id,
                            task.triggerType(),
                            TaskStatus.PENDING,
                            task.targetUuid(),
                            task.targetName(),
                            task.actionType(),
                            task.payload(),
                            task.executeAfter(),
                            task.createdAt(),
                            null,
                            null,
                            0,
                            null
                    );
                }
            }
        });
    }

    public CompletableFuture<Optional<DeferredTask>> findById(long id) {

        return databaseManager.supply(connection -> {

            String sql = """
                    SELECT *
                    FROM deferred_tasks
                    WHERE id = ?
                    """;

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setLong(1, id);

                try (ResultSet resultSet = statement.executeQuery()) {

                    if (!resultSet.next()) return Optional.empty();

                    return Optional.of(readTask(resultSet));
                }
            }
        });
    }

    public CompletableFuture<List<DeferredTask>> findPendingForPlayer(UUID playerId) {

        return databaseManager.supply(connection -> {

            String sql = """
                    SELECT *
                    FROM deferred_tasks
                    WHERE target_uuid = ?
                      AND status = ?
                      AND trigger_type = ?
                    ORDER BY created_at ASC, id ASC
                    """;

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(1, playerId.toString());

                statement.setString(2, TaskStatus.PENDING.name());

                statement.setString(3, TriggerType.NEXT_LOGIN.name());

                return readTasks(statement);
            }
        });
    }

    public CompletableFuture<List<DeferredTask>> loadPendingScheduled() {

        return databaseManager.supply(connection -> {

            String sql = """
                    SELECT *
                    FROM deferred_tasks
                    WHERE status = ?
                      AND trigger_type = ?
                      AND execute_after IS NOT NULL
                    ORDER BY execute_after ASC, id ASC
                    """;

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(1, TaskStatus.PENDING.name());

                statement.setString(2, TriggerType.SCHEDULED.name());

                return readTasks(statement);
            }
        });
    }

    public CompletableFuture<Boolean> markRunning(long id, Instant startedAt) {

        return databaseManager.supply(connection -> {

            String sql = """
                    UPDATE deferred_tasks
                    SET status = ?,
                        started_at = ?,
                        completed_at = NULL,
                        attempts = attempts + 1,
                        last_error = NULL
                    WHERE id = ?
                      AND status = ?
                    """;

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(1, TaskStatus.RUNNING.name());

                statement.setLong(2, startedAt.toEpochMilli());

                statement.setLong(3, id);

                statement.setString(4, TaskStatus.PENDING.name());

                return statement.executeUpdate() == 1;
            }
        });
    }

    public CompletableFuture<Integer> recoverInterruptedRunning() {

        return databaseManager.supply(connection -> {

            String sql = """
                UPDATE deferred_tasks
                SET status = ?,
                    last_error = ?
                WHERE status = ?
                """;

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(1, TaskStatus.FAILED.name());

                statement.setString(2, "Execution was interrupted by a server shutdown or crash. " + "The command outcome is unknown; manual retry is required.");

                statement.setString(3, TaskStatus.RUNNING.name());

                return statement.executeUpdate();
            }
        });
    }

    public CompletableFuture<Boolean> markCompleted(long id, Instant completedAt) {

        return databaseManager.supply(connection -> {

            String sql = """
                    UPDATE deferred_tasks
                    SET status = ?,
                        completed_at = ?,
                        last_error = NULL
                    WHERE id = ?
                      AND status = ?
                    """;

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(1, TaskStatus.COMPLETED.name());

                statement.setLong(2, completedAt.toEpochMilli());

                statement.setLong(3, id);

                statement.setString(4, TaskStatus.RUNNING.name());

                return statement.executeUpdate() == 1;
            }
        });
    }

    public CompletableFuture<Boolean> markFailed(long id, String error) {

        return databaseManager.supply(connection -> {

            String sql = """
                    UPDATE deferred_tasks
                    SET status = ?,
                        last_error = ?
                    WHERE id = ?
                      AND status = ?
                    """;

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(1, TaskStatus.FAILED.name());

                statement.setString(2, error);

                statement.setLong(3, id);

                statement.setString(4, TaskStatus.RUNNING.name());

                return statement.executeUpdate() == 1;
            }
        });
    }

    public CompletableFuture<Boolean> cancel(long id, Instant cancelledAt) {

        return databaseManager.supply(connection -> {

            String sql = """
                UPDATE deferred_tasks
                SET status = ?,
                    completed_at = ?
                WHERE id = ?
                  AND status IN (?, ?)
                """;

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(1, TaskStatus.CANCELLED.name());

                statement.setLong(2, cancelledAt.toEpochMilli());

                statement.setLong(3, id);

                statement.setString(4, TaskStatus.PENDING.name());

                statement.setString(5, TaskStatus.FAILED.name());

                return statement.executeUpdate() == 1;
            }
        });
    }

    public CompletableFuture<Boolean> retry(long id, Instant executeAfter) {

        return databaseManager.supply(connection -> {

            String sql = """
                    UPDATE deferred_tasks
                    SET status = ?,
                        execute_after = ?,
                        started_at = NULL,
                        completed_at = NULL,
                        last_error = NULL
                    WHERE id = ?
                      AND status = ?
                    """;

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(1, TaskStatus.PENDING.name());

                setNullableInstant(statement, 2, executeAfter);

                statement.setLong(3, id);

                statement.setString(4, TaskStatus.FAILED.name());

                return statement.executeUpdate() == 1;
            }
        });
    }

    public CompletableFuture<Integer> deleteExpiredHistory(Instant cutoff) {

        return databaseManager.supply(connection -> {

            String sql = """
                DELETE FROM deferred_tasks
                WHERE status IN (?, ?)
                  AND completed_at IS NOT NULL
                  AND completed_at < ?
                """;

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setString(1, TaskStatus.COMPLETED.name());

                statement.setString(2, TaskStatus.CANCELLED.name());

                statement.setLong(3, cutoff.toEpochMilli());

                return statement.executeUpdate();
            }
        });
    }

    public CompletableFuture<List<DeferredTask>> list(int limit, int offset) {

        return databaseManager.supply(connection -> {

            String sql = """
                    SELECT *
                    FROM deferred_tasks
                    ORDER BY created_at DESC, id DESC
                    LIMIT ?
                    OFFSET ?
                    """;

            try (PreparedStatement statement = connection.prepareStatement(sql)) {

                statement.setInt(1, limit);

                statement.setInt(2, offset);

                return readTasks(statement);
            }
        });
    }

    private List<DeferredTask> readTasks(PreparedStatement statement) throws SQLException {

        try (ResultSet resultSet = statement.executeQuery()) {

            List<DeferredTask> tasks = new ArrayList<>();

            while (resultSet.next()) tasks.add(readTask(resultSet));


            return tasks;
        }
    }

    private DeferredTask readTask(ResultSet resultSet) throws SQLException {

        return new DeferredTask(
                resultSet.getLong("id"),

                parseEnum(TriggerType.class, resultSet.getString("trigger_type")),

                parseEnum(TaskStatus.class, resultSet.getString("status")),

                readNullableUuid(resultSet, "target_uuid"),

                resultSet.getString("target_name"),

                parseEnum(ActionType.class, resultSet.getString("action_type")),

                resultSet.getString("payload"),

                readNullableInstant(resultSet, "execute_after"),

                Instant.ofEpochMilli(resultSet.getLong("created_at")),

                readNullableInstant(resultSet, "started_at"),

                readNullableInstant(resultSet, "completed_at"),

                resultSet.getInt("attempts"),

                resultSet.getString("last_error")
        );
    }

    private void setNullableInstant(PreparedStatement statement, int index, Instant instant) throws SQLException {

        if (instant == null) {

            statement.setNull(index, java.sql.Types.BIGINT);

            return;
        }

        statement.setLong(index, instant.toEpochMilli());
    }

    private Instant readNullableInstant(ResultSet resultSet, String column) throws SQLException {

        long value = resultSet.getLong(column);

        if (resultSet.wasNull()) return null;

        return Instant.ofEpochMilli(value);
    }

    private void setNullableUuid(PreparedStatement statement, int index, UUID uuid) throws SQLException {

        if (uuid == null) {

            statement.setNull(index, java.sql.Types.VARCHAR);

            return;
        }

        statement.setString(index, uuid.toString());
    }

    private UUID readNullableUuid(ResultSet resultSet, String column) throws SQLException {

        String value = resultSet.getString(column);

        if (value == null) return null;

        try {

            return UUID.fromString(value);

        } catch (IllegalArgumentException exception) {

            throw new SQLException("Invalid UUID stored in column '" + column + "': " + value, exception);
        }
    }

    private <E extends Enum<E>> E parseEnum(Class<E> type, String value) throws SQLException {

        try {

            return Enum.valueOf(type, value);

        } catch (IllegalArgumentException | NullPointerException exception) {

            throw new SQLException("Invalid " + type.getSimpleName() + " value stored in database: " + value, exception);
        }
    }
}