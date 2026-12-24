package dev.omatheusmesmo.ahem.application.notify;

import dev.omatheusmesmo.ahem.domain.PublicationStatus;

/**
 * The wording and severity of each publication status that is notified.
 */
public enum PublicationNotice {
    PUBLISHED(Severity.GOOD, "Published", "Published to %s"),
    FAILED(Severity.DANGER, "Publishing failed", "Publishing to %s failed"),
    NEEDS_ATTENTION(Severity.ATTENTION, "Needs attention", "A publication to %s needs your attention");

    private final Severity severity;
    private final String title;
    private final String sentence;

    PublicationNotice(Severity severity, String title, String sentence) {
        this.severity = severity;
        this.title = title;
        this.sentence = sentence;
    }

    public static PublicationNotice of(PublicationStatus status) {
        return valueOf(status.name());
    }

    public Severity severity() {
        return severity;
    }

    public String title() {
        return title;
    }

    public String sentence(String networkLabel) {
        return sentence.formatted(networkLabel);
    }
}
