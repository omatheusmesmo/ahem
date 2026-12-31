package dev.omatheusmesmo.ahem.application.content.composition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import dev.omatheusmesmo.ahem.application.content.FormatLimits;
import dev.omatheusmesmo.ahem.domain.Composition;
import dev.omatheusmesmo.ahem.domain.CompositionFinding;
import dev.omatheusmesmo.ahem.domain.CompositionTarget;
import dev.omatheusmesmo.ahem.domain.FindingSeverity;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;

class CompositionEngineTest {

    private static final UUID ACCOUNT = UUID.randomUUID();

    private static MediaAsset asset(String contentType, Long durationMs) {
        return new MediaAsset(UUID.randomUUID(), UUID.randomUUID(), "0".repeat(64), "file", contentType, 1000, 1080,
                contentType.startsWith("video/") ? 1920 : 1080, durationMs, "path", Instant.EPOCH, "H264", "AAC", 30.0,
                30.0, 30.0, 44_100, 2);
    }

    private static List<MediaAsset> images(int count) {
        return IntStream.range(0, count).mapToObj(index -> asset("image/png", null)).toList();
    }

    private static CompositionPlan plan(Network network, PublicationFormat format, String body,
            List<MediaAsset> media) {
        CompositionTarget target = new CompositionTarget(ACCOUNT, format, null, false, null, null, null, null, null);
        Composition composition = new Composition(UUID.randomUUID(), "Title", body, false,
                media.stream().map(MediaAsset::id).toList(), List.of(target), null);
        return CompositionEngine.plan(composition, "Post title", Map.of(ACCOUNT, network),
                media.stream().collect(Collectors.toMap(MediaAsset::id, Function.identity())));
    }

    private static List<CompositionFinding> errors(CompositionPlan plan) {
        return plan.findings().stream().filter(finding -> finding.severity() == FindingSeverity.ERROR).toList();
    }

    @Test
    void onlyAnAccountWithoutLongPostsGetsAThreadForALongText() {
        String body = "A sentence that is long enough to matter here. ".repeat(12).strip();
        Composition composition = new Composition(UUID.randomUUID(), "Title", body, false, List.of(),
                List.of(new CompositionTarget(ACCOUNT, PublicationFormat.X_THREAD, null, false, null, null, null, null,
                        null)),
                null);

        CompositionPlan usual = CompositionEngine.plan(composition, "Post", Map.of(ACCOUNT, Network.X), Map.of());
        CompositionPlan premium = CompositionEngine.plan(composition, "Post", Map.of(ACCOUNT, Network.X),
                Set.of(ACCOUNT), Map.of());

        assertTrue(usual.publications().getFirst().items().size() > 1);
        assertEquals(List.of(body), premium.publications().getFirst().items().stream()
                .map(PublicationItem::text).toList());
        assertEquals(List.of(), errors(premium));
    }

    static Stream<Arguments> textLimits() {
        List<Arguments> cases = new ArrayList<>();
        for (PublicationFormat format : PublicationFormat.values()) {
            int limit = FormatLimits.of(format).maxText();
            for (int length : List.of(limit - 1, limit, limit + 1)) {
                cases.add(arguments(format, length));
            }
        }
        return cases.stream();
    }

    @ParameterizedTest
    @MethodSource("textLimits")
    void aTextOverTheLimitNamesTheLimitTheLengthAndTheExcess(PublicationFormat format, int length) {
        List<MediaAsset> media = switch (format) {
            case X_THREAD, LINKEDIN_POST -> List.of();
            case LINKEDIN_DOCUMENT -> List.of(asset("application/pdf", null));
            case INSTAGRAM_CAROUSEL -> images(2);
            case INSTAGRAM_IMAGE -> images(1);
            case LINKEDIN_VIDEO, INSTAGRAM_REEL, YOUTUBE_SHORT, YOUTUBE_VIDEO ->
                List.of(asset("video/mp4", 10_000L));
        };
        int limit = FormatLimits.of(format).maxText();

        CompositionPlan plan = plan(format.network(), format, "a".repeat(length), media);

        assertEquals(length, plan.publications().getFirst().items().getFirst().text().length());
        if (length <= limit) {
            assertEquals(List.of(), errors(plan));
            return;
        }
        CompositionFinding finding = errors(plan).getFirst();
        assertEquals(limit, finding.limit());
        assertEquals(length, finding.found());
        assertEquals(1, finding.excess());
        assertTrue(finding.message().contains(String.valueOf(limit)), finding.message());
        assertTrue(finding.message().contains(String.valueOf(length)), finding.message());
    }

    static Stream<Arguments> defaults() {
        List<MediaAsset> video = List.of(asset("video/mp4", 10_000L));
        List<MediaAsset> longVideo = List.of(asset("video/mp4", 500_000L));
        List<MediaAsset> pdfAndImages = List.of(asset("image/png", null), asset("application/pdf", null));
        return Stream.of(
                arguments(Network.X, List.of(), PublicationFormat.X_THREAD),
                arguments(Network.LINKEDIN, List.of(), PublicationFormat.LINKEDIN_POST),
                arguments(Network.LINKEDIN, images(3), PublicationFormat.LINKEDIN_POST),
                arguments(Network.LINKEDIN, pdfAndImages, PublicationFormat.LINKEDIN_DOCUMENT),
                arguments(Network.LINKEDIN, video, PublicationFormat.LINKEDIN_VIDEO),
                arguments(Network.INSTAGRAM, images(1), PublicationFormat.INSTAGRAM_IMAGE),
                arguments(Network.INSTAGRAM, images(2), PublicationFormat.INSTAGRAM_CAROUSEL),
                arguments(Network.INSTAGRAM, video, PublicationFormat.INSTAGRAM_REEL),
                arguments(Network.YOUTUBE, video, PublicationFormat.YOUTUBE_SHORT),
                arguments(Network.YOUTUBE, longVideo, PublicationFormat.YOUTUBE_VIDEO),
                arguments(Network.INSTAGRAM, List.of(), null),
                arguments(Network.YOUTUBE, images(1), null));
    }

    @ParameterizedTest
    @MethodSource("defaults")
    void theDefaultFormatFollowsTheMediaAndAGapIsAnError(Network network, List<MediaAsset> media,
            PublicationFormat expected) {
        CompositionPlan plan = plan(network, null, "Text", media);

        assertEquals(expected, plan.publications().getFirst().format());
        assertEquals(expected == null ? 1 : 0, errors(plan).size(), plan.findings().toString());
    }

    @Test
    void theMediaLimitOfAThreadIsPerPost() {
        List<MediaAsset> images = images(21);
        CompositionPlan fits = planThread(images, images.subList(0, 20), images.subList(1, 21));
        CompositionPlan over = planThread(images, images.subList(0, 1), images);

        assertEquals(List.of(), errors(fits));
        CompositionFinding finding = errors(over).getFirst();
        assertEquals("items[1].media", finding.field());
        assertEquals(20, finding.limit());
        assertEquals(21, finding.found());
    }

    @SafeVarargs
    private static CompositionPlan planThread(List<MediaAsset> assets, List<MediaAsset>... posts) {
        List<PublicationItem> items = new ArrayList<>();
        for (List<MediaAsset> post : posts) {
            List<PublicationItemMedia> media = IntStream.range(0, post.size())
                    .mapToObj(index -> new PublicationItemMedia(post.get(index).id(), index, MediaRole.PRIMARY)).toList();
            items.add(new PublicationItem(UUID.randomUUID(), items.size(), null, "Text", media));
        }
        CompositionTarget target = new CompositionTarget(ACCOUNT, PublicationFormat.X_THREAD, null, false, null, null,
                null, null, items);
        Composition composition = new Composition(UUID.randomUUID(), "Title", "Text", false, List.of(),
                List.of(target), null);
        return CompositionEngine.plan(composition, "Post title", Map.of(ACCOUNT, Network.X),
                assets.stream().collect(Collectors.toMap(MediaAsset::id, Function.identity())));
    }

    static Stream<Arguments> overflows() {
        return Stream.of(
                arguments(PublicationFormat.INSTAGRAM_CAROUSEL, images(11)),
                arguments(PublicationFormat.LINKEDIN_DOCUMENT,
                        List.of(asset("application/pdf", null), asset("application/pdf", null))),
                arguments(PublicationFormat.INSTAGRAM_REEL,
                        List.of(asset("video/mp4", 10_000L), asset("video/mp4", 10_000L))));
    }

    @ParameterizedTest
    @MethodSource("overflows")
    void mediaThatDoesNotFitIsListedAsAnError(PublicationFormat format, List<MediaAsset> media) {
        CompositionPlan plan = plan(format.network(), format, "Text", media);

        CompositionFinding finding = errors(plan).getFirst();
        assertEquals("media", finding.field());
        assertEquals(media.size() - 1L, finding.limit());
        assertEquals(media.size(), finding.found());
        assertTrue(finding.message().contains(media.getLast().id().toString()), finding.message());
    }

    @Test
    void mixedMediaGoesWhereItFitsAndWhatNothingUsesIsAWarning() {
        List<MediaAsset> media = List.of(asset("video/mp4", 10_000L), asset("image/png", null),
                asset("application/pdf", null));

        CompositionPlan reel = plan(Network.INSTAGRAM, null, "Text", media);

        assertEquals(List.of(MediaRole.PRIMARY, MediaRole.THUMBNAIL),
                reel.publications().getFirst().items().getFirst().media().stream().map(m -> m.role()).toList());
        assertTrue(reel.findings().stream().anyMatch(finding -> finding.severity() == FindingSeverity.WARNING
                && finding.message().contains(media.getLast().id().toString())), reel.findings().toString());
        assertNull(reel.publications().getFirst().scheduledAt());
    }

    @Test
    void twoAccountsOfOneNetworkAreBothRefused() {
        UUID other = UUID.randomUUID();
        List<CompositionTarget> targets = Stream.of(ACCOUNT, other)
                .map(id -> new CompositionTarget(id, null, null, false, null, null, null, null, null))
                .toList();
        Composition composition = new Composition(UUID.randomUUID(), null, "Text", false, List.of(), targets, null);

        CompositionPlan plan = CompositionEngine.plan(composition, "Post", Map.of(ACCOUNT, Network.X, other, Network.X),
                Map.of());

        assertTrue(plan.blocked(ACCOUNT));
        assertTrue(plan.blocked(other));
    }

    @Test
    void aDocumentWithoutAPdfIsPlannedFromTheImagesInOrder() {
        List<MediaAsset> media = images(3);

        CompositionPlan plan = plan(Network.LINKEDIN, PublicationFormat.LINKEDIN_DOCUMENT, "Text", media);

        assertEquals(List.of(), errors(plan));
        assertEquals(media.stream().map(MediaAsset::id).toList(), plan.publications().getFirst().slides());
        assertTrue(plan.findings().stream().noneMatch(finding -> finding.severity() == FindingSeverity.WARNING),
                plan.findings().toString());
    }

    @Test
    void aSuppliedPdfWinsOverTheImages() {
        List<MediaAsset> media = new ArrayList<>(images(2));
        media.add(asset("application/pdf", null));

        CompositionPlan.Planned planned = plan(Network.LINKEDIN, PublicationFormat.LINKEDIN_DOCUMENT, "Text", media)
                .publications()
                .getFirst();

        assertEquals(List.of(), planned.slides());
        assertEquals(media.getLast().id(),
                planned.items().getFirst().media().getFirst().mediaAssetId());
    }

    @Test
    void moreThanThreeHundredSlidesAreAnError() {
        List<MediaAsset> slides = images(301);
        CompositionTarget target = new CompositionTarget(ACCOUNT, PublicationFormat.LINKEDIN_DOCUMENT, null, false,
                null, null, null, slides.stream().map(MediaAsset::id).toList(), null);
        Composition composition = new Composition(UUID.randomUUID(), "Title", "Text", false, List.of(),
                List.of(target), null);

        CompositionPlan plan = CompositionEngine.plan(composition, "Post", Map.of(ACCOUNT, Network.LINKEDIN),
                slides.stream().collect(Collectors.toMap(MediaAsset::id, Function.identity())));

        assertEquals(List.of(1L), errors(plan).stream().map(CompositionFinding::excess).toList());
    }

    @Test
    void anOversizedPngOrJpegSlidesPastTheSizeLimitAreErrors() {
        long limit = FormatLimits.of(PublicationFormat.LINKEDIN_DOCUMENT).media().maxSizeBytes();

        List<CompositionFinding> pixels = errors(plan(Network.LINKEDIN, PublicationFormat.LINKEDIN_DOCUMENT, "Text",
                List.of(slide("image/png", 1000, 4000, 4000))));
        List<CompositionFinding> bytes = errors(plan(Network.LINKEDIN, PublicationFormat.LINKEDIN_DOCUMENT, "Text",
                List.of(slide("image/jpeg", limit / 2, 1080, 1350), slide("image/jpeg", limit / 2, 1080, 1350))));

        assertEquals(List.of(16_000_000L), pixels.stream().map(CompositionFinding::found).toList());
        assertEquals(List.of(limit), bytes.stream().map(CompositionFinding::limit).toList());
    }

    private static MediaAsset slide(String contentType, long sizeBytes, int width, int height) {
        return new MediaAsset(UUID.randomUUID(), UUID.randomUUID(), "0".repeat(64), "slide", contentType, sizeBytes,
                width, height, null, "path", Instant.EPOCH);
    }
}
