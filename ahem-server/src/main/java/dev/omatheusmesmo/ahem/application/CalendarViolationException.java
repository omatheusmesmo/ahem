package dev.omatheusmesmo.ahem.application;

import java.util.List;

import dev.omatheusmesmo.ahem.domain.CalendarFinding;

public class CalendarViolationException extends RuntimeException {

    private final List<CalendarFinding> findings;

    public CalendarViolationException(String message, List<CalendarFinding> findings) {
        super(message);
        this.findings = List.copyOf(findings);
    }

    public List<CalendarFinding> findings() {
        return findings;
    }
}
