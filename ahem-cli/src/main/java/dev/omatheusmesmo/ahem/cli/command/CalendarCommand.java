package dev.omatheusmesmo.ahem.cli.command;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.aesh.command.CommandDefinition;

import dev.omatheusmesmo.ahem.api.CalendarDayResponse;
import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.CalendarResponse;
import dev.omatheusmesmo.ahem.cli.CliException;

@CommandDefinition(generateHelp = true, name = "calendar", description = "View, validate and populate a series calendar", groupCommands = {
        CalendarShowCommand.class, CalendarValidateCommand.class, CalendarApplyDefaultSlotsCommand.class })
public class CalendarCommand extends GroupCommand {

    static String requireSeries(String slug) throws CliException {
        if (slug == null || slug.isBlank()) {
            throw CliException.usage("Pass a series slug");
        }
        return slug.strip();
    }

    static LocalDate parseOptionalDate(String raw, String flag) throws CliException {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return parseDate(raw, flag);
    }

    static LocalDate parseDate(String raw, String flag) throws CliException {
        if (raw == null || raw.isBlank()) {
            throw CliException.usage(flag + " is required (yyyy-MM-dd)");
        }
        try {
            return LocalDate.parse(raw.strip());
        } catch (DateTimeParseException e) {
            throw CliException.usage(flag + " must be an ISO date (yyyy-MM-dd)");
        }
    }

    static Map<String, Object> calendarMap(CalendarResponse calendar) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("days", calendar.days().stream().map(CalendarCommand::dayFields).toList());
        out.put("findings", calendar.findings().stream().map(CalendarCommand::findingFields).toList());
        return out;
    }

    static Map<String, Object> dayFields(CalendarDayResponse day) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("date", day.date() == null ? null : day.date().toString());
        out.put("publicationIds", day.publicationIds() == null ? List.of()
                : day.publicationIds().stream().map(UUID::toString).toList());
        return out;
    }

    static Map<String, Object> findingFields(CalendarFindingResponse finding) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rule", finding.rule());
        out.put("severity", finding.severity());
        out.put("date", finding.date() == null ? null : finding.date().toString());
        out.put("publicationIds", finding.publicationIds() == null ? List.of()
                : finding.publicationIds().stream().map(UUID::toString).toList());
        out.put("message", finding.message());
        return out;
    }
}
