package dev.omatheusmesmo.ahem.cli.command;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.AgendaDayResponse;
import dev.omatheusmesmo.ahem.api.AgendaPublicationResponse;
import dev.omatheusmesmo.ahem.api.AgendaResponse;
import dev.omatheusmesmo.ahem.api.ManualTaskResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "agenda", description = "Show or export the agenda for a series")
public class AgendaCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Series slug", completer = SeriesSlugCompleter.class)
    String series;

    @Option(name = "markdown", hasValue = false, description = "Render the agenda as Markdown")
    boolean markdown;

    @Option(name = "lang", description = "Agenda language (pt or en)")
    String lang;

    @Option(name = "out", description = "Write output to a file path")
    String out;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        String slug = CalendarCommand.requireSeries(series);
        String langParam = lang == null || lang.isBlank() ? null : lang.strip();
        String outParam = out == null || out.isBlank() ? null : out.strip();

        if (markdown) {
            String body = session.api().call(session.settings(),
                    (api, auth) -> api.agendaMarkdown(auth, slug, langParam));
            if (outParam != null) {
                writeOutputFile(outParam, body);
                printWritten(session, slug, langParam, "markdown", outParam);
                return;
            }
            System.out.print(body);
            if (!body.endsWith("\n")) {
                System.out.println();
            }
            return;
        }

        AgendaResponse agenda = session.api().call(session.settings(),
                (api, auth) -> api.agenda(auth, slug, langParam));
        Map<String, Object> fields = agendaMap(agenda);
        if (outParam != null) {
            writeOutputFile(outParam, session.output().toJson(fields) + System.lineSeparator());
            printWritten(session, slug, agenda.language(), "json", outParam);
            return;
        }
        if (options.table()) {
            printTable(session, agenda);
            return;
        }
        session.output().print(fields);
    }

    private static void printWritten(Session session, String slug, String lang, String format, String path) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("series", slug);
        if (lang != null) {
            result.put("language", lang);
        }
        result.put("format", format);
        result.put("out", path);
        session.output().print(result);
    }

    private static void writeOutputFile(String target, String content) throws CliException {
        Path path = Path.of(target);
        try {
            Path parent = path.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new CliException(CliException.FAILURE, 0, "Cannot write output file", target);
        }
    }

    private static void printTable(Session session, AgendaResponse agenda) {
        List<Map<String, Object>> rows = new ArrayList<>();
        List<AgendaDayResponse> days = agenda.days() == null ? List.of() : agenda.days();
        for (AgendaDayResponse day : days) {
            List<AgendaPublicationResponse> publications = day.publications() == null ? List.of()
                    : day.publications();
            for (AgendaPublicationResponse pub : publications) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("date", day.date() == null ? null : day.date().toString());
                row.put("time", pub.localTime());
                row.put("network", pub.network());
                row.put("format", pub.format());
                row.put("status", pub.status());
                row.put("tasks", pub.tasks() == null ? 0 : pub.tasks().size());
                row.put("permalink", pub.permalink() == null ? "-" : pub.permalink());
                rows.add(row);
            }
        }
        session.output().printList(rows);
    }

    private static Map<String, Object> agendaMap(AgendaResponse agenda) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("seriesSlug", agenda.seriesSlug());
        out.put("seriesTitle", agenda.seriesTitle());
        out.put("timezone", agenda.timezone());
        out.put("language", agenda.language());
        List<AgendaDayResponse> days = agenda.days() == null ? List.of() : agenda.days();
        out.put("days", days.stream().map(AgendaCommand::dayMap).toList());
        return out;
    }

    private static Map<String, Object> dayMap(AgendaDayResponse day) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("date", day.date() == null ? null : day.date().toString());
        List<AgendaPublicationResponse> publications = day.publications() == null ? List.of() : day.publications();
        out.put("publications", publications.stream().map(AgendaCommand::publicationMap).toList());
        return out;
    }

    private static Map<String, Object> publicationMap(AgendaPublicationResponse pub) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", pub.id() == null ? null : pub.id().toString());
        out.put("postId", pub.postId() == null ? null : pub.postId().toString());
        out.put("postTitle", pub.postTitle());
        out.put("localTime", pub.localTime());
        out.put("scheduledAt", pub.scheduledAt() == null ? null : pub.scheduledAt().toString());
        out.put("network", pub.network());
        out.put("format", pub.format());
        out.put("status", pub.status());
        out.put("permalink", pub.permalink());
        List<ManualTaskResponse> tasks = pub.tasks() == null ? List.of() : pub.tasks();
        out.put("tasks", tasks.stream().map(TasksCommand::taskFields).toList());
        return out;
    }
}
