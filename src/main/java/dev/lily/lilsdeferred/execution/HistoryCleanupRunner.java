package dev.lily.lilsdeferred.execution;

import dev.lily.lilsdeferred.config.ConfigManager;
import dev.lily.lilsdeferred.database.TaskRepository;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

public final class HistoryCleanupRunner {

    private static final long INITIAL_DELAY_TICKS = 20L * 60L;

    private static final long CLEANUP_INTERVAL_TICKS = 20L * 60L * 60L * 6L;

    private final JavaPlugin plugin;
    private final TaskRepository taskRepository;
    private final ConfigManager configManager;

    private BukkitTask schedulerTask;

    public HistoryCleanupRunner(
            JavaPlugin plugin,
            TaskRepository taskRepository,
            ConfigManager configManager
    ) {
        this.plugin = plugin;
        this.taskRepository = taskRepository;
        this.configManager = configManager;
    }

    public void start() {

        if (schedulerTask != null) return;

        schedulerTask = plugin.getServer()
                .getScheduler()
                .runTaskTimer(plugin, this::cleanup, INITIAL_DELAY_TICKS, CLEANUP_INTERVAL_TICKS);
    }

    public void stop() {

        if (schedulerTask == null) return;

        schedulerTask.cancel();
        schedulerTask = null;
    }

    private void cleanup() {

        int retentionDays = configManager.getRetentionDays();

        if (retentionDays <= 0) return;

        Instant cutoff = Instant.now().minus(retentionDays, ChronoUnit.DAYS);

        taskRepository.deleteExpiredHistory(cutoff).thenAccept(deleted -> {

            if (deleted <= 0) return;

            plugin.getLogger().info("Cleaned up " + deleted + " expired deferred task(s).");

        }).exceptionally(exception -> {

            plugin.getLogger().warning("Could not clean expired task history: " + rootMessage(exception));

            return null;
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