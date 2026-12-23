package dev.omatheusmesmo.ahem.cli.command;

import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.ManualTaskResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "done", description = "Mark a manual task as done")
public class TasksDoneCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Manual task id")
    String id;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID taskId = TasksCommand.parseId(id);
        ManualTaskResponse task = session.api().call(session.settings(),
                (api, auth) -> api.completeTask(auth, taskId));
        session.output().print(TasksCommand.taskFields(task));
    }
}
