package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "list", description = "List content series")
public class SeriesListCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "page", description = "Zero-based page number", defaultValue = "0")
    int page;

    @Option(name = "size", description = "Page size", defaultValue = "20")
    int size;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        List<SeriesResponse> series = session.api().call(session.settings(),
                (api, authorization) -> api.series(authorization, page, size));
        session.output().printList(series.stream().map(SeriesListCommand::fields).toList());
    }

    static List<String> weekdays(List<String> typed) {
        return typed == null ? List.of() : typed.stream().map(day -> day.strip().toUpperCase(Locale.ROOT)).toList();
    }

    static Map<String, Object> fields(SeriesResponse series) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", series.id().toString());
        fields.put("slug", series.slug());
        fields.put("title", series.title());
        fields.put("timezone", series.timezone());
        fields.put("quietWeekdays", series.quietWeekdays());
        return fields;
    }
}
