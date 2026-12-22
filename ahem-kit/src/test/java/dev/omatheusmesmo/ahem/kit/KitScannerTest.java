package dev.omatheusmesmo.ahem.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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

    private static Path linkedInPostFolder(Path root) throws IOException {
        Path dir = root.resolve("post-01").resolve("1-linkedin-post");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("post.txt"), "Commentary");
        return dir;
    }
}
