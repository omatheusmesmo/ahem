package dev.omatheusmesmo.ahem.application.task;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Locale;

import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;

public enum AgendaLanguage {
    PT("pt"),
    EN("en");

    private final String code;

    AgendaLanguage(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static AgendaLanguage parse(String raw, String defaultLang) {
        String candidate = raw == null || raw.isBlank() ? defaultLang : raw;
        if (candidate == null || candidate.isBlank()) {
            return PT;
        }
        String normalized = candidate.strip().toLowerCase(Locale.ROOT).replace('_', '-');
        return switch (normalized) {
            case "pt", "pt-br" -> PT;
            case "en", "en-us" -> EN;
            default -> throw new DomainException("Unsupported agenda language: " + candidate + " (use pt or en)");
        };
    }

    public String emptyMessage() {
        return switch (this) {
            case PT -> "Nenhuma publicação agendada.";
            case EN -> "No publications scheduled.";
        };
    }

    public String dayHeading(LocalDate date) {
        return date + " (" + dayOfWeek(date.getDayOfWeek()) + ")";
    }

    public String dayOfWeek(DayOfWeek day) {
        return switch (this) {
            case PT -> switch (day) {
                case MONDAY -> "segunda-feira";
                case TUESDAY -> "terça-feira";
                case WEDNESDAY -> "quarta-feira";
                case THURSDAY -> "quinta-feira";
                case FRIDAY -> "sexta-feira";
                case SATURDAY -> "sábado";
                case SUNDAY -> "domingo";
            };
            case EN -> switch (day) {
                case MONDAY -> "Monday";
                case TUESDAY -> "Tuesday";
                case WEDNESDAY -> "Wednesday";
                case THURSDAY -> "Thursday";
                case FRIDAY -> "Friday";
                case SATURDAY -> "Saturday";
                case SUNDAY -> "Sunday";
            };
        };
    }

    public String statusLabel(PublicationStatus status) {
        return switch (this) {
            case PT -> switch (status) {
                case DRAFT -> "rascunho";
                case SCHEDULED -> "agendado";
                case APPROVED -> "aprovado";
                case PUBLISHING -> "publicando";
                case PUBLISHED -> "publicado";
                case FAILED -> "falhou";
                case NEEDS_ATTENTION -> "requer atenção";
                case CANCELLED -> "cancelado";
            };
            case EN -> switch (status) {
                case DRAFT -> "draft";
                case SCHEDULED -> "scheduled";
                case APPROVED -> "approved";
                case PUBLISHING -> "publishing";
                case PUBLISHED -> "published";
                case FAILED -> "failed";
                case NEEDS_ATTENTION -> "needs attention";
                case CANCELLED -> "cancelled";
            };
        };
    }

    public String networkLabel(Network network) {
        return switch (network) {
            case X -> "X";
            case LINKEDIN -> "LinkedIn";
            case INSTAGRAM -> "Instagram";
            case YOUTUBE -> "YouTube";
        };
    }
}
