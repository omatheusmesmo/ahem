package dev.omatheusmesmo.ahem.application.web;

import java.util.List;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * What the composer templates render. Everything is a plain string or flag, so that no template has to
 * decide anything about a network.
 */
@RegisterForReflection
public record ComposePage(String postId, String postTitle, String seriesSlug, String zoneId, String revision,
        String title, String body, boolean aiGenerated, MediaList media, Library library, List<Card> cards,
        List<Problem> problems, List<Finding> findings, boolean titleInvalid, boolean bodyInvalid) {

    /**
     * @param scope {@code base} or the id of the account the list belongs to
     */
    @RegisterForReflection
    public record MediaList(String scope, List<Media> files) {
    }

    @RegisterForReflection
    public record Media(String id, String name, String contentType, boolean image, boolean video, String url,
            String altText, boolean focusUp, boolean focusDown, boolean removed) {
    }

    @RegisterForReflection
    public record Library(int page, int shownPage, boolean previous, boolean next, List<Media> files) {
    }

    @RegisterForReflection
    public record Card(String id, String handle, String network, String status, boolean selected, boolean custom,
            boolean ownMedia, boolean keepItems, boolean x, boolean youTube, boolean single, String madeForKids,
            List<Choice> formats, String scheduledAt, String title, String text, MediaList media,
            List<Finding> findings, Plan plan, boolean formatInvalid, boolean timeInvalid, boolean titleInvalid,
            boolean textInvalid) {
    }

    @RegisterForReflection
    public record Choice(String value, String label, boolean selected) {
    }

    @RegisterForReflection
    public record Plan(String format, List<Item> items) {
    }

    @RegisterForReflection
    public record Item(String label, String title, String titleCounter, String text, String counter, boolean over,
            List<Media> media, String altText) {
    }

    @RegisterForReflection
    public record Finding(String severity, String label, String message) {
    }

    /**
     * @param anchor the id of the element the message is about
     */
    @RegisterForReflection
    public record Problem(String anchor, String message) {
    }

    /**
     * What creating the drafts did.
     *
     * @param blocked nothing was written because of an error
     */
    @RegisterForReflection
    public record Result(boolean blocked, List<Outcome> created, List<Outcome> updated, List<Outcome> skipped,
            List<Outcome> refused) {
    }

    @RegisterForReflection
    public record Outcome(String account, String publicationId, String reason) {
    }

    @RegisterForReflection
    public record PostLink(String id, String title, String plannedDate) {
    }

    @RegisterForReflection
    public record PostLinks(List<PostLink> posts, int previousPage, int nextPage, boolean previous, boolean next) {
    }
}
