package dev.omatheusmesmo.ahem.application.content.composition;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.application.content.FormatLimits;
import dev.omatheusmesmo.ahem.application.content.PublicationValidator;
import dev.omatheusmesmo.ahem.application.content.XTextLength;
import dev.omatheusmesmo.ahem.domain.AudienceNotApplicableException;
import dev.omatheusmesmo.ahem.domain.Composition;
import dev.omatheusmesmo.ahem.domain.CompositionFinding;
import dev.omatheusmesmo.ahem.domain.CompositionTarget;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaConstraints;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;

/**
 * Adapts one composition to each of its targets. It is a pure function of its arguments: the same
 * composition, accounts and media metadata always give the same plan. It never shortens a text and never
 * leaves a chosen file out without an {@code ERROR} finding.
 */
public final class CompositionEngine {

    private static final String PDF = "application/pdf";
    private static final String PNG = "image/png";
    private static final String JPEG = "image/jpeg";
    private static final int MAX_DOCUMENT_PAGES = 300;
    private static final long MAX_PNG_SLIDE_PIXELS = 8_000_000;
    private static final long DOCUMENT_BYTES_PER_PAGE = 1024;

    private CompositionEngine() {
    }

    /**
     * @param postTitle used where a format requires a title and neither the composition nor the target has one
     * @param networks the network of each target account
     * @param assets every media asset the composition and its targets refer to
     */
    public static CompositionPlan plan(Composition composition, String postTitle, Map<UUID, Network> networks,
            Map<UUID, MediaAsset> assets) {
        return plan(composition, postTitle, networks, Set.of(), assets);
    }

    /**
     * @param longPostAccounts the target accounts that may write longer X posts than usual
     */
    public static CompositionPlan plan(Composition composition, String postTitle, Map<UUID, Network> networks,
            Set<UUID> longPostAccounts, Map<UUID, MediaAsset> assets) {
        List<CompositionFinding> findings = new ArrayList<>();
        List<CompositionPlan.Planned> publications = new ArrayList<>();
        Map<Network, Long> targetsPerNetwork = composition.targets().stream()
                .collect(Collectors.groupingBy(target -> networks.get(target.accountId()), Collectors.counting()));
        for (CompositionTarget target : composition.targets()) {
            Network network = networks.get(target.accountId());
            if (targetsPerNetwork.get(network) > 1) {
                findings.add(CompositionFinding.error(target.accountId(), "account",
                        "Only one account per network can receive a composition: the same content through two "
                                + network + " accounts counts as duplicate posting. Remove all but one."));
            }
            boolean longPosts = longPostAccounts.contains(target.accountId());
            publications.add(new Target(composition, target, network, longPosts, postTitle, assets, findings).plan());
        }
        warnUnusedMedia(composition, publications, assets, findings);
        return new CompositionPlan(publications, findings);
    }

    private static void warnUnusedMedia(Composition composition, List<CompositionPlan.Planned> publications,
            Map<UUID, MediaAsset> assets, List<CompositionFinding> findings) {
        if (composition.targets().isEmpty()) {
            return;
        }
        Set<String> accepted = new HashSet<>();
        publications.stream()
                .filter(publication -> publication.format() != null)
                .forEach(publication -> {
                    accepted.addAll(FormatLimits.of(publication.format()).media().acceptedContentTypes());
                    publication.slides().forEach(slide -> accepted.add(assets.get(slide).contentType()));
                });
        for (UUID id : composition.media()) {
            MediaAsset asset = assets.get(id);
            if (!accepted.contains(asset.contentType())) {
                findings.add(CompositionFinding.warning(null, "media",
                        "No selected target can use " + name(asset) + " (" + asset.contentType() + ")."));
            }
        }
    }

    static String name(MediaAsset asset) {
        return asset.originalFilename() + " (" + asset.id() + ")";
    }

    private static boolean isVideo(MediaAsset asset) {
        return asset.contentType().startsWith("video/");
    }

    private static boolean isImage(MediaAsset asset) {
        return asset.contentType().startsWith("image/");
    }

    private static boolean isVideoFormat(PublicationFormat format) {
        return switch (format) {
            case LINKEDIN_VIDEO, INSTAGRAM_REEL, YOUTUBE_SHORT, YOUTUBE_VIDEO -> true;
            case X_THREAD, LINKEDIN_DOCUMENT, LINKEDIN_POST, INSTAGRAM_CAROUSEL, INSTAGRAM_IMAGE -> false;
        };
    }

    private static boolean fits(PublicationFormat format, MediaAsset asset) {
        try {
            FormatLimits.of(format).media().validate(asset);
            return true;
        } catch (DomainException rejected) {
            return false;
        }
    }

    private static final class Target {

        private final Composition composition;
        private final CompositionTarget target;
        private final Network network;
        private final boolean longPosts;
        private final String postTitle;
        private final Map<UUID, MediaAsset> assets;
        private final List<CompositionFinding> findings;
        private List<MediaAsset> slides = List.of();

        private Target(Composition composition, CompositionTarget target, Network network, boolean longPosts,
                String postTitle, Map<UUID, MediaAsset> assets, List<CompositionFinding> findings) {
            this.composition = composition;
            this.target = target;
            this.network = network;
            this.longPosts = longPosts;
            this.postTitle = postTitle;
            this.assets = assets;
            this.findings = findings;
        }

        private CompositionPlan.Planned plan() {
            if (network.refusesAudience(target.madeForKids())) {
                error(AudienceNotApplicableException.FIELD, AudienceNotApplicableException.RULE);
            }
            PublicationFormat format = target.format() != null ? target.format() : defaultFormat();
            if (format == null) {
                return planned(null, List.of());
            }
            if (format.network() != network) {
                error("format", "Format " + format + " belongs to " + format.network() + ", but the account is on "
                        + network + ". Choose a " + network + " format or leave the format out.");
                return planned(null, List.of());
            }
            FormatLimits limits = FormatLimits.of(format, longPosts);
            slides = slidesFor(format);
            List<PublicationItem> items = target.items() != null ? target.items() : build(limits);
            check(limits, items);
            return planned(format, items);
        }

        private CompositionPlan.Planned planned(PublicationFormat format, List<PublicationItem> items) {
            return new CompositionPlan.Planned(target.accountId(), network, format, target.scheduledAt(),
                    target.madeForKids(), items, slides.stream().map(MediaAsset::id).toList());
        }

        /** The images of a document target that has no PDF of its own. Listed items are taken as given. */
        private List<MediaAsset> slidesFor(PublicationFormat format) {
            if (format != PublicationFormat.LINKEDIN_DOCUMENT || target.items() != null) {
                return List.of();
            }
            List<MediaAsset> media = chosenMedia();
            if (media.stream().anyMatch(asset -> PDF.equals(asset.contentType()))) {
                return List.of();
            }
            return media.stream()
                    .filter(asset -> PNG.equals(asset.contentType()) || JPEG.equals(asset.contentType()))
                    .toList();
        }

        private List<MediaAsset> chosenMedia() {
            if (target.items() != null) {
                return target.items().stream()
                        .flatMap(item -> item.media().stream())
                        .map(attachment -> assets.get(attachment.mediaAssetId()))
                        .toList();
            }
            List<UUID> ids = target.media() != null ? target.media() : composition.media();
            return ids.stream().map(assets::get).toList();
        }

        private PublicationFormat defaultFormat() {
            List<MediaAsset> media = chosenMedia();
            MediaAsset video = media.stream().filter(CompositionEngine::isVideo).findFirst().orElse(null);
            long images = media.stream().filter(CompositionEngine::isImage).count();
            boolean pdf = media.stream().anyMatch(asset -> PDF.equals(asset.contentType()));
            return switch (network) {
                case X -> chosen(PublicationFormat.X_THREAD, "X publishes every post as a thread");
                case LINKEDIN -> linkedInDefault(video, pdf, images);
                case INSTAGRAM -> instagramDefault(video, images);
                case YOUTUBE -> youTubeDefault(video);
            };
        }

        private PublicationFormat linkedInDefault(MediaAsset video, boolean pdf, long images) {
            if (video != null) {
                return chosen(PublicationFormat.LINKEDIN_VIDEO, "there is a video");
            }
            if (pdf) {
                return chosen(PublicationFormat.LINKEDIN_DOCUMENT, "there is a PDF");
            }
            return chosen(PublicationFormat.LINKEDIN_POST, images > 0 ? "there are images" : "there is only text");
        }

        private PublicationFormat instagramDefault(MediaAsset video, long images) {
            if (video != null) {
                return chosen(PublicationFormat.INSTAGRAM_REEL, "there is a video");
            }
            if (images > 1) {
                return chosen(PublicationFormat.INSTAGRAM_CAROUSEL, "there are several images");
            }
            if (images == 1) {
                return chosen(PublicationFormat.INSTAGRAM_IMAGE, "there is one image");
            }
            error("format", "No Instagram format fits: Instagram needs an image or a video. Add one or remove the "
                    + "target.");
            return null;
        }

        private PublicationFormat youTubeDefault(MediaAsset video) {
            if (video == null) {
                error("format", "No YouTube format fits: YouTube needs a video. Add one or remove the target.");
                return null;
            }
            if (fits(PublicationFormat.YOUTUBE_SHORT, video)) {
                return chosen(PublicationFormat.YOUTUBE_SHORT, "the video fits the Shorts limits");
            }
            return chosen(PublicationFormat.YOUTUBE_VIDEO, "the video does not fit the Shorts limits");
        }

        private PublicationFormat chosen(PublicationFormat format, String rule) {
            findings.add(CompositionFinding.info(target.accountId(), "format",
                    "Chose " + format + " because " + rule + "."));
            return format;
        }

        private List<PublicationItem> build(FormatLimits limits) {
            PublicationFormat format = limits.format();
            String text = target.text() != null ? target.text() : composition.body();
            List<PublicationItemMedia> attachments = attach(limits);
            if (format != PublicationFormat.X_THREAD) {
                return List.of(item(0, title(limits), text, attachments));
            }
            List<String> posts = target.singlePost() ? List.of(text.strip()) : XThreadSplitter.split(text, limits.maxText());
            List<PublicationItem> items = new ArrayList<>(posts.size());
            for (int position = 0; position < posts.size(); position++) {
                items.add(item(position, null, posts.get(position), position == 0 ? attachments : List.of()));
            }
            return items;
        }

        private static PublicationItem item(int position, String title, String text,
                List<PublicationItemMedia> media) {
            return new PublicationItem(new UUID(0, position), position, title, text, media);
        }

        private String title(FormatLimits limits) {
            if (!limits.titleRequired() && limits.format() != PublicationFormat.LINKEDIN_VIDEO) {
                return null;
            }
            if (target.title() != null) {
                return target.title();
            }
            if (composition.title() != null || !limits.titleRequired()) {
                return composition.title();
            }
            findings.add(CompositionFinding.info(target.accountId(), "title",
                    limits.format() + " requires a title and the composition has none: the title of the post is used."));
            return postTitle;
        }

        private List<PublicationItemMedia> attach(FormatLimits limits) {
            MediaConstraints constraints = limits.media();
            List<MediaAsset> accepted = new ArrayList<>();
            for (MediaAsset asset : chosenMedia()) {
                if (constraints.acceptedContentTypes().contains(asset.contentType())) {
                    accepted.add(asset);
                } else if (target.media() != null && !slides.contains(asset)) {
                    error("media", limits.format() + " cannot use " + name(asset) + " (" + asset.contentType()
                            + "). Take it out of the media override.");
                }
            }
            List<PublicationItemMedia> attachments = new ArrayList<>();
            List<MediaAsset> left = new ArrayList<>();
            if (isVideoFormat(limits.format())) {
                List<MediaAsset> videos = accepted.stream().filter(CompositionEngine::isVideo).toList();
                List<MediaAsset> images = accepted.stream().filter(CompositionEngine::isImage).toList();
                take(videos, 1, MediaRole.PRIMARY, attachments, left);
                take(images, limits.mediaSlots() - 1, MediaRole.THUMBNAIL, attachments, left);
            } else {
                take(accepted, limits.mediaSlots(), MediaRole.PRIMARY, attachments, left);
            }
            if (!left.isEmpty()) {
                findings.add(CompositionFinding.over(target.accountId(), "media", accepted.size() - left.size(),
                        accepted.size(), limits.format() + " takes " + (accepted.size() - left.size()) + " of these "
                                + accepted.size() + " files. Left out: "
                                + left.stream().map(CompositionEngine::name).collect(Collectors.joining(", "))
                                + ". Override the media of this target."));
            }
            return attachments;
        }

        private static void take(List<MediaAsset> candidates, int slots, MediaRole role,
                List<PublicationItemMedia> attachments, List<MediaAsset> left) {
            for (int index = 0; index < candidates.size(); index++) {
                if (index < slots) {
                    attachments.add(new PublicationItemMedia(candidates.get(index).id(), attachments.size(), role));
                } else {
                    left.add(candidates.get(index));
                }
            }
        }

        private void check(FormatLimits limits, List<PublicationItem> items) {
            PublicationFormat format = limits.format();
            if (items.size() > PublicationCreateRequest.MAX_ITEMS) {
                over("items", PublicationCreateRequest.MAX_ITEMS, items.size(), "A publication takes at most "
                        + PublicationCreateRequest.MAX_ITEMS + " items, got " + items.size() + ". Shorten the text.");
            }
            if (format != PublicationFormat.X_THREAD && items.size() != 1) {
                over("items", 1, items.size(), format + " takes exactly one item, got " + items.size() + ".");
            }
            int attachments = items.stream().mapToInt(item -> item.media().size()).sum();
            Integer maxMedia = limits.media().maxItems();
            if (maxMedia != null && attachments > maxMedia) {
                over("media", maxMedia, attachments, format + " takes at most " + maxMedia
                        + " media files, got " + attachments + ".");
            }
            for (int index = 0; index < items.size(); index++) {
                checkItem(limits, items.get(index), items.size() == 1 ? "" : "items[" + index + "].");
            }
            checkRequiredMedia(format, items);
            checkMediaProperties(limits, items);
            if (!slides.isEmpty()) {
                checkSlides(limits);
            }
        }

        private void checkSlides(FormatLimits limits) {
            boolean usable = true;
            if (slides.size() > MAX_DOCUMENT_PAGES) {
                over("media", MAX_DOCUMENT_PAGES, slides.size(), "A LinkedIn document takes at most "
                        + MAX_DOCUMENT_PAGES + " pages, got " + slides.size() + " slides.");
                usable = false;
            }
            for (MediaAsset slide : slides) {
                usable &= !PNG.equals(slide.contentType()) || decodable(slide);
            }
            long bytes = slides.stream()
                    .filter(slide -> JPEG.equals(slide.contentType()))
                    .mapToLong(slide -> slide.sizeBytes() + DOCUMENT_BYTES_PER_PAGE)
                    .sum();
            long maxBytes = limits.media().maxSizeBytes();
            if (bytes > maxBytes) {
                over("media", maxBytes, bytes, "The document built from the slides would be larger than the "
                        + maxBytes + " bytes LinkedIn accepts. Use fewer or smaller slides.");
                usable = false;
            }
            if (usable) {
                findings.add(CompositionFinding.info(target.accountId(), "media", "Applying builds a document of "
                        + slides.size() + " pages from these slides and checks its size: "
                        + slides.stream().map(CompositionEngine::name).collect(Collectors.joining(", "))));
            }
        }

        private boolean decodable(MediaAsset slide) {
            if (slide.width() == null || slide.height() == null) {
                error("media", "The dimensions of the slide " + name(slide) + " could not be read.");
                return false;
            }
            long pixels = (long) slide.width() * slide.height();
            if (pixels > MAX_PNG_SLIDE_PIXELS) {
                over("media", MAX_PNG_SLIDE_PIXELS, pixels, "A PNG slide takes at most " + MAX_PNG_SLIDE_PIXELS
                        + " pixels, " + name(slide) + " has " + pixels + ". Export it smaller.");
                return false;
            }
            return true;
        }

        private void checkItem(FormatLimits limits, PublicationItem item, String prefix) {
            PublicationFormat format = limits.format();
            String text = item.text();
            int length = limits.textUnit().measure(text);
            if (length > limits.maxText()) {
                String fix = format == PublicationFormat.X_THREAD && !target.singlePost() && target.items() == null
                        ? "One sentence is too long to split: shorten it or override the text."
                        : "Override the text of this target with a shorter one.";
                over(prefix + "text", limits.maxText(), length, format + " allows " + limits.maxText()
                        + " characters, the text has " + length + " (" + (length - limits.maxText()) + " over). "
                        + fix);
            }
            if (format == PublicationFormat.X_THREAD && text.isBlank() && item.media().isEmpty()) {
                error(prefix + "text", "An X post needs a text or media.");
            }
            if (format == PublicationFormat.LINKEDIN_POST && text.isBlank()) {
                error(prefix + "text", "LINKEDIN_POST needs a text.");
            }
            Integer maxMedia = limits.maxMediaPerItem();
            if (maxMedia != null && item.media().size() > maxMedia) {
                over(prefix + "media", maxMedia, item.media().size(), format + " takes at most " + maxMedia
                        + " media files per post, got " + item.media().size() + ".");
            }
            checkTitle(limits, item, prefix);
            if (limits.maxHashtags() != null) {
                int hashtags = MediaConstraints.hashtagCount(text);
                if (hashtags > limits.maxHashtags()) {
                    over(prefix + "text", limits.maxHashtags(), hashtags, format + " allows " + limits.maxHashtags()
                            + " hashtags, the text has " + hashtags + ". Remove "
                            + (hashtags - limits.maxHashtags()) + ".");
                }
            }
            if (limits.maxMentions() != null) {
                long mentions = PublicationValidator.mentions(text);
                if (mentions > limits.maxMentions()) {
                    over(prefix + "text", limits.maxMentions(), mentions, format + " allows " + limits.maxMentions()
                            + " mentions, the text has " + mentions + ".");
                }
            }
            networkNotes(format, text, prefix);
        }

        private void checkTitle(FormatLimits limits, PublicationItem item, String prefix) {
            String title = item.title();
            if (limits.titleRequired() && (title == null || title.isBlank())) {
                error(prefix + "title", limits.format() + " requires a title.");
            }
            if (title != null && limits.maxTitle() != null) {
                int length = title.codePointCount(0, title.length());
                if (length > limits.maxTitle()) {
                    over(prefix + "title", limits.maxTitle(), length, limits.format() + " allows a title of "
                            + limits.maxTitle() + " characters, it has " + length + " (" + (length - limits.maxTitle())
                            + " over). Override the title of this target.");
                }
            }
        }

        private void networkNotes(PublicationFormat format, String text, String prefix) {
            if (!XTextLength.containsUrl(text)) {
                return;
            }
            if (format.network() == Network.INSTAGRAM) {
                findings.add(CompositionFinding.info(target.accountId(), prefix + "text",
                        "Links in an Instagram caption are not clickable."));
            }
            if (format.network() == Network.X) {
                findings.add(CompositionFinding.info(target.accountId(), prefix + "text",
                        "X charges more for a post with a link."));
            }
        }

        private void checkRequiredMedia(PublicationFormat format, List<PublicationItem> items) {
            String required = switch (format) {
                case LINKEDIN_DOCUMENT -> "a PDF or image slides";
                case INSTAGRAM_CAROUSEL, INSTAGRAM_IMAGE -> "an image";
                case LINKEDIN_VIDEO, INSTAGRAM_REEL, YOUTUBE_SHORT, YOUTUBE_VIDEO -> "a video";
                case X_THREAD, LINKEDIN_POST -> null;
            };
            boolean primary = items.stream()
                    .flatMap(item -> item.media().stream())
                    .anyMatch(attachment -> attachment.role() == MediaRole.PRIMARY);
            if (required != null && !primary && slides.isEmpty()) {
                error("media", format + " needs " + required + ". Add one or choose another format.");
            }
        }

        private void checkMediaProperties(FormatLimits limits, List<PublicationItem> items) {
            boolean youTube = limits.format().network() == Network.YOUTUBE;
            List<MediaAsset> used = new ArrayList<>();
            for (PublicationItem item : items) {
                for (PublicationItemMedia attachment : item.media()) {
                    MediaAsset asset = assets.get(attachment.mediaAssetId());
                    used.add(asset);
                    if (youTube && attachment.role() == MediaRole.THUMBNAIL) {
                        continue;
                    }
                    try {
                        limits.media().validate(asset);
                    } catch (DomainException rejected) {
                        error("media", name(asset) + ": " + rejected.getMessage());
                    }
                }
            }
            if (limits.format() == PublicationFormat.X_THREAD && used.size() > 1
                    && used.stream().anyMatch(CompositionEngine::isVideo)) {
                findings.add(CompositionFinding.warning(target.accountId(), "media",
                        "X may refuse a post that carries a video together with other media."));
            }
        }

        private void error(String field, String message) {
            findings.add(CompositionFinding.error(target.accountId(), field, message));
        }

        private void over(String field, long limit, long found, String message) {
            findings.add(CompositionFinding.over(target.accountId(), field, limit, found, message));
        }
    }
}
