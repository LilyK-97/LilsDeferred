package dev.lily.lilsdeferred.execution;

import dev.lily.lilsdeferred.model.DeferredTask;
import dev.lily.lilsdeferred.queue.ScheduledTaskQueue;
import dev.lily.lilsdeferred.service.DeferredTaskService;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.Instant;
import java.util.Optional;

public final class ScheduledTaskRunner {

    private final JavaPlugin plugin;
    private final ScheduledTaskQueue queue;
    private final DeferredTaskService taskService;

    private final long checkIntervalTicks;
    private final int maxTasksPerCheck;

    private BukkitTask schedulerTask;

    public ScheduledTaskRunner(
            JavaPlugin plugin,
            ScheduledTaskQueue queue,
            DeferredTaskService taskService,
            long checkIntervalTicks,
            int maxTasksPerCheck
    ) {
        this.plugin = plugin;
        this.queue = queue;
        this.taskService = taskService;

        this.checkIntervalTicks = checkIntervalTicks;
        this.maxTasksPerCheck = maxTasksPerCheck;
    }

    public void start() {

        if (schedulerTask != null) return;

        schedulerTask = plugin.getServer()
                .getScheduler()
                .runTaskTimer(
                        plugin,
                        this::processDueTasks,
                        checkIntervalTicks,
                        checkIntervalTicks
                );
    }

    public void stop() {

        if (schedulerTask == null) return;

        schedulerTask.cancel();
        schedulerTask = null;
    }

    private void processDueTasks() {

        Instant now = Instant.now();

        for (int processed = 0; processed < maxTasksPerCheck; processed++) {

            Optional<DeferredTask> optionalTask = queue.pollDue(now);

            if (optionalTask.isEmpty()) return;

            execute(optionalTask.get());
        }
    }

    private void execute(DeferredTask task) {

        taskService.execute(task).exceptionallyCompose(exception -> {

            plugin.getLogger().severe("Unexpected error while processing deferred task #" + task.id() + ": " + rootMessage(exception));

            return taskService
                    .restoreIfPendingScheduled(task.id())
                    .thenApply(ignored -> false);
        });
    }

    private String rootMessage(Throwable throwable) {

        Throwable cause = throwable;

        while (cause.getCause() != null) cause = cause.getCause();

        String message = cause.getMessage();

        return message == null || message.isBlank()
                ? cause.getClass().getSimpleName()
                : message;
    }
}