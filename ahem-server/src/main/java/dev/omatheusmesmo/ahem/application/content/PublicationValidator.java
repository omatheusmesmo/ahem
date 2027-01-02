package dev.omatheusmesmo.ahem.application.content;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.media.InstagramImagePolicy;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaConstraintPolicy;
import dev.omatheusmesmo.ahem.domain.MediaConstraints;
import dev.omatheusmesmo.ahem.domain.MediaPurgedException;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.RejectedFieldException;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@ApplicationScoped
public class PublicationValidator {

    static final int LINKEDIN_MAX_ALT_TEXT = 1000;
    static final long LINKEDIN_IMAGE_PIXEL_LIMIT = 36_152_320L;
    static final int INSTAGRAM_MAX_ALT_TEXT = 1000;
    public static final long YOUTUBE_MAX_THUMBNAIL_BYTES = 50L * 1024 * 1024;
    private static final Pattern INSTAGRAM_MENTION = Pattern.compile("(?<![\\p{L}\\p{N}_.])@[\\p{L}\\p{N}_]");

    private final SocialAccountRepository accounts;
    private final PostRepository posts;
    private final MediaAssetRepository mediaAssets;
    private final Clock clock;

    PublicationValidator(SocialAccountRepository accounts, PostRepository posts, MediaAssetRepository mediaAssets,
            Clock clock) {
        this.accounts = accounts;
        this.posts = posts;
        this.mediaAssets = mediaAssets;
        this.clock = clock;
    }

    public SocialAccount requireMatchingAccount(UUID ownerId, UUID accountId, PublicationFormat format) {
        SocialAccount account = accounts.findById(ownerId, accountId)
                .orElseThrow(() -> new ResourceNotFoundException("There is no social account " + accountId));
        if (account.network() != format.network()) {
            throw new DomainException("Format " + format + " requires network " + format.network()
                    + ", but account belongs to " + account.network());
        }
        return account;
    }

    public void requirePostIfPresent(UUID ownerId, UUID postId) {
        if (postId != null && posts.findById(ownerId, postId).isEmpty()) {
            throw new ResourceNotFoundException("There is no post " + postId);
        }
    }

    public void requireFutureSchedule(Instant scheduledAt) {
        if (scheduledAt != null && !scheduledAt.isAfter(clock.instant())) {
            throw new DomainException("Scheduled time must be in the future");
        }
    }

    public void validateContent(UUID ownerId, UUID accountId, PublicationFormat format,
            List<PublicationItem> items) {
        boolean longPosts = accounts.findById(ownerId, accountId).map(SocialAccount::longPosts).orElse(false);
        validateContent(ownerId, format, items, longPosts);
    }

    /** Validates against the limits of an account without long posts. */
    public void validateContent(UUID ownerId, PublicationFormat format, List<PublicationItem> items) {
        validateContent(ownerId, format, items, false);
    }

    private void validateContent(UUID ownerId, PublicationFormat format, List<PublicationItem> items,
            boolean longPosts) {
        if (items == null || items.isEmpty()) {
            throw new DomainException("A publication needs at least one item");
        }
        MediaConstraints constraints = MediaConstraintPolicy.forFormat(format);
        int totalMedia = 0;
        for (PublicationItem item : items) {
            totalMedia += item.media().size();
        }
        constraints.validateItemCount(totalMedia);
        requireAltTextSupport(format, items);
        requireAllowedCharacters(format, items);

        List<MediaAsset> primaryAssets = new ArrayListAssets().resolveAndValidate(ownerId, items, constraints, format);
        switch (format) {
            case X_THREAD -> validateXThread(items, longPosts);
            case LINKEDIN_DOCUMENT -> validateLinkedInDocument(items, primaryAssets);
            case LINKEDIN_VIDEO -> validateVideoFormat(ownerId, format, items, primaryAssets);
            case LINKEDIN_POST -> validateLinkedInPost(items, primaryAssets);
            case INSTAGRAM_CAROUSEL -> validateInstagramCarousel(items, primaryAssets, constraints);
            case INSTAGRAM_REEL -> validateInstagramReel(ownerId, items, primaryAssets, constraints);
            case INSTAGRAM_IMAGE -> validateInstagramImage(items, primaryAssets, constraints);
            case YOUTUBE_SHORT, YOUTUBE_VIDEO -> validateVideoFormat(ownerId, format, items, primaryAssets);
        }
    }

    private static void requireAllowedCharacters(PublicationFormat format, List<PublicationItem> items) {
        FormatLimits limits = FormatLimits.of(format);
        for (PublicationItem item : items) {
            requireAllowed(limits, "title", item, item.title());
            requireAllowed(limits, "text", item, item.text());
        }
    }

    private static void requireAllowed(FormatLimits limits, String field, PublicationItem item, String value) {
        if (limits.refuses(value)) {
            throw new RejectedFieldException(field + "-" + item.position(),
                    limits.format() + " " + field + " cannot contain " + limits.forbiddenList());
        }
    }

    private void validateXThread(List<PublicationItem> items, boolean longPosts) {
        int maxLength = XTextLength.maxLength(longPosts);
        for (PublicationItem item : items) {
            if (item.text().isBlank() && item.media().isEmpty()) {
                throw new RejectedFieldException("text-" + item.position(),
                        "X thread item at position " + item.position() + " cannot be empty");
            }
            int len = XTextLength.length(item.text());
            if (len > maxLength) {
                throw new RejectedFieldException("text-" + item.position(),
                        "X item at position " + item.position() + " exceeds "
                                + maxLength + " characters (got " + len + ")");
            }
            int maxMedia = FormatLimits.of(PublicationFormat.X_THREAD).maxMediaPerItem();
            if (item.media().size() > maxMedia) {
                throw new DomainException(
                        "X item at position " + item.position() + " allows at most " + maxMedia + " media items");
            }
        }
    }

    private void validateLinkedInDocument(List<PublicationItem> items, List<MediaAsset> primaryAssets) {
        PublicationItem item = requireSingleItem("LINKEDIN_DOCUMENT", items);
        if (item.title() == null || item.title().isBlank()) {
            throw new RejectedFieldException("title-" + item.position(), "LINKEDIN_DOCUMENT requires a non-blank title");
        }
        requireLinkedInCommentary(PublicationFormat.LINKEDIN_DOCUMENT, item);
        long pdfCount = primaryAssets.stream().filter(a -> "application/pdf".equals(a.contentType())).count();
        if (pdfCount != 1 || primaryAssets.size() != 1) {
            throw new DomainException("LINKEDIN_DOCUMENT requires exactly one PDF attachment");
        }
    }

    private void validateLinkedInPost(List<PublicationItem> items, List<MediaAsset> primaryAssets) {
        PublicationItem item = requireSingleItem("LINKEDIN_POST", items);
        if (item.text().isBlank()) {
            throw new RejectedFieldException("text-" + item.position(), "LINKEDIN_POST requires a non-blank text");
        }
        requireLinkedInCommentary(PublicationFormat.LINKEDIN_POST, item);
        if (primaryAssets.size() != item.media().size()) {
            throw new DomainException("LINKEDIN_POST accepts only PNG or JPEG images, without a thumbnail");
        }
        for (MediaAsset image : primaryAssets) {
            requireLinkedInPixels(image);
        }
        if (item.altText() != null
                && (item.media().size() != 1 || item.media().getFirst().altText() != null)) {
            throw new DomainException("LINKEDIN_POST takes the alt text of the item only for a single image "
                    + "that has none of its own; set altText on each media attachment");
        }
        requireAltTextLength("altText-" + item.position(), item.altText());
        for (PublicationItemMedia attachment : item.media()) {
            requireAltTextLength("altText-" + item.position() + "-" + attachment.position(), attachment.altText());
        }
    }

    private static void requireLinkedInCommentary(PublicationFormat format, PublicationItem item) {
        FormatLimits limits = FormatLimits.of(format);
        if (limits.textUnit().measure(item.text()) > limits.maxText()) {
            throw new RejectedFieldException("text-" + item.position(),
                    "LinkedIn commentary exceeds " + limits.maxText() + " characters");
        }
    }

    private static void requireLinkedInPixels(MediaAsset image) {
        if (image.width() == null || image.height() == null) {
            throw new DomainException("Image dimensions could not be verified for LINKEDIN_POST");
        }
        if ((long) image.width() * image.height() >= LINKEDIN_IMAGE_PIXEL_LIMIT) {
            throw new DomainException("LinkedIn images must have fewer than " + LINKEDIN_IMAGE_PIXEL_LIMIT
                    + " pixels, got " + image.width() + "x" + image.height());
        }
    }

    private static void requireAltTextLength(String field, String altText) {
        if (altText != null && altText.codePointCount(0, altText.length()) > LINKEDIN_MAX_ALT_TEXT) {
            throw new RejectedFieldException(field, "Alt text exceeds " + LINKEDIN_MAX_ALT_TEXT + " characters");
        }
    }

    private void validateInstagramCarousel(List<PublicationItem> items, List<MediaAsset> primaryAssets,
            MediaConstraints constraints) {
        PublicationItem item = requireSingleItem("INSTAGRAM_CAROUSEL", items);
        constraints.validateCaption(item.text());
        if (primaryAssets.isEmpty() || primaryAssets.size() > constraints.maxItems()) {
            throw new DomainException(
                    "INSTAGRAM_CAROUSEL requires between 1 and " + constraints.maxItems() + " image attachments");
        }
        for (MediaAsset asset : primaryAssets) {
            if (!"image/png".equals(asset.contentType()) && !"image/jpeg".equals(asset.contentType())) {
                throw new DomainException("INSTAGRAM_CAROUSEL accepts only PNG or JPEG images");
            }
        }
    }

    private void validateInstagramImage(List<PublicationItem> items, List<MediaAsset> primaryAssets,
            MediaConstraints constraints) {
        PublicationItem item = requireSingleItem("INSTAGRAM_IMAGE", items);
        constraints.validateCaption(item.text());
        int maxMentions = FormatLimits.of(PublicationFormat.INSTAGRAM_IMAGE).maxMentions();
        if (mentions(item.text()) > maxMentions) {
            throw new RejectedFieldException("text-" + item.position(), "Caption exceeds " + maxMentions + " @ mentions");
        }
        if (item.altText() != null
                && item.altText().codePointCount(0, item.altText().length()) > INSTAGRAM_MAX_ALT_TEXT) {
            throw new RejectedFieldException("altText-" + item.position(),
                    "Alt text exceeds " + INSTAGRAM_MAX_ALT_TEXT + " characters");
        }
        if (primaryAssets.size() != 1 || item.media().size() != 1) {
            throw new DomainException("INSTAGRAM_IMAGE requires exactly one PNG or JPEG image attachment");
        }
        MediaAsset image = primaryAssets.getFirst();
        InstagramImagePolicy.validateDimensions(image.width(), image.height());
        if ("image/jpeg".equals(image.contentType())) {
            InstagramImagePolicy.validateJpeg(image.width(), image.height(), image.sizeBytes());
        }
    }

    public static long mentions(String caption) {
        return INSTAGRAM_MENTION.matcher(caption).results().count();
    }

    private static void requireAltTextSupport(PublicationFormat format, List<PublicationItem> items) {
        boolean onItem = items.stream().anyMatch(item -> item.altText() != null);
        boolean onMedia = items.stream()
                .flatMap(item -> item.media().stream())
                .anyMatch(media -> media.altText() != null);
        boolean linkedInPost = format == PublicationFormat.LINKEDIN_POST;
        if (onItem && !linkedInPost && format != PublicationFormat.INSTAGRAM_IMAGE) {
            throw new DomainException(
                    "Alt text is only supported for INSTAGRAM_IMAGE and LINKEDIN_POST; remove it from " + format);
        }
        if (onMedia && !linkedInPost) {
            throw new DomainException(
                    "Alt text on a media attachment is only supported for LINKEDIN_POST; remove it from " + format);
        }
    }

    private void validateInstagramReel(UUID ownerId, List<PublicationItem> items, List<MediaAsset> primaryAssets,
            MediaConstraints constraints) {
        PublicationItem item = requireSingleItem("INSTAGRAM_REEL", items);
        constraints.validateCaption(item.text());
        if (primaryAssets.size() != 1 || !isInstagramVideo(primaryAssets.getFirst().contentType())) {
            throw new DomainException("INSTAGRAM_REEL requires exactly one MP4 or MOV video attachment");
        }
        for (PublicationItemMedia attachment : item.media()) {
            if (attachment.role() == MediaRole.THUMBNAIL) {
                MediaAsset cover = mediaAssets.findById(ownerId, attachment.mediaAssetId())
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "There is no media asset " + attachment.mediaAssetId()));
                if (!"image/png".equals(cover.contentType()) && !"image/jpeg".equals(cover.contentType())) {
                    throw new DomainException("Instagram Reel covers must be PNG or JPEG images");
                }
                InstagramImagePolicy.validateReelCoverDimensions(cover.width(), cover.height());
                if (cover.sizeBytes() > InstagramImagePolicy.MAX_FILE_SIZE_BYTES) {
                    throw new DomainException("Instagram Reel covers must be no larger than 8 MiB");
                }
            }
        }
    }

    private void validateVideoFormat(UUID ownerId, PublicationFormat format, List<PublicationItem> items,
            List<MediaAsset> primaryAssets) {
        String label = format.name();
        FormatLimits limits = FormatLimits.of(format);
        boolean requireTitle = limits.titleRequired();
        PublicationItem item = requireSingleItem(label, items);
        if (requireTitle) {
            if (item.title() == null || item.title().isBlank()) {
                throw new RejectedFieldException("title-" + item.position(), label + " requires a non-blank title");
            }
            if (TextUnit.CODE_POINTS.measure(item.title()) > limits.maxTitle()) {
                throw new RejectedFieldException("title-" + item.position(),
                        label + " title exceeds " + limits.maxTitle() + " characters");
            }
        }
        if (limits.textUnit().measure(item.text()) > limits.maxText()) {
            throw new RejectedFieldException("text-" + item.position(),
                    label + " text exceeds " + limits.maxText() + " characters");
        }
        if (requireTitle) {
            for (PublicationItemMedia attachment : item.media()) {
                if (attachment.role() == MediaRole.THUMBNAIL) {
                    MediaAsset thumbnail = mediaAssets.findById(ownerId, attachment.mediaAssetId())
                            .orElseThrow(() -> new ResourceNotFoundException(
                                    "There is no media asset " + attachment.mediaAssetId()));
                    if (thumbnail.sizeBytes() > YOUTUBE_MAX_THUMBNAIL_BYTES) {
                        throw new DomainException(label + " thumbnail exceeds 50 MiB");
                    }
                }
            }
        }
        long videoCount = primaryAssets.stream().filter(a -> "video/mp4".equals(a.contentType())).count();
        if (videoCount != 1 || primaryAssets.size() != 1) {
            throw new DomainException(label + " requires exactly one primary video attachment");
        }
    }

    private static boolean isInstagramVideo(String contentType) {
        return "video/mp4".equals(contentType) || "video/quicktime".equals(contentType);
    }

    private static PublicationItem requireSingleItem(String formatName, List<PublicationItem> items) {
        if (items.size() != 1) {
            throw new DomainException(formatName + " requires exactly one item, got " + items.size());
        }
        return items.getFirst();
    }

    private final class ArrayListAssets {

        List<MediaAsset> resolveAndValidate(UUID ownerId, List<PublicationItem> items, MediaConstraints constraints,
                PublicationFormat format) {
            List<MediaAsset> primaryAssets = new ArrayList<>();
            for (PublicationItem item : items) {
                int thumbnails = 0;
                for (PublicationItemMedia attachment : item.media()) {
                    MediaAsset asset = mediaAssets.findById(ownerId, attachment.mediaAssetId())
                            .orElseThrow(() -> new ResourceNotFoundException(
                                    "There is no media asset " + attachment.mediaAssetId()));
                    asset.requireOwnedBy(ownerId);
                    if (asset.purged()) {
                        throw new MediaPurgedException(asset.id());
                    }
                    if (attachment.role() == MediaRole.THUMBNAIL) {
                        if (!"image/png".equals(asset.contentType()) && !"image/jpeg".equals(asset.contentType())) {
                            throw new DomainException("Thumbnail must be PNG or JPEG");
                        }
                        if (format != PublicationFormat.YOUTUBE_SHORT && format != PublicationFormat.YOUTUBE_VIDEO) {
                            constraints.validate(asset);
                        }
                        thumbnails++;
                        if (thumbnails > 1) {
                            throw new DomainException("At most one thumbnail is allowed per item");
                        }
                    } else {
                        constraints.validate(asset);
                        primaryAssets.add(asset);
                    }
                }
            }
            return primaryAssets;
        }
    }
}
