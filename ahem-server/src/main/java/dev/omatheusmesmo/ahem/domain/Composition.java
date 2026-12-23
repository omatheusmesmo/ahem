package dev.omatheusmesmo.ahem.domain;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The base content of a post and the accounts that should receive it.
 *
 * @param revision counter owned by the persistence adapter, {@code null} until the composition is stored
 */
public record Composition(UUID postId, String title, String body, boolean aiGenerated, List<UUID> media,
        List<CompositionTarget> targets, Long revision) {

    public static final int MAX_TARGETS = 20;
    public static final int MAX_MEDIA = 20;

    public Composition {
        Objects.requireNonNull(postId, "postId");
        Objects.requireNonNull(body, "body");
        title = title == null || title.isBlank() ? null : title;
        media = List.copyOf(media);
        targets = List.copyOf(targets);
        if (media.size() > MAX_MEDIA) {
            throw new DomainException("A composition takes at most " + MAX_MEDIA + " media files, got " + media.size());
        }
        if (targets.size() > MAX_TARGETS) {
            throw new DomainException("A composition takes at most " + MAX_TARGETS + " targets, got " + targets.size());
        }
        if (targets.stream().map(CompositionTarget::accountId).distinct().count() != targets.size()) {
            throw new DomainException("An account can be a target of a composition only once");
        }
    }

    /** Every media asset the composition names, in the base content or in an override. */
    public Stream<UUID> mediaIds() {
        Stream<UUID> overridden = targets.stream()
                .flatMap(target -> Stream.concat(
                        target.media() == null ? Stream.empty() : target.media().stream(),
                        target.items() == null ? Stream.empty()
                                : target.items().stream()
                                        .flatMap(item -> item.media().stream())
                                        .map(PublicationItemMedia::mediaAssetId)));
        return Stream.concat(media.stream(), overridden);
    }

    public Composition atRevision(long newRevision) {
        return new Composition(postId, title, body, aiGenerated, media, targets, newRevision);
    }
}
