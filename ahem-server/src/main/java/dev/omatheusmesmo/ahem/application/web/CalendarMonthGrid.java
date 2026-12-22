package dev.omatheusmesmo.ahem.application.web;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import dev.omatheusmesmo.ahem.application.web.CalendarUiService.Day;
import dev.omatheusmesmo.ahem.application.web.CalendarUiService.EventRow;
import dev.omatheusmesmo.ahem.application.web.CalendarUiService.Week;

/** The weeks of one month, from Monday to Sunday. Days of the neighbouring months stay empty. */
final class CalendarMonthGrid {

    private static final DateTimeFormatter DAY_NAME = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH);

    private CalendarMonthGrid() {
    }

    static List<Week> weeks(YearMonth month, LocalDate today, Map<LocalDate, List<EventRow>> events,
            Set<LocalDate> errorDays) {
        LocalDate first = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate last = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        List<Day> days = Stream.iterate(first, date -> !date.isAfter(last), date -> date.plusDays(1))
                .map(date -> day(month, date, today, events, errorDays))
                .toList();
        List<Week> weeks = new ArrayList<>();
        int length = DayOfWeek.values().length;
        for (int start = 0; start < days.size(); start += length) {
            List<Day> week = days.subList(start, start + length);
            boolean quiet = week.stream().noneMatch(Day::busy);
            weeks.add(new Week(week, quiet));
        }
        return weeks;
    }

    private static Day day(YearMonth month, LocalDate date, LocalDate today, Map<LocalDate, List<EventRow>> events,
            Set<LocalDate> errorDays) {
        boolean inMonth = YearMonth.from(date).equals(month);
        boolean current = inMonth && date.equals(today);
        boolean error = inMonth && errorDays.contains(date);
        List<EventRow> rows = inMonth ? events.getOrDefault(date, List.of()) : List.of();
        return new Day(
                date.toString(),
                date.getDayOfMonth(),
                DAY_NAME.format(date),
                inMonth,
                current,
                error,
                current || error || !rows.isEmpty(),
                rows);
    }
}
