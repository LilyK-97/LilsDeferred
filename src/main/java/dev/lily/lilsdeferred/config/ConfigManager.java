package dev.lily.lilsdeferred.config;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

public final class ConfigManager {

    private static final String DEFAULT_DATABASE_FILE = "deferred.db";

    private final JavaPlugin plugin;

    private String databaseFile;
    private int busyTimeoutMillis;

    private int checkIntervalTicks;
    private int maxTasksPerCheck;
    private int maxAttempts;
    private long retryDelaySeconds;

    private int retentionDays;

    public ConfigManager(JavaPlugin plugin) {
        this.plugin = plugin;

        plugin.saveDefaultConfig();

        load();
    }

    public void reload() {

        plugin.reloadConfig();

        load();
    }

    private void load() {

        FileConfiguration config = plugin.getConfig();

        databaseFile = config.getString("database.file", DEFAULT_DATABASE_FILE);

        if (databaseFile == null || databaseFile.isBlank()) {

            plugin.getLogger().warning("database.file cannot be empty. " + "Using " + DEFAULT_DATABASE_FILE + ".");

            databaseFile = DEFAULT_DATABASE_FILE;
        }

        busyTimeoutMillis = clamp(config.getInt("database.busy-timeout-ms", 5000), 0, 60_000);

        checkIntervalTicks = clamp(config.getInt("execution.check-interval-ticks", 20), 1, 1200);

        maxTasksPerCheck = clamp(config.getInt("execution.max-tasks-per-check", 100), 1, 1000);

        maxAttempts = clamp(config.getInt("execution.max-attempts", 3), 1, 100);

        retryDelaySeconds = clamp(config.getLong("execution.retry-delay-seconds", 30), 0, 86_400);

        retentionDays = clamp(config.getInt("history.retention-days", 30), 0, 3650);
    }

    public String getDatabaseFile() {
        return databaseFile;
    }

    public int getBusyTimeoutMillis() {
        return busyTimeoutMillis;
    }

    public int getCheckIntervalTicks() {
        return checkIntervalTicks;
    }

    public int getMaxTasksPerCheck() {
        return maxTasksPerCheck;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public long getRetryDelaySeconds() {
        return retryDelaySeconds;
    }

    public int getRetentionDays() {
        return retentionDays;
    }

    private int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private long clamp(long value, long minimum, long maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }
}