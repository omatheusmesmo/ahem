package dev.omatheusmesmo.ahem.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KitScannerTest {

    @Test
    void parsesXThreadAndReportsGap(@TempDir Path root) throws IOException {
        Path post = root.resolve("post-01-launch");
        Path xDir = post.resolve("1-x-thread");
        Files.createDirectories(xDir);
        Files.writeString(xDir.resolve("1-post.txt"), "Hello ");
        Files.writeString(xDir.resolve("3-reply.txt"), "Gap ");

        KitScanResult result = KitScanner.scan(root);

        assertTrue(result.problems().stream()
                .anyMatch(p -> p.kind() == KitProblemKind.INVALID_LAYOUT && p.message().contains("contiguous")));
    }

    @Test
    void reportsUnknownNetworkFolder(@TempDir Path root) throws IOException {
        Path post = root.resolve("post-01-launch");
        Files.createDirectories(post.resolve("1-unknown-network"));
        Files.writeString(post.resolve("1-unknown-network").resolve("file.txt"), "x");

        KitScanResult result = KitScanner.scan(root);

        assertTrue(result.problems().stream().anyMatch(p -> p.kind() == KitProblemKind.UNKNOWN_FOLDER));
    }

    @Test
    void reportsMissingCarouselFile(@TempDir Path root) throws IOException {
        Path dir = root.resolve("post-01").resolve("1-instagram-carousel");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("caption.txt"), "Caption");

        KitScanResult result = KitScanner.scan(root);

        assertTrue(result.problems().stream().anyMatch(p -> p.kind() == KitProblemKind.MISSING_FILE));
    }

    @Test
    void reportsSlideOrderProblem(@TempDir Path root) throws IOException {
        Path dir = root.resolve("post-01").resolve("1-instagram-carousel");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("caption.txt"), "Caption");
        Files.writeString(dir.resolve("slide-01.png"), "fake");
        Files.writeString(dir.resolve("slide-03.png"), "fake");

        KitScanResult result = KitScanner.scan(root);

        assertTrue(result.problems().stream().anyMatch(p -> p.kind() == KitProblemKind.INVALID_LAYOUT));
    }

    @Test
    void usesManifestSeriesMetadata(@TempDir Path root) throws IOException {
        KitManifest manifest = new KitManifest(
                new KitManifest.KitManifestSeries("from-manifest", "Manifest title", "UTC", null),
                Map.of(),
                null);
        Path post = root.resolve("post-01");
        Path xDir = post.resolve("1-x-thread");
        Files.createDirectories(xDir);
        Files.writeString(xDir.resolve("1-post.txt"), "Hi");

        KitScanResult result = KitScanner.scan(root, manifest);

        assertEquals("from-manifest", result.descriptor().series().slug());
        assertEquals(1, result.descriptor().posts().getFirst().publications().size());
    }

    @Test
    void scansAManifestPublicationThatSetsOnlyTheTime(@TempDir Path root) throws IOException {
        KitPublicationDescriptor publication = scanSinglePublication(root,
                new KitManifest.KitManifestPublication("1-x-thread", LocalTime.of(10, 0), null, null));

        assertEquals(LocalTime.of(10, 0), publication.scheduledTime());
        assertNull(publication.aiGenerated());
    }

    @Test
    void scansAManifestPublicationThatSetsOnlyTheAiDisclosure(@TempDir Path root) throws IOException {
        KitPublicationDescriptor publication = scanSinglePublication(root,
                new KitManifest.KitManifestPublication("1-x-thread", null, true, null));

        assertNull(publication.scheduledTime());
        assertEquals(Boolean.TRUE, publication.aiGenerated());
    }

    @Test
    void readsTheAudienceDeclarationOfYouTubeFoldersOnly(@TempDir Path root) throws IOException {
        Path post = root.resolve("post-01");
        for (String folder : List.of("1-youtube-short", "2-youtube")) {
            Path dir = Files.createDirectories(post.resolve(folder));
            Files.writeString(dir.resolve("title.txt"), "A title");
            Files.writeString(dir.resolve("description.txt"), "A description");
            Files.writeString(dir.resolve(folder.endsWith("short") ? "short.mp4" : "video.mp4"), "video");
        }
        Path xDir = Files.createDirectories(post.resolve("3-x-thread"));
        Files.writeString(xDir.resolve("1-post.txt"), "Hi");
        KitManifest manifest = new KitManifest(null, Map.of(), List.of(new KitManifest.KitManifestPost("post-01",
                null, null,
                List.of(new KitManifest.KitManifestPublication("1-youtube-short", null, null, false),
                        new KitManifest.KitManifestPublication("3-x-thread", null, null, true)),
                null)));

        KitScanResult result = KitScanner.scan(root, manifest);

        List<KitPublicationDescriptor> publications = result.descriptor().posts().getFirst().publications();
        assertEquals(Boolean.FALSE, publications.get(0).madeForKids());
        assertNull(publications.get(1).madeForKids());
        assertNull(publications.get(2).madeForKids());
        assertEquals(List.of(new KitProblem(KitProblemKind.INVALID_LAYOUT, "post-01/3-x-thread",
                "madeForKids is only for YouTube publications: it is ignored")), result.problems());
    }

    private static KitPublicationDescriptor scanSinglePublication(Path root,
            KitManifest.KitManifestPublication manifestPublication) throws IOException {
        KitManifest manifest = new KitManifest(
                new KitManifest.KitManifestSeries("demo", "Demo", "UTC", null),
                Map.of(),
                List.of(new KitManifest.KitManifestPost("post-01", LocalDate.of(2027, 1, 10), null,
                        List.of(manifestPublication), null)));
        Path xDir = root.resolve("post-01").resolve("1-x-thread");
        Files.createDirectories(xDir);
        Files.writeString(xDir.resolve("1-post.txt"), "Hi");

        KitScanResult result = KitScanner.scan(root, manifest);

        return result.descriptor().posts().getFirst().publications().getFirst();
    }

    @Test
    void readsInstagramImageWithItsAltText(@TempDir Path root) throws IOException {
        Path dir = root.resolve("post-01").resolve("1-instagram-image");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("caption.txt"), "Caption");
        Files.writeString(dir.resolve("alt.txt"), "A red square");
        Files.writeString(dir.resolve("image.png"), "fake");

        KitScanResult result = KitScanner.scan(root);

        KitPublicationDescriptor publication = result.descriptor().posts().getFirst().publications().getFirst();
        assertEquals(KitPublicationFormat.INSTAGRAM_IMAGE, publication.format());
        assertEquals("A red square", publication.items().getFirst().altText());
        assertEquals(1, publication.items().getFirst().media().size());
    }

    @Test
    void reportsSecondImageOfAnInstagramImage(@TempDir Path root) throws IOException {
        Path dir = root.resolve("post-01").resolve("1-instagram-image");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("caption.txt"), "Caption");
        Files.writeString(dir.resolve("image.png"), "fake");
        Files.writeString(dir.resolve("image.jpg"), "fake");

        KitScanResult result = KitScanner.scan(root);

        assertTrue(result.problems().stream().anyMatch(p -> p.kind() == KitProblemKind.INVALID_LAYOUT));
    }

    @Test
    void readsTextOnlyLinkedInPost(@TempDir Path root) throws IOException {
        Path dir = linkedInPostFolder(root);

        KitPublicationDescriptor publication = KitScanner.scan(root).descriptor().posts().getFirst()
                .publications().getFirst();

        assertEquals(KitPublicationFormat.LINKEDIN_POST, publication.format());
        assertEquals("Commentary", publication.items().getFirst().text());
        assertTrue(publication.items().getFirst().media().isEmpty(), dir::toString);
    }

    @Test
    void readsNumberedLinkedInImagesInNumericOrderWithTheirAltText(@TempDir Path root) throws IOException {
        Path dir = linkedInPostFolder(root);
        Files.writeString(dir.resolve("image-10.png"), "ten");
        Files.writeString(dir.resolve("image-2.jpg"), "two");
        Files.writeString(dir.resolve("alt-10.txt"), "Tenth");

        var media = KitScanner.scan(root).descriptor().posts().getFirst().publications().getFirst().items()
                .getFirst().media();

        assertEquals("image-2.jpg", media.get(0).fileName());
        assertEquals("image-10.png", media.get(1).fileName());
        assertNull(media.get(0).altText());
        assertEquals("Tenth", media.get(1).altText());
    }

    @Test
    void reportsAmbiguousImagesAndOrphanAltText(@TempDir Path root) throws IOException {
        Path dir = linkedInPostFolder(root);
        Files.writeString(dir.resolve("image.png"), "one");
        Files.writeString(dir.resolve("image-2.png"), "two");

        assertTrue(KitScanner.scan(root).problems().stream()
                .anyMatch(p -> p.kind() == KitProblemKind.INVALID_LAYOUT));

        Files.delete(dir.resolve("image.png"));
        Files.writeString(dir.resolve("alt-3.txt"), "No image");

        assertTrue(KitScanner.scan(root).problems().stream()
                .anyMatch(p -> p.kind() == KitProblemKind.INVALID_LAYOUT && p.message().contains("alt-2.txt")));
    }

    @Test
    void readsTheFilesOfAComposition(@TempDir Path root) throws IOException {
        Path post = Files.createDirectories(root.resolve("post-01"));
        Files.writeString(post.resolve("post.md"), "Base text");
        Files.writeString(post.resolve("cover.png"), "png");

        KitScanResult result = KitScanner.scan(root, composed("post.md", List.of("cover.png")));

        assertTrue(result.problems().isEmpty(), () -> result.problems().toString());
        KitCompositionDescriptor composition = result.descriptor().posts().getFirst().composition();
        assertEquals("Base text", composition.text());
        assertEquals("post-01/cover.png", composition.media().getFirst().relativePath());
        assertNull(composition.targets().getFirst().media());
    }

    @Test
    void neverReadsAFileOutsideTheKit(@TempDir Path dir) throws IOException {
        Path root = Files.createDirectories(dir.resolve("kit"));
        Path post = Files.createDirectories(root.resolve("post-01"));
        Path secret = Files.writeString(dir.resolve("secret.txt"), "not for posting");
        Files.createSymbolicLink(post.resolve("link.txt"), secret);

        for (String file : List.of("../../secret.txt", secret.toString(), "link.txt")) {
            KitScanResult result = KitScanner.scan(root, composed(file, List.of()));

            assertNull(result.descriptor().posts().getFirst().composition(), file);
            assertTrue(result.problems().stream().anyMatch(p -> p.message().contains("outside the kit")), file);
        }
    }

    @Test
    void reportsAMissingFileAndAPostWithBothForms(@TempDir Path root) throws IOException {
        Path post = Files.createDirectories(root.resolve("post-01"));

        KitScanResult missing = KitScanner.scan(root, composed("post.md", List.of()));

        assertNull(missing.descriptor().posts().getFirst().composition());
        assertTrue(missing.problems().stream().anyMatch(p -> p.kind() == KitProblemKind.MISSING_FILE));

        Path folder = Files.createDirectories(post.resolve("1-x-post"));
        Files.writeString(folder.resolve("post.txt"), "Explicit");
        Files.writeString(post.resolve("post.md"), "Base");

        KitScanResult both = KitScanner.scan(root, composed("post.md", List.of()));

        assertNull(both.descriptor().posts().getFirst().composition());
        assertEquals(1, both.descriptor().posts().getFirst().publications().size());
        assertTrue(both.problems().stream().anyMatch(p -> p.message().contains("not both")));
    }

    @Test
    void readsACompositionUnderARelativeKitRoot() throws IOException {
        Path root = Files.createTempDirectory(Path.of("target"), "relative-kit");
        Path post = Files.createDirectories(root.resolve("post-01"));
        Files.writeString(post.resolve("post.md"), "Base text");

        for (Path given : List.of(root, root.resolve("."))) {
            KitScanResult result = KitScanner.scan(given, composed("post.md", List.of()));

            assertTrue(result.problems().isEmpty(), () -> result.problems().toString());
        }
        assertTrue(KitScanner.compositionsRead(composed("post.md", List.of()),
                KitScanner.scan(root, composed("post.md", List.of()))));
    }

    @Test
    void readsTheNumberedImagesOfAnXPostInNumericOrder(@TempDir Path root) throws IOException {
        Path dir = Files.createDirectories(root.resolve("post-01").resolve("1-x-post"));
        Files.writeString(dir.resolve("post.txt"), "Text");
        Files.writeString(dir.resolve("image-10.png"), "ten");
        Files.writeString(dir.resolve("image-2.png"), "two");
        Files.writeString(dir.resolve("image-1.jpg"), "one");

        KitScanResult result = KitScanner.scan(root);

        assertEquals(List.of(), result.problems());
        assertEquals(List.of("image-1.jpg", "image-2.png", "image-10.png"), firstItemFiles(result));
    }

    @Test
    void reportsAFileThatAnXPostDoesNotUse(@TempDir Path root) throws IOException {
        Path dir = Files.createDirectories(root.resolve("post-01").resolve("1-x-post"));
        Files.writeString(dir.resolve("post.txt"), "Text");
        Files.writeString(dir.resolve("image.png"), "cover");
        Files.writeString(dir.resolve("slide-02.png"), "left out");

        KitScanResult result = KitScanner.scan(root);

        assertEquals(List.of("image.png"), firstItemFiles(result));
        assertEquals(List.of("post-01/1-x-post/slide-02.png"),
                result.problems().stream().map(KitProblem::path).toList());
    }

    @Test
    void ordersTheImagesOfAThreadPostByTheirNumber(@TempDir Path root) throws IOException {
        Path dir = Files.createDirectories(root.resolve("post-01").resolve("1-x-thread"));
        for (int number : List.of(10, 2, 3, 1)) {
            Files.writeString(dir.resolve("1-image-" + number + ".png"), "image " + number);
        }
        Files.writeString(dir.resolve("1-post.txt"), "Text");

        assertEquals(List.of("1-image-1.png", "1-image-2.png", "1-image-3.png", "1-image-10.png"),
                firstItemFiles(KitScanner.scan(root)));
    }

    private static List<String> firstItemFiles(KitScanResult result) {
        return result.descriptor().posts().getFirst().publications().getFirst().items().getFirst().media().stream()
                .map(KitMediaRef::fileName).toList();
    }

    private static KitManifest composed(String textFile, List<String> media) {
        var target = new KitManifest.KitManifestTarget("x", null, null, null, null, null, null, null, null, null);
        var composition = new KitManifest.KitManifestComposition(null, null, textFile, media, List.of(target));
        var post = new KitManifest.KitManifestPost("post-01", null, null, null, composition);
        return new KitManifest(null, Map.of(), List.of(post));
    }

    private static Path linkedInPostFolder(Path root) throws IOException {
        Path dir = root.resolve("post-01").resolve("1-linkedin-post");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("post.txt"), "Commentary");
        return dir;
    }
}
