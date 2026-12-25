package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;

import dev.omatheusmesmo.ahem.api.SeriesCreateRequest;
import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "create", description = "Create a content series")
public class SeriesCreateCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Series slug")
    String slug;

    @Option(name = "title", description = "Series title", required = true)
    String title;

    @Option(name = "timezone", description = "IANA time zone, America/Sao_Paulo when left out")
    String timezone;

    @OptionList(name = "quiet-weekday", valueSeparator = OptionList.NO_SEPARATOR, description = "Day of the week on which nothing is published, such as SUNDAY. Repeat for more")
    List<String> quietWeekdays;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        if (slug == null || slug.isBlank()) {
            throw CliException.usage("Give the slug of the new series");
        }
        SeriesCreateRequest request = new SeriesCreateRequest(slug, title, timezone,
                SeriesListCommand.weekdays(quietWeekdays));
        SeriesResponse created = session.api().call(session.settings(),
                (api, authorization) -> api.createSeries(authorization, request));
        session.output().print(SeriesListCommand.fields(created));
    }
}
