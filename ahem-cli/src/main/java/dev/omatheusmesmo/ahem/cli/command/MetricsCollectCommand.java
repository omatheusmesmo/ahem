package dev.omatheusmesmo.ahem.cli.command;

import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.MetricSnapshotResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "collect", description = "Collect metrics for a published publication now")
public class MetricsCollectCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Publication id")
    String id;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID publicationId = PubCommand.parseId(id);
        MetricSnapshotResponse saved = session.api().call(session.settings(),
                (api, auth) -> api.collectMetrics(auth, publicationId));
        session.output().print(MetricsCommand.snapshotFields(saved));
    }
}
