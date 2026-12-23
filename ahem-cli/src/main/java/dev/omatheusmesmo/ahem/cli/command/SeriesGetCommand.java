package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "get", description = "Show a content series by slug")
public class SeriesGetCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Series slug", completer = SeriesSlugCompleter.class)
    String slug;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        SeriesResponse series = session.api().call(session.settings(),
                (api, authorization) -> api.series(authorization, slug));
        session.output().print(SeriesListCommand.fields(series));
    }
}
