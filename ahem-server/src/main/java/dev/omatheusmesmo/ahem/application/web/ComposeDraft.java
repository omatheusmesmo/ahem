package dev.omatheusmesmo.ahem.application.web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * The composer form as it was filled in, not yet checked. Every edit returns a new draft and saves nothing.
 *
 * @param revision the stored revision the form was rendered from, {@code null} when there was none
 * @param cards the accounts of the form, in the order they were submitted
 */
public record ComposeDraft(Long revision, String title, String body, boolean aiGenerated, List<UUID> media,
        Map<UUID, Card> cards, int libraryPage) {

    public ComposeDraft {
        media = List.copyOf(media);
        cards = Collections.unmodifiableMap(new LinkedHashMap<>(cards));
    }

    /**
     * @param custom whether the text, title or media of this account differ from the base
     * @param ownMedia whether {@code media} replaces the base media, also when it is empty
     * @param keepItems whether the stored item list, which the form cannot edit, stays
     */
    public record Card(UUID accountId, boolean selected, boolean custom, String format, String scheduledAt,
            boolean single, Boolean madeForKids, String title, String text, boolean ownMedia, List<UUID> media,
            boolean keepItems) {

        public Card {
            media = List.copyOf(media);
        }

        public static Card unselected(UUID accountId) {
            return new Card(accountId, false, false, "", "", false, null, "", "", false, List.of(), false);
        }

        private Card withMedia(List<UUID> next) {
            return new Card(accountId, selected, custom, format, scheduledAt, single, madeForKids, title, text,
                    ownMedia, next, keepItems);
        }
    }

    /** Opens the override fields of one account. */
    public ComposeDraft customise(UUID accountId) {
        return changing(accountId, card -> new Card(card.accountId(), card.selected(), true, card.format(),
                card.scheduledAt(), card.single(), card.madeForKids(), card.title(), card.text(), card.ownMedia(),
                card.media(), card.keepItems()));
    }

    /** Drops every override of one account. */
    public ComposeDraft backToBase(UUID accountId) {
        return changing(accountId, card -> new Card(card.accountId(), card.selected(), false, card.format(),
                card.scheduledAt(), card.single(), card.madeForKids(), "", "", false, List.of(), false));
    }

    /** Gives one account its own media list, starting from the base one. */
    public ComposeDraft ownMedia(UUID accountId) {
        return changing(accountId, card -> new Card(card.accountId(), card.selected(), true, card.format(),
                card.scheduledAt(), card.single(), card.madeForKids(), card.title(), card.text(), true, media,
                card.keepItems()));
    }

    public ComposeDraft baseMedia(UUID accountId) {
        return changing(accountId, card -> new Card(card.accountId(), card.selected(), card.custom(), card.format(),
                card.scheduledAt(), card.single(), card.madeForKids(), card.title(), card.text(), false, List.of(),
                card.keepItems()));
    }

    /**
     * Moves one file up or down, or removes it with a step of {@code 0}.
     *
     * @param accountId {@code null} for the base media
     */
    public ComposeDraft moveMedia(UUID accountId, UUID mediaId, int step) {
        if (accountId == null) {
            return withBaseMedia(moved(media, mediaId, step));
        }
        return changing(accountId, card -> card.withMedia(moved(card.media(), mediaId, step)));
    }

    public ComposeDraft onLibraryPage(int page) {
        return new ComposeDraft(revision, title, body, aiGenerated, media, cards, page);
    }

    public ComposeDraft atRevision(Long stored) {
        return new ComposeDraft(stored, title, body, aiGenerated, media, cards, libraryPage);
    }

    private static List<UUID> moved(List<UUID> list, UUID mediaId, int step) {
        List<UUID> next = new ArrayList<>(list);
        int from = next.indexOf(mediaId);
        if (from < 0) {
            return list;
        }
        if (step == 0) {
            next.remove(from);
        } else {
            int to = Math.clamp(from + (long) Integer.signum(step), 0, next.size() - 1);
            Collections.swap(next, from, to);
        }
        return next;
    }

    private ComposeDraft withBaseMedia(List<UUID> next) {
        return new ComposeDraft(revision, title, body, aiGenerated, next, cards, libraryPage);
    }

    private ComposeDraft changing(UUID accountId, UnaryOperator<Card> change) {
        Card card = cards.get(accountId);
        if (card == null) {
            return this;
        }
        Map<UUID, Card> next = new LinkedHashMap<>(cards);
        next.put(accountId, change.apply(card));
        return new ComposeDraft(revision, title, body, aiGenerated, media, next, libraryPage);
    }
}
