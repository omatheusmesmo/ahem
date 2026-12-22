package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.ws.rs.core.MultivaluedMap;

import dev.omatheusmesmo.ahem.application.web.ComposeDraft;
import dev.omatheusmesmo.ahem.domain.DomainException;

/**
 * Reads the composer form, whose field names end with the account they belong to, and applies the button
 * that only rearranges it.
 */
final class ComposeForm {

    private static final String BASE = "base";
    private static final int MAX_LIBRARY_PAGE = 10_000;

    private final MultivaluedMap<String, String> fields;

    private ComposeForm(MultivaluedMap<String, String> fields) {
        this.fields = fields;
    }

    static ComposeDraft read(MultivaluedMap<String, String> fields) {
        return new ComposeForm(fields).draft();
    }

    /**
     * The draft after a button such as {@code up:base:<media>} or {@code customise:<account>}. Any other
     * action leaves it as it is.
     */
    static ComposeDraft edit(ComposeDraft draft, String action) {
        String[] parts = action.split(":", 3);
        return switch (parts[0]) {
            case "up" -> move(draft, parts, -1);
            case "down" -> move(draft, parts, 1);
            case "remove" -> move(draft, parts, 0);
            case "customise" -> draft.customise(id(part(parts, 1)));
            case "base" -> draft.backToBase(id(part(parts, 1)));
            case "own-media" -> draft.ownMedia(id(part(parts, 1)));
            case "base-media" -> draft.baseMedia(id(part(parts, 1)));
            case "library-previous" -> draft.onLibraryPage(page(draft.libraryPage() - 1L));
            case "library-next" -> draft.onLibraryPage(page(draft.libraryPage() + 1L));
            default -> draft;
        };
    }

    private static ComposeDraft move(ComposeDraft draft, String[] parts, int step) {
        String scope = part(parts, 1);
        return draft.moveMedia(BASE.equals(scope) ? null : id(scope), id(part(parts, 2)), step);
    }

    private static String part(String[] parts, int index) {
        return index < parts.length ? parts[index] : "";
    }

    private ComposeDraft draft() {
        Map<UUID, ComposeDraft.Card> cards = new LinkedHashMap<>();
        for (String account : all("account")) {
            UUID accountId = id(account);
            cards.put(accountId, card(accountId));
        }
        return new ComposeDraft(revision(), text("title"), text("body"), flag("aiGenerated"), media(BASE), cards,
                page(number(text("libraryPage"))));
    }

    private ComposeDraft.Card card(UUID accountId) {
        String suffix = "-" + accountId;
        if (!flag("target" + suffix)) {
            return ComposeDraft.Card.unselected(accountId);
        }
        return new ComposeDraft.Card(accountId, true, flag("custom" + suffix), text("format" + suffix),
                text("scheduledAt" + suffix), flag("single" + suffix), choice(text("madeForKids" + suffix)),
                text("title" + suffix), text("text" + suffix), flag("ownMedia" + suffix),
                media(accountId.toString()), flag("keepItems" + suffix));
    }

    /** The files already listed, in their order, followed by the ones just ticked. */
    private List<UUID> media(String scope) {
        Set<UUID> media = new LinkedHashSet<>();
        all("media-" + scope).forEach(value -> media.add(id(value)));
        all("addMedia-" + scope).forEach(value -> media.add(id(value)));
        return new ArrayList<>(media);
    }

    private Long revision() {
        String raw = text("revision");
        if (raw.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(raw);
        } catch (NumberFormatException invalid) {
            throw new DomainException("The form is incomplete: reload the page.");
        }
    }

    private List<String> all(String name) {
        List<String> values = fields.get(name);
        return values == null ? List.of() : values;
    }

    private String text(String name) {
        String value = fields.getFirst(name);
        return value == null ? "" : value.replace("\r\n", "\n");
    }

    private boolean flag(String name) {
        return "true".equals(fields.getFirst(name));
    }

    private static Boolean choice(String value) {
        return switch (value) {
            case "true" -> Boolean.TRUE;
            case "false" -> Boolean.FALSE;
            default -> null;
        };
    }

    private static long number(String raw) {
        try {
            return raw.isBlank() ? 0 : Long.parseLong(raw);
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }

    private static int page(long requested) {
        return (int) Math.clamp(requested, 0L, MAX_LIBRARY_PAGE);
    }

    private static UUID id(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            throw new DomainException("The form is incomplete: reload the page.");
        }
    }
}
