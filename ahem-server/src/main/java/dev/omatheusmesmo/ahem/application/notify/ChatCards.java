package dev.omatheusmesmo.ahem.application.notify;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;

/**
 * Builds the card of a webhook message. It links to the web UI only when {@code ahem.public-base-url} was changed
 * from its local default, because a chat reader cannot open that one.
 */
@ApplicationScoped
public class ChatCards {

    private static final String FOOTER = "Ahem";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'")
            .withZone(ZoneOffset.UTC);

    private final OAuthConfig config;

    public ChatCards(OAuthConfig config) {
        this.config = config;
    }

    /**
     * @param path the page of the web UI that explains the event
     * @param fields {@code null} entries are left out
     */
    public List<ChatAttachment> card(Severity severity, String title, String path, String text, Instant at,
            ChatField... fields) {
        List<ChatField> shown = new ArrayList<>(Stream.of(fields).filter(Objects::nonNull).toList());
        shown.add(ChatField.trusted("When", WHEN.format(at)));
        return List.of(new ChatAttachment(severity.colour(), title, link(path), text, List.copyOf(shown), FOOTER,
                at.getEpochSecond(), List.of("fields")));
    }

    private String link(String path) {
        String configured = config.publicBaseUrl();
        if (configured == null) {
            return null;
        }
        String base = configured.strip();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base.isEmpty() || base.equals(OAuthConfig.DEFAULT_PUBLIC_BASE_URL) ? null : base + path;
    }
}
