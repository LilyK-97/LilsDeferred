package dev.lily.lilsdeferred.config;

import dev.lily.lilsdeferred.model.DeferredTask;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

public final class MessageManager {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss");

    private final JavaPlugin plugin;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    private File file;
    private YamlConfiguration messages;

    public MessageManager(JavaPlugin plugin) {
        this.plugin = plugin;

        load();
    }

    public void reload() {
        load();
    }

    public void send(Audience audience, String path, TagResolver... resolvers) {

        String message = messages.getString(path);

        if (message == null || message.isBlank()) return;

        TagResolver resolver = TagResolver.resolver(Placeholder.parsed("prefix", messages.getString("prefix", "")), TagResolver.resolver(resolvers));

        audience.sendMessage(miniMessage.deserialize(message, resolver));
    }

    public void sendTaskDetails(Audience audience, DeferredTask task) {

        send(audience, "inspect.header", Placeholder.unparsed("id", String.valueOf(task.id())));

        send(audience, "inspect.status", Placeholder.unparsed("status", task.status().name()));

        send(audience, "inspect.trigger", Placeholder.unparsed("trigger", task.triggerType().name()));

        send(audience, "inspect.target", Placeholder.unparsed("target", task.targetName() == null ? "None" : task.targetName()));

        send(audience, "inspect.action", Placeholder.unparsed("action", task.actionType().name()));

        send(audience, "inspect.payload", Placeholder.unparsed("payload", task.payload()));

        send(audience, "inspect.execute-after", Placeholder.unparsed("execute_after", formatInstant(task.executeAfter())));

        send(audience, "inspect.created", Placeholder.unparsed("created", formatInstant(task.createdAt())));

        send(audience, "inspect.attempts", Placeholder.unparsed("attempts", String.valueOf(task.attempts())));

        if (task.lastError() != null) send(audience, "inspect.error", Placeholder.unparsed("error", task.lastError()));
    }

    public void sendTaskList(Audience audience, List<DeferredTask> tasks, int page) {

        if (tasks.isEmpty()) {

            send(audience, "list.empty");

            return;
        }

        send(audience, "list.header", Placeholder.unparsed("page", String.valueOf(page)));

        for (DeferredTask task : tasks) {

            send(
                    audience, "list.entry",

                    Placeholder.unparsed("id", String.valueOf(task.id())),

                    Placeholder.unparsed("status", task.status().name()),

                    Placeholder.unparsed("trigger", task.triggerType().name()),

                    Placeholder.unparsed("payload", task.payload()),

                    Placeholder.parsed(
                            "inspect",
                            "<click:run_command:'/deferred inspect "
                                    + task.id()
                                    + "'>"
                                    + "<hover:show_text:'<gray>Inspect task <white>#"
                                    + task.id()
                                    + "</white></gray>'>"
                                    + "<light_purple><u>Click to inspect</u></light_purple>"
                                    + "</hover>"
                                    + "</click>"
                    )
            );
        }
    }

    private void load() {

        if (file == null) {

            file = new File(plugin.getDataFolder(), "messages.yml");

            if (!file.exists()) plugin.saveResource("messages.yml", false);
        }

        messages = YamlConfiguration.loadConfiguration(file);
    }

    private String formatInstant(Instant instant) {

        if (instant == null) return "N/A";

        return DATE_FORMAT.format(instant.atZone(ZoneId.systemDefault()));
    }
}