package dev.omatheusmesmo.ahem.application.content;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaConstraintPolicy;
import dev.omatheusmesmo.ahem.domain.MediaConstraints;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@ApplicationScoped
public class PublicationValidator {

    private static final int LINKEDIN_MAX_TEXT = 3000;
    private static final int INSTAGRAM_MAX_TEXT = 2200;
    private static final int YOUTUBE_MAX_TITLE = 100;
    private static final int YOUTUBE_MAX_DESCRIPTION = 5000;
    private static final long X_IMAGE_MAX_BYTES = 5L * 1024L * 1024L;
    private static final long X_VIDEO_MAX_BYTES = 512L * 1024L * 1024L;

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

    public SocialAccount requireMatchingAccount(UUID accountId, PublicationFormat format) {
        SocialAccount account = accounts.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("There is no social account " + accountId));
        if (account.network() != format.network()) {
            throw new DomainException("Format " + format + " requires network " + format.network()
                    + ", but account belongs to " + account.network());
        }
        return account;
    }

    public void requirePostIfPresent(UUID postId) {
        if (postId != null && posts.findById(postId).isEmpty()) {
            throw new ResourceNotFoundException("There is no post " + postId);
        }
    }

    public void requireFutureSchedule(Instant scheduledAt) {
        if (scheduledAt != null && !scheduledAt.isAfter(clock.instant())) {
            throw new DomainException("Scheduled time must be in the future");
        }
    }

    public void validateContent(PublicationFormat format, List<PublicationItem> items) {
        if (items == null || items.isEmpty()) {
            throw new DomainException("A publication needs at least one item");
        }
        MediaConstraints constraints = MediaConstraintPolicy.forFormat(format);
        int totalMedia = 0;
        for (PublicationItem item : items) {
            totalMedia += item.media().size();
        }
        constraints.validateItemCount(totalMedia);

        List<MediaAsset> primaryAssets = new ArrayListAssets().resolveAndValidate(items, constraints);
        switch (format) {
            case X_THREAD -> validateXThread(items);
            case LINKEDIN_DOCUMENT -> validateLinkedInDocument(items, primaryAssets);
            case LINKEDIN_VIDEO -> validateVideoFormat("LINKEDIN_VIDEO", items, LINKEDIN_MAX_TEXT, false, primaryAssets);
            case INSTAGRAM_CAROUSEL -> validateInstagramCarousel(items, primaryAssets);
            case INSTAGRAM_REEL -> validateVideoFormat("INSTAGRAM_REEL", items, INSTAGRAM_MAX_TEXT, false, primaryAssets);
            case YOUTUBE_SHORT -> validateVideoFormat("YOUTUBE_SHORT", items, YOUTUBE_MAX_DESCRIPTION, true, primaryAssets);
            case YOUTUBE_VIDEO -> validateVideoFormat("YOUTUBE_VIDEO", items, YOUTUBE_MAX_DESCRIPTION, true, primaryAssets);
        }
    }

    private void validateXThread(List<PublicationItem> items) {
        int videoItems = 0;
        for (PublicationItem item : items) {
            if (item.text().isBlank() && item.media().isEmpty()) {
                throw new DomainException("X thread item at position " + item.position() + " cannot be empty");
            }
            int len = XTextLength.length(item.text());
            if (len > XTextLength.MAX_LENGTH) {
                throw new DomainException("X item at position " + item.position() + " exceeds "
                        + XTextLength.MAX_LENGTH + " characters (got " + len + ")");
            }
            if (item.media().size() > 4) {
                throw new DomainException("X item at position " + item.position() + " allows at most 4 media items");
            }
            boolean itemVideo = false;
            for (PublicationItemMedia mediaRef : item.media()) {
                MediaAsset asset = mediaAssets.findById(mediaRef.mediaAssetId())
                        .orElseThrow(() -> new ResourceNotFoundException("There is no media asset "
                                + mediaRef.mediaAssetId()));
                if ("video/mp4".equals(asset.contentType())) {
                    if (asset.sizeBytes() > X_VIDEO_MAX_BYTES) {
                        throw new DomainException("X video exceeds " + X_VIDEO_MAX_BYTES + " bytes");
                    }
                    itemVideo = true;
                } else if ("image/png".equals(asset.contentType()) || "image/jpeg".equals(asset.contentType())) {
                    if (asset.sizeBytes() > X_IMAGE_MAX_BYTES) {
                        throw new DomainException("X image exceeds " + X_IMAGE_MAX_BYTES + " bytes");
                    }
                }
            }
            if (itemVideo && item.media().size() > 1) {
                throw new DomainException("X item at position " + item.position()
                        + " cannot mix video with other media");
            }
            if (itemVideo) {
                videoItems++;
            }
        }
        if (videoItems > 1) {
            throw new DomainException("X thread allows at most one video across all items");
        }
    }

    private void validateLinkedInDocument(List<PublicationItem> items, List<MediaAsset> primaryAssets) {
        PublicationItem item = requireSingleItem("LINKEDIN_DOCUMENT", items);
        if (item.title() == null || item.title().isBlank()) {
            throw new DomainException("LINKEDIN_DOCUMENT requires a non-blank title");
        }
        if (item.text().length() > LINKEDIN_MAX_TEXT) {
            throw new DomainException("LinkedIn commentary exceeds " + LINKEDIN_MAX_TEXT + " characters");
        }
        long pdfCount = primaryAssets.stream().filter(a -> "application/pdf".equals(a.contentType())).count();
        if (pdfCount != 1 || primaryAssets.size() != 1) {
            throw new DomainException("LINKEDIN_DOCUMENT requires exactly one PDF attachment");
        }
    }

    private void validateInstagramCarousel(List<PublicationItem> items, List<MediaAsset> primaryAssets) {
        PublicationItem item = requireSingleItem("INSTAGRAM_CAROUSEL", items);
        if (item.text().length() > INSTAGRAM_MAX_TEXT) {
            throw new DomainException("Instagram caption exceeds " + INSTAGRAM_MAX_TEXT + " characters");
        }
        if (primaryAssets.isEmpty() || primaryAssets.size() > 10) {
            throw new DomainException("INSTAGRAM_CAROUSEL requires between 1 and 10 image attachments");
        }
        for (MediaAsset asset : primaryAssets) {
            if (!"image/png".equals(asset.contentType()) && !"image/jpeg".equals(asset.contentType())) {
                throw new DomainException("INSTAGRAM_CAROUSEL accepts only PNG or JPEG images");
            }
        }
    }

    private void validateVideoFormat(String label, List<PublicationItem> items, int maxText, boolean requireTitle,
            List<MediaAsset> primaryAssets) {
        PublicationItem item = requireSingleItem(label, items);
        if (requireTitle) {
            if (item.title() == null || item.title().isBlank()) {
                throw new DomainException(label + " requires a non-blank title");
            }
            if (item.title().length() > YOUTUBE_MAX_TITLE) {
                throw new DomainException(label + " title exceeds " + YOUTUBE_MAX_TITLE + " characters");
            }
            if (item.title().indexOf('<') >= 0 || item.title().indexOf('>') >= 0) {
                throw new DomainException(label + " title cannot contain '<' or '>'");
            }
        }
        if (item.text().length() > maxText) {
            throw new DomainException(label + " text exceeds " + maxText + " characters");
        }
        long videoCount = primaryAssets.stream().filter(a -> "video/mp4".equals(a.contentType())).count();
        if (videoCount != 1 || primaryAssets.size() != 1) {
            throw new DomainException(label + " requires exactly one primary video attachment");
        }
    }

    private static PublicationItem requireSingleItem(String formatName, List<PublicationItem> items) {
        if (items.size() != 1) {
            throw new DomainException(formatName + " requires exactly one item, got " + items.size());
        }
        return items.getFirst();
    }

    private final class ArrayListAssets {

        List<MediaAsset> resolveAndValidate(List<PublicationItem> items, MediaConstraints constraints) {
            List<MediaAsset> primaryAssets = new java.util.ArrayList<>();
            for (PublicationItem item : items) {
                int thumbnails = 0;
                for (PublicationItemMedia attachment : item.media()) {
                    MediaAsset asset = mediaAssets.findById(attachment.mediaAssetId())
                            .orElseThrow(() -> new ResourceNotFoundException(
                                    "There is no media asset " + attachment.mediaAssetId()));
                    constraints.validate(asset);
                    if (attachment.role() == MediaRole.THUMBNAIL) {
                        if (!"image/png".equals(asset.contentType()) && !"image/jpeg".equals(asset.contentType())) {
                            throw new DomainException("Thumbnail must be PNG or JPEG");
                        }
                        thumbnails++;
                        if (thumbnails > 1) {
                            throw new DomainException("At most one thumbnail is allowed per item");
                        }
                    } else {
                        primaryAssets.add(asset);
                    }
                }
            }
            return primaryAssets;
        }
    }
}
