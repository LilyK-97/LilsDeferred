package dev.lily.lilsdeferred.command;

import dev.lily.lilsdeferred.config.ConfigManager;
import dev.lily.lilsdeferred.config.MessageManager;
import dev.lily.lilsdeferred.service.DeferredTaskService;
import dev.lily.lilsdeferred.util.DurationParser;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.NonNull;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletionException;

public final class DeferredCommand implements TabExecutor {

    private static final int PAGE_SIZE = 10;

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");

    private final JavaPlugin plugin;
    private final DeferredTaskService taskService;
    private final ConfigManager configManager;
    private final MessageManager messageManager;

    public DeferredCommand(
            JavaPlugin plugin,
            DeferredTaskService taskService,
            ConfigManager configManager,
            MessageManager messageManager
    ) {
        this.plugin = plugin;
        this.taskService = taskService;
        this.configManager = configManager;
        this.messageManager = messageManager;
    }

    @Override
    public boolean onCommand(@NonNull CommandSender sender, @NonNull Command command, @NonNull String label, String[] args) {

        if (args.length == 0) {

            messageManager.send(sender, "usage.root");

            return true;
        }

        return switch (args[0].toLowerCase(Locale.ROOT)) {
            case "in" -> handleScheduled(sender, args);

            case "player" -> handlePlayer(sender, args);

            case "list" -> handleList(sender, args);

            case "inspect" -> handleInspect(sender, args);

            case "cancel" -> handleCancel(sender, args);

            case "retry" -> handleRetry(sender, args);

            case "reload" -> handleReload(sender);

            default -> {

                messageManager.send(sender, "usage.root");

                yield true;
            }
        };
    }

    private boolean handleScheduled(CommandSender sender, String[] args) {

        if (!hasPermission(sender, "lilsdeferred.create")) return true;

        if (args.length < 3) {

            messageManager.send(sender, "usage.in");

            return true;
        }

        Duration duration;

        try {

            duration = DurationParser.parse(args[1]);

        } catch (IllegalArgumentException exception) {

            messageManager.send(sender, "duration.invalid");

            return true;
        }

        Instant executeAfter;

        try {

            executeAfter = Instant.now().plus(duration);

        } catch (DateTimeException exception) {

            messageManager.send(sender, "duration.invalid");

            return true;
        }

        String payload = joinArguments(args, 2);

        taskService.createScheduled(payload, executeAfter).whenComplete((task, exception) -> runSync(() -> {

            if (exception != null) {

                logFailure("creating scheduled task", exception);

                messageManager.send(sender, "task.create-failed");

                return;
            }

            messageManager.send(sender, "task.created-scheduled", Placeholder.unparsed("id", String.valueOf(task.id())), Placeholder.unparsed("when", formatInstant(task.executeAfter())));
        }));

        return true;
    }

    private boolean handlePlayer(CommandSender sender, String[] args) {

        if (!hasPermission(sender, "lilsdeferred.create")) return true;

        if (args.length < 4 || !args[2].equalsIgnoreCase("next-login")) {

            messageManager.send(sender, "usage.player");

            return true;
        }

        String requestedName = args[1];

        OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(requestedName);

        if (target == null) {

            messageManager.send(sender, "player.not-found", Placeholder.unparsed("player", requestedName));

            return true;
        }

        String targetName = target.getName() != null
                ? target.getName()
                : requestedName;

        String payload = joinArguments(args, 3);

        taskService.createNextLogin(target.getUniqueId(), targetName, payload).whenComplete((task, exception) -> runSync(() -> {

            if (exception != null) {

                logFailure("creating next-login task", exception);

                messageManager.send(sender, "task.create-failed");

                return;
            }

            messageManager.send(sender, "task.created-login", Placeholder.unparsed("id", String.valueOf(task.id())), Placeholder.unparsed("player", targetName));
        }));

        return true;
    }

    private boolean handleList(CommandSender sender, String[] args) {

        if (!hasPermission(sender, "lilsdeferred.list")) return true;

        int page = 1;

        if (args.length >= 2) {

            try {

                page = Integer.parseInt(args[1]);

                if (page < 1) throw new NumberFormatException();

            } catch (NumberFormatException exception) {

                messageManager.send(sender, "usage.list");

                return true;
            }
        }

        int finalPage = page;

        int offset = (page - 1) * PAGE_SIZE;

        taskService.list(PAGE_SIZE, offset).whenComplete((tasks, exception) -> runSync(() -> {

            if (exception != null) {

                logFailure("listing deferred tasks", exception);

                messageManager.send(sender, "task.operation-failed");

                return;
            }

            messageManager.sendTaskList(sender, tasks, finalPage);
        }));

        return true;
    }

    private boolean handleInspect(CommandSender sender, String[] args) {

        if (!hasPermission(sender, "lilsdeferred.manage")) return true;

        Long id = parseTaskId(sender, args, "usage.inspect");

        if (id == null) return true;

        taskService.findById(id).whenComplete((optional, exception) -> runSync(() -> {

            if (exception != null) {

                logFailure("inspecting task #" + id, exception);

                messageManager.send(sender, "task.operation-failed");

                return;
            }

            if (optional.isEmpty()) {

                sendNotFound(sender, id);

                return;
            }

            messageManager.sendTaskDetails(sender, optional.get());
        }));

        return true;
    }

    private boolean handleCancel(CommandSender sender, String[] args) {

        if (!hasPermission(sender, "lilsdeferred.manage")) return true;

        Long id = parseTaskId(sender, args, "usage.cancel");

        if (id == null) return true;

        taskService.findById(id).thenCompose(optional -> {

            if (optional.isEmpty()) return java.util.concurrent.CompletableFuture.completedFuture(new OperationResult(false, false));

            return taskService.cancel(id).thenApply(success -> new OperationResult(true, success));

        }).whenComplete((result, exception) -> runSync(() -> {

            if (exception != null) {

                logFailure("cancelling task #" + id, exception);

                messageManager.send(sender, "task.operation-failed");

                return;
            }

            if (!result.exists()) {

                sendNotFound(sender, id);

                return;
            }

            if (!result.success()) {

                messageManager.send(sender, "task.cannot-cancel", Placeholder.unparsed("id", String.valueOf(id)));

                return;
            }

            messageManager.send(sender, "task.cancelled", Placeholder.unparsed("id", String.valueOf(id)));
        }));

        return true;
    }

    private boolean handleRetry(CommandSender sender, String[] args) {

        if (!hasPermission(sender, "lilsdeferred.manage")) return true;

        Long id = parseTaskId(sender, args, "usage.retry");

        if (id == null) return true;

        taskService.findById(id).thenCompose(optional -> {

            if (optional.isEmpty()) return java.util.concurrent.CompletableFuture.completedFuture(new OperationResult(false, false));

            return taskService.retry(id).thenApply(success -> new OperationResult(true, success));

        }).whenComplete((result, exception) -> runSync(() -> {

            if (exception != null) {

                logFailure("retrying task #" + id, exception);

                messageManager.send(sender, "task.operation-failed");

                return;
            }

            if (!result.exists()) {

                sendNotFound(sender, id);

                return;
            }

            if (!result.success()) {

                messageManager.send(sender, "task.cannot-retry", Placeholder.unparsed("id", String.valueOf(id)));

                return;
            }

            messageManager.send(sender, "task.retried", Placeholder.unparsed("id", String.valueOf(id)));
        }));

        return true;
    }

    private boolean handleReload(CommandSender sender) {

        if (!hasPermission(sender, "lilsdeferred.reload")) return true;

        configManager.reload();
        messageManager.reload();

        taskService.updateSettings(configManager.getMaxAttempts(), configManager.getRetryDelaySeconds());

        messageManager.send(sender, "reload.success");

        return true;
    }

    private boolean hasPermission(CommandSender sender, String permission) {

        if (sender.hasPermission(permission)) return true;

        messageManager.send(sender, "no-permission");

        return false;
    }

    private Long parseTaskId(CommandSender sender, String[] args, String usagePath) {

        if (args.length < 2) {

            messageManager.send(sender, usagePath);

            return null;
        }

        try {

            long id = Long.parseLong(args[1]);

            if (id <= 0) throw new NumberFormatException();

            return id;

        } catch (NumberFormatException exception) {

            messageManager.send(sender, "task.invalid-id");

            return null;
        }
    }

    private void sendNotFound(CommandSender sender, long id) {

        messageManager.send(sender, "task.not-found", Placeholder.unparsed("id", String.valueOf(id)));
    }

    private String joinArguments(String[] args, int start) {

        return String.join(" ", Arrays.copyOfRange(args, start, args.length));
    }

    private String formatInstant(Instant instant) {

        return DATE_FORMAT.format(instant.atZone(ZoneId.systemDefault()));
    }

    private void runSync(Runnable runnable) {

        if (Bukkit.isPrimaryThread()) {

            runnable.run();

            return;
        }

        Bukkit.getScheduler().runTask(plugin, runnable);
    }

    private void logFailure(String operation, Throwable throwable) {

        Throwable cause = throwable;

        while (cause instanceof CompletionException && cause.getCause() != null) cause = cause.getCause();

        plugin.getLogger().severe("Error while "
                + operation
                + ": "
                + (cause.getMessage() == null
                    ? cause.getClass().getSimpleName()
                    : cause.getMessage()
        ));
    }

    @Override
    public List<String> onTabComplete(@NonNull CommandSender sender, @NonNull Command command, @NonNull String alias, String[] args) {

        if (args.length == 1) {

            List<String> options = new ArrayList<>();

            if (sender.hasPermission("lilsdeferred.create")) {
                options.add("in");
                options.add("player");
            }

            if (sender.hasPermission("lilsdeferred.list")) options.add("list");

            if (sender.hasPermission("lilsdeferred.manage")) {
                options.add("inspect");
                options.add("cancel");
                options.add("retry");
            }

            if (sender.hasPermission("lilsdeferred.reload")) options.add("reload");

            return filter(options, args[0]);
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("player")) {

            return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
        }

        if (args.length == 3 && args[0].equalsIgnoreCase("player")) {

            return filter(List.of("next-login"), args[2]);
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("in")) {

            return filter(List.of("30s", "5m", "1h", "1d"), args[1]);
        }

        return List.of();
    }

    private List<String> filter(List<String> options, String input) {

        String prefix = input.toLowerCase(Locale.ROOT);

        return options.stream()
                .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(prefix))
                .toList();
    }

    private record OperationResult(
            boolean exists,
            boolean success
    ) {
    }
}