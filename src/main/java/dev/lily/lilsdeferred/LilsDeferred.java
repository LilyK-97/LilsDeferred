package dev.lily.lilsdeferred;

import dev.lily.lilsdeferred.command.DeferredCommand;
import dev.lily.lilsdeferred.config.ConfigManager;
import dev.lily.lilsdeferred.config.MessageManager;
import dev.lily.lilsdeferred.database.DatabaseManager;
import dev.lily.lilsdeferred.database.SchemaMigrator;
import dev.lily.lilsdeferred.database.TaskRepository;
import dev.lily.lilsdeferred.execution.HistoryCleanupRunner;
import dev.lily.lilsdeferred.execution.ScheduledTaskRunner;
import dev.lily.lilsdeferred.execution.TaskExecutor;
import dev.lily.lilsdeferred.listener.PlayerJoinListener;
import dev.lily.lilsdeferred.queue.ScheduledTaskQueue;
import dev.lily.lilsdeferred.service.DeferredTaskService;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;

public final class LilsDeferred extends JavaPlugin {

    private DatabaseManager databaseManager;
    private SchemaMigrator schemaMigrator;
    private TaskRepository taskRepository;
    private ScheduledTaskQueue scheduledTaskQueue;
    private DeferredTaskService taskService;
    private ScheduledTaskRunner scheduledTaskRunner;
    private DeferredCommand deferredCommand;
    private HistoryCleanupRunner historyCleanupRunner;

    @Override
    public void onEnable() {

        ConfigManager configManager = new ConfigManager(this);
        MessageManager messageManager = new MessageManager(this);

        Path databasePath = getDataFolder().toPath().resolve(configManager.getDatabaseFile());

        databaseManager = new DatabaseManager(this, databasePath, configManager.getBusyTimeoutMillis());

        schemaMigrator = new SchemaMigrator(databaseManager);

        taskRepository = new TaskRepository(databaseManager);

        historyCleanupRunner = new HistoryCleanupRunner(this, taskRepository, configManager);

        scheduledTaskQueue = new ScheduledTaskQueue();

        TaskExecutor taskExecutor = new TaskExecutor(this);

        taskService = new DeferredTaskService(
                taskRepository,
                scheduledTaskQueue,
                taskExecutor,
                configManager.getMaxAttempts(),
                configManager.getRetryDelaySeconds()
        );

        deferredCommand = new DeferredCommand(
                this,
                taskService,
                configManager,
                messageManager
        );

        scheduledTaskRunner = new ScheduledTaskRunner(
                this,
                scheduledTaskQueue,
                taskService,
                configManager.getCheckIntervalTicks(),
                configManager.getMaxTasksPerCheck()
        );

        databaseManager.start()
                .thenCompose(ignored -> schemaMigrator.migrate())
                .thenCompose(ignored -> taskRepository.recoverInterruptedRunning())
                .thenCompose(recovered -> {

                    if (recovered > 0) getLogger().warning("Recovered " + recovered + " interrupted deferred task(s). " + "They were marked FAILED for manual review.");

                    return taskRepository.loadPendingScheduled();

                }).thenAccept(tasks -> {

                    scheduledTaskQueue.load(tasks);

                    getServer().getScheduler().runTask(this, () -> {

                        scheduledTaskRunner.start();
                        historyCleanupRunner.start();

                        getServer().getPluginManager().registerEvents(new PlayerJoinListener(this, taskService), this);

                        var command = getCommand("deferred");

                        if (command == null) {

                            getLogger().severe("Command 'deferred' is missing from plugin.yml.");

                            getServer().getPluginManager().disablePlugin(this);

                            return;
                        }

                        command.setExecutor(deferredCommand);

                        command.setTabCompleter(deferredCommand);

                        getLogger().info("LilsDeferred ready. Loaded " + tasks.size() + " scheduled task(s).");
                    });
                }).exceptionally(exception -> {

                    getLogger().severe("Could not initialise LilsDeferred.");

                    Throwable cause = exception;

                    while (cause.getCause() != null) cause = cause.getCause();

                    getLogger().severe(cause.getMessage());

                    getServer().getScheduler().runTask(this, () -> getServer().getPluginManager().disablePlugin(this));

                    return null;
                });

        getLogger().info("LilsDeferred has been enabled!");
    }

    @Override
    public void onDisable() {

        if (historyCleanupRunner != null) historyCleanupRunner.stop();

        if (scheduledTaskRunner != null) scheduledTaskRunner.stop();

        if (scheduledTaskQueue != null) scheduledTaskQueue.clear();

        if (databaseManager != null) databaseManager.close();

        getLogger().info("LilsDeferred has been disabled!");
    }
}