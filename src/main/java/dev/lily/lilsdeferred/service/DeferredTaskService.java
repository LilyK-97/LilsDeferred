package dev.lily.lilsdeferred.service;

import dev.lily.lilsdeferred.action.ActionType;
import dev.lily.lilsdeferred.database.TaskRepository;
import dev.lily.lilsdeferred.execution.TaskExecutionResult;
import dev.lily.lilsdeferred.execution.TaskExecutor;
import dev.lily.lilsdeferred.model.DeferredTask;
import dev.lily.lilsdeferred.model.NewDeferredTask;
import dev.lily.lilsdeferred.model.TaskStatus;
import dev.lily.lilsdeferred.model.TriggerType;
import dev.lily.lilsdeferred.queue.ScheduledTaskQueue;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class DeferredTaskService {

    private final TaskRepository taskRepository;
    private final ScheduledTaskQueue scheduledTaskQueue;
    private final TaskExecutor taskExecutor;

    private volatile int maxAttempts;
    private volatile long retryDelaySeconds;


    public DeferredTaskService(
            TaskRepository taskRepository,
            ScheduledTaskQueue scheduledTaskQueue,
            TaskExecutor taskExecutor,
            int maxAttempts,
            long retryDelaySeconds
    ) {
        this.taskRepository = taskRepository;
        this.scheduledTaskQueue = scheduledTaskQueue;
        this.taskExecutor = taskExecutor;

        this.maxAttempts = Math.max(1, maxAttempts);

        this.retryDelaySeconds = Math.max(0, retryDelaySeconds);
    }

    public void updateSettings(int maxAttempts, long retryDelaySeconds) {

        this.maxAttempts = Math.max(1, maxAttempts);

        this.retryDelaySeconds = Math.max(0, retryDelaySeconds);
    }

    public CompletableFuture<DeferredTask> createScheduled(String command, Instant executeAfter) {

        if (executeAfter == null) return failedFuture("Scheduled tasks require an execution time.");

        String payload;

        try {
            payload = normaliseCommand(command);
        } catch (IllegalArgumentException exception) {
            return CompletableFuture.failedFuture(exception);
        }

        NewDeferredTask newTask =
                new NewDeferredTask(
                        TriggerType.SCHEDULED,
                        null,
                        null,
                        ActionType.COMMAND,
                        payload,
                        executeAfter,
                        Instant.now()
                );

        return taskRepository.insert(newTask).thenApply(task -> {

            scheduledTaskQueue.add(task);

            return task;
        });
    }

    public CompletableFuture<DeferredTask> createNextLogin(UUID targetUuid, String targetName, String command) {

        if (targetUuid == null) return failedFuture("Next-login tasks require a target player.");

        String payload;

        try {
            payload = normaliseCommand(command);
        } catch (IllegalArgumentException exception) {
            return CompletableFuture.failedFuture(exception);
        }

        NewDeferredTask newTask =
                new NewDeferredTask(
                        TriggerType.NEXT_LOGIN,
                        targetUuid,
                        targetName,
                        ActionType.COMMAND,
                        payload,
                        null,
                        Instant.now()
                );

        return taskRepository.insert(newTask);
    }

    public CompletableFuture<Boolean> execute(DeferredTask task) {

        if (task == null || task.status() != TaskStatus.PENDING) {

            return CompletableFuture.completedFuture(false);
        }

        Instant startedAt = Instant.now();

        return taskRepository.markRunning(task.id(), startedAt).thenCompose(markedRunning -> {

            if (!markedRunning) return CompletableFuture.completedFuture(false);

            return taskExecutor
                    .execute(task)
                    .thenCompose(result -> handleExecutionResult(task, result));
        });
    }

    public CompletableFuture<Boolean> cancel(long taskId) {

        return taskRepository.cancel(taskId, Instant.now()).thenApply(cancelled -> {

            if (cancelled) scheduledTaskQueue.remove(taskId);

            return cancelled;
        });
    }

    public CompletableFuture<Boolean> retry(long taskId) {

        return taskRepository.findById(taskId).thenCompose(optionalTask -> {

            if (optionalTask.isEmpty()) return CompletableFuture.completedFuture(false);

            DeferredTask task = optionalTask.get();

            if (task.status() != TaskStatus.FAILED) return CompletableFuture.completedFuture(false);

            Instant executeAfter = task.triggerType() == TriggerType.SCHEDULED
                    ? Instant.now()
                    : null;

            return taskRepository.retry(task.id(), executeAfter).thenCompose(retried -> {

                if (!retried) return CompletableFuture.completedFuture(false);

                if (task.triggerType() != TriggerType.SCHEDULED) return CompletableFuture.completedFuture(true);

                return taskRepository.findById(task.id()).thenApply(reloaded -> {

                    reloaded.ifPresent(scheduledTaskQueue::add);

                    return reloaded.isPresent();
                });
            });
        });
    }

    public CompletableFuture<Void> restoreIfPendingScheduled(long taskId) {

        return taskRepository.findById(taskId).thenAccept(optionalTask -> optionalTask
                .filter(task -> task.status() == TaskStatus.PENDING)
                .filter(task -> task.triggerType() == TriggerType.SCHEDULED)
                .ifPresent(scheduledTaskQueue::add)
        );
    }

    public CompletableFuture<Optional<DeferredTask>> findById(long taskId) {
        return taskRepository.findById(taskId);
    }

    public CompletableFuture<List<DeferredTask>> list(int limit, int offset) {

        return taskRepository.list(Math.max(1, limit), Math.max(0, offset));
    }

    public CompletableFuture<List<DeferredTask>> findPendingForPlayer(UUID playerId) {

        return taskRepository.findPendingForPlayer(playerId);
    }

    private CompletableFuture<Boolean> handleExecutionResult(DeferredTask task, TaskExecutionResult result) {

        if (result.successful()) {

            return taskRepository.markCompleted(task.id(), Instant.now());
        }

        String error = result.error() == null
                ? "Unknown execution failure."
                : result.error();

        int attemptsAfterExecution = task.attempts() + 1;

        return taskRepository.markFailed(task.id(), error).thenCompose(markedFailed -> {

            if (!markedFailed) return CompletableFuture.completedFuture(false);

            if (!shouldAutomaticallyRetry(task, attemptsAfterExecution)) return CompletableFuture.completedFuture(false);

            return scheduleAutomaticRetry(task).thenApply(ignored -> false);
        });
    }

    private boolean shouldAutomaticallyRetry(DeferredTask task, int attempts) {

        return task.triggerType() == TriggerType.SCHEDULED && attempts < maxAttempts;
    }

    private CompletableFuture<Void> scheduleAutomaticRetry(DeferredTask task) {

        Instant retryAt = Instant.now().plusSeconds(retryDelaySeconds);

        return taskRepository.retry(task.id(), retryAt).thenCompose(retried -> {

            if (!retried) return CompletableFuture.completedFuture(null);

            return taskRepository
                    .findById(task.id())
                    .thenAccept(optionalTask -> optionalTask.ifPresent(scheduledTaskQueue::add));
        });
    }

    private String normaliseCommand(String command) {

        if (command == null) throw new IllegalArgumentException("Command cannot be null.");

        String normalised = command.trim();

        if (normalised.startsWith("/")) normalised = normalised.substring(1).trim();

        if (normalised.isBlank()) throw new IllegalArgumentException("Command cannot be empty.");

        return normalised;
    }

    private <T> CompletableFuture<T> failedFuture(String message) {

        return CompletableFuture.failedFuture(new IllegalArgumentException(message));
    }
}