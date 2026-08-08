package dev.lily.lilsdeferred.listener;

import dev.lily.lilsdeferred.model.DeferredTask;
import dev.lily.lilsdeferred.service.DeferredTaskService;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class PlayerJoinListener implements Listener {

    private final JavaPlugin plugin;
    private final DeferredTaskService taskService;

    public PlayerJoinListener(JavaPlugin plugin, DeferredTaskService taskService) {
        this.plugin = plugin;
        this.taskService = taskService;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {

        taskService.findPendingForPlayer(event.getPlayer().getUniqueId()).thenCompose(this::executeSequentially).exceptionally(exception -> {

            plugin.getLogger().severe("Could not process deferred login tasks for " + event.getPlayer().getName() + ": " + rootMessage(exception));

            return null;
        });
    }

    private CompletableFuture<Void> executeSequentially(List<DeferredTask> tasks) {

        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);

        for (DeferredTask task : tasks) {

            chain = chain.thenCompose(ignored -> taskService.execute(task).handle((successful, exception) -> {

                if (exception != null) plugin.getLogger().severe("Unexpected error while executing deferred task #" + task.id() + ": " + rootMessage(exception));

                return null;
            }));
        }

        return chain;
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