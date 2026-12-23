package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.aesh.command.CommandDefinition;

import dev.omatheusmesmo.ahem.api.ManualTaskResponse;
import dev.omatheusmesmo.ahem.cli.CliException;

@CommandDefinition(generateHelp = true, name = "tasks", description = "List and close manual tasks", groupCommands = {
        TasksListCommand.class, TasksDoneCommand.class, TasksDismissCommand.class })
public class TasksCommand extends GroupCommand {

    static UUID parseId(String value) throws CliException {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw CliException.usage("Invalid task id: " + value);
        }
    }

    static Map<String, Object> taskFields(ManualTaskResponse task) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", task.id() == null ? null : task.id().toString());
        fields.put("publicationId", task.publicationId() == null ? null : task.publicationId().toString());
        fields.put("kind", task.kind());
        fields.put("title", task.title());
        fields.put("instructions", task.instructions());
        fields.put("link", task.link());
        fields.put("status", task.status());
        fields.put("createdAt", task.createdAt() == null ? null : task.createdAt().toString());
        fields.put("completedAt", task.completedAt() == null ? null : task.completedAt().toString());
        return fields;
    }
}
