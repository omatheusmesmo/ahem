package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaContainerResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaDetailsResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.RecentMedia;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.RecentMediaResponse;
import dev.omatheusmesmo.ahem.application.media.MediaVariantService;
import dev.omatheusmesmo.ahem.application.network.instagram.InstagramNetworkConfig;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.Secret;

/**
 * The feed post calls shared by the image and carousel publishers: the public JPEG link, the
 * publish call guarded against duplicates, and the permalink lookup.
 */
@ApplicationScoped
class InstagramFeedPublishing {

    private static final String RECENT_MEDIA_FIELDS = "id,caption,timestamp";
    private static final String PERMALINK_FIELDS = "permalink";
    private static final int RECENT_MEDIA_LIMIT = 100;
    private static final Duration MEDIA_URL_TTL = Duration.ofHours(25);
    private static final Duration RECENT_MEDIA_LOOKBACK = Duration.ofMinutes(5);
    private static final Duration RECENT_MEDIA_LOOKAHEAD = Duration.ofMinutes(5);

    private final InstagramGraphApiClient graphApi;
    private final InstagramNetworkConfig config;
    private final MediaVariantService variants;
    private final PublicMediaLinks publicMediaLinks;

    InstagramFeedPublishing(
            @RestClient InstagramGraphApiClient graphApi,
            InstagramNetworkConfig config,
            MediaVariantService variants,
            PublicMediaLinks publicMediaLinks) {
        this.graphApi = graphApi;
        this.config = config;
        this.variants = variants;
        this.publicMediaLinks = publicMediaLinks;
    }

    String publicImageUrl(UUID ownerId, UUID assetId, UUID publicationId) {
        if (variants.prepareInstagramJpegForPublishing(ownerId, assetId).isEmpty()) {
            throw new DomainException("Instagram image asset could not be prepared");
        }
        return publicMediaLinks.issue(ownerId, assetId, publicationId, MEDIA_URL_TTL,
                MediaVariantService.INSTAGRAM_JPEG_VARIANT).url().toString();
    }

    /**
     * Publishes a finished container unless a recent media with the same caption shows that an
     * earlier attempt already did.
     */
    StepResult publishOnce(String igUserId, Secret accessToken, String containerId, String caption,
            Instant publishAttemptAt, Function<String, StepResult> published) {
        RecentMediaResponse recent = graphApi.recentMedia(
                config.apiVersion(), igUserId, RECENT_MEDIA_FIELDS, RECENT_MEDIA_LIMIT, accessToken.reveal());
        if (recent == null || recent.data() == null) {
            return new StepResult.NeedsAttention("Instagram could not confirm whether this publication already exists");
        }
        Instant earliest = publishAttemptAt.minus(RECENT_MEDIA_LOOKBACK);
        Instant latest = publishAttemptAt.plus(RECENT_MEDIA_LOOKAHEAD);
        for (RecentMedia media : recent.data()) {
            if (media == null || !caption.equals(Objects.requireNonNullElse(media.caption(), ""))) {
                continue;
            }
            Instant timestamp = parseTimestamp(media.timestamp());
            if (timestamp == null) {
                return new StepResult.NeedsAttention(
                        "Instagram returned a matching caption without a verifiable timestamp; review before retrying");
            }
            if (!timestamp.isBefore(earliest) && !timestamp.isAfter(latest)) {
                if (media.id() == null || media.id().isBlank()) {
                    return new StepResult.NeedsAttention(
                            "Instagram returned a matching post without an ID; review before retrying");
                }
                return published.apply(media.id());
            }
        }
        if (matchMayBeBeyondPage(recent.data(), earliest, RECENT_MEDIA_LIMIT)) {
            return new StepResult.NeedsAttention(
                    "Instagram returned a full recent-media page; review the account before retrying");
        }

        MediaContainerResponse response = graphApi.publishMedia(
                config.apiVersion(), igUserId, containerId, accessToken.reveal());
        if (response == null || response.id() == null || response.id().isBlank()) {
            return new StepResult.NeedsAttention(
                    "Instagram may have published the media without returning its ID; review before retrying");
        }
        return published.apply(response.id());
    }

    StepResult permalink(Publication publication, Secret accessToken) {
        String mediaId = publication.externalId();
        if (mediaId == null || mediaId.isBlank()) {
            return new StepResult.NeedsAttention("Instagram published media ID is missing; review the account");
        }
        MediaDetailsResponse response = graphApi.mediaDetails(
                config.apiVersion(), mediaId, PERMALINK_FIELDS, accessToken.reveal());
        if (response == null || response.permalink() == null || response.permalink().isBlank()) {
            return new StepResult.Retryable("Instagram has not returned the publication permalink yet");
        }
        return StepResult.Done.published(mediaId, "PUBLISHED", mediaId, response.permalink());
    }

    /**
     * Whether a page without a match leaves open that the match is further back. A page shorter than
     * {@code pageSize} never does. A full one does unless every entry has a readable timestamp and at
     * least one is before {@code windowStart}. The order of the entries does not matter, because
     * Meta documents none; a full page is only assumed to hold the newest media of the account.
     */
    static boolean matchMayBeBeyondPage(List<RecentMedia> page, Instant windowStart, int pageSize) {
        if (page.size() < pageSize) {
            return false;
        }
        boolean reachesPastWindow = false;
        for (RecentMedia media : page) {
            Instant timestamp = media == null ? null : parseTimestamp(media.timestamp());
            if (timestamp == null) {
                return true;
            }
            reachesPastWindow |= timestamp.isBefore(windowStart);
        }
        return !reachesPastWindow;
    }

    static Instant parseTimestamp(String timestamp) {
        if (timestamp == null || timestamp.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(timestamp);
        } catch (DateTimeParseException ignored) {
            String normalized = timestamp.replaceFirst("([+-]\\d{2})(\\d{2})$", "$1:$2");
            try {
                return OffsetDateTime.parse(normalized).toInstant();
            } catch (DateTimeParseException invalid) {
                return null;
            }
        }
    }
}
