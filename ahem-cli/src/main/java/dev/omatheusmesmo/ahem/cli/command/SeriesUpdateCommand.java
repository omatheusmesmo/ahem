package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;

import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.api.SeriesUpdateRequest;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "update", description = "Change the quiet weekdays of a series")
public class SeriesUpdateCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Series slug", completer = SeriesSlugCompleter.class)
    String slug;

    @OptionList(name = "quiet-weekday", valueSeparator = OptionList.NO_SEPARATOR, description = "Day of the week on which nothing is published, such as SUNDAY. Repeat for more; the days replace the current ones")
    List<String> quietWeekdays;

    @Option(name = "no-quiet-weekdays", hasValue = false, description = "Remove every quiet day")
    boolean noQuietWeekdays;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        List<String> days = SeriesListCommand.weekdays(quietWeekdays);
        if (slug == null || slug.isBlank()) {
            throw CliException.usage("Give the slug of the series");
        }
        if (days.isEmpty() != noQuietWeekdays) {
            throw CliException.usage("Give either --quiet-weekday or --no-quiet-weekdays");
        }
        SeriesUpdateRequest request = new SeriesUpdateRequest(days);
        SeriesResponse updated = session.api().call(session.settings(),
                (api, authorization) -> api.updateSeries(authorization, slug, request));
        session.output().print(SeriesListCommand.fields(updated));
    }
}
