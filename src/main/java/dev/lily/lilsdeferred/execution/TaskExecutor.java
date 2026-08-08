package dev.lily.lilsdeferred.execution;

import dev.lily.lilsdeferred.action.ActionType;
import dev.lily.lilsdeferred.model.DeferredTask;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandException;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.concurrent.CompletableFuture;

public final class TaskExecutor {

    private final JavaPlugin plugin;

    public TaskExecutor(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public CompletableFuture<TaskExecutionResult> execute(DeferredTask task) {

        CompletableFuture<TaskExecutionResult> future = new CompletableFuture<>();

        Runnable execution = () -> {

            if (!plugin.isEnabled()) {

                future.complete(TaskExecutionResult.failure("Plugin is disabled."));

                return;
            }

            try {

                TaskExecutionResult result = executeNow(task);

                future.complete(result);

            } catch (Exception exception) {

                future.complete(TaskExecutionResult.failure(describeException(exception)));
            }
        };

        if (Bukkit.isPrimaryThread()) execution.run(); else Bukkit.getScheduler().runTask(plugin, execution);

        return future;
    }

    private TaskExecutionResult executeNow(DeferredTask task) {

        return switch (task.actionType()) {

            case COMMAND -> executeCommand(task.payload());
        };
    }

    private TaskExecutionResult executeCommand(String payload) {

        if (payload == null || payload.isBlank()) return TaskExecutionResult.failure("Command payload is empty.");

        String command = payload.startsWith("/")
                ? payload.substring(1)
                : payload;

        if (command.isBlank()) return TaskExecutionResult.failure("Command payload is empty.");

        try {

            boolean handled = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);

            if (!handled) return TaskExecutionResult.failure("Command was not handled successfully.");

            return TaskExecutionResult.success();

        } catch (CommandException exception) {

            return TaskExecutionResult.failure(describeException(exception));
        }
    }

    private String describeException(Throwable throwable) {

        String message = throwable.getMessage();

        if (message == null || message.isBlank()) return throwable.getClass().getSimpleName();

        return throwable.getClass().getSimpleName() + ": " + message;
    }
}