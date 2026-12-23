package dev.omatheusmesmo.ahem.application.content.composition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.application.media.DiskReserve;
import dev.omatheusmesmo.ahem.application.media.InsufficientStorageException;
import dev.omatheusmesmo.ahem.application.media.MediaConfig;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.SlideDocumentWriter;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;

class SlideDocumentsTest {

    private static final long RESERVE = 1024L * 1024L;

    @TempDir
    Path uploads;

    @TempDir
    Path files;

    @Test
    void refusesToBuildADocumentThatWouldEatIntoTheDiskReserve() throws IOException {
        MediaConfig config = mock(MediaConfig.class);
        when(config.uploadsDir()).thenReturn(uploads.toString());
        DiskReserve reserve = new DiskReserve(directory -> RESERVE + 1000, RESERVE);
        SlideDocuments documents = new SlideDocuments(null, null, null, null, config, reserve);
        UUID owner = UUID.randomUUID();

        assertThrows(InsufficientStorageException.class, () -> documents.build(owner, List.of()));

        assertEquals(0, reserve.claimedBytes());
        try (Stream<Path> left = Files.list(uploads)) {
            assertTrue(left.findAny().isEmpty());
        }
    }

    @Test
    void refusesSlidesThatTogetherAreLargerThanADocumentMayBe() throws IOException {
        Path jpeg = sparseFile(files.resolve("slide.jpg"), 60L * 1024 * 1024);
        MediaStore store = mock(MediaStore.class);
        when(store.resolve(any())).thenReturn(Optional.of(jpeg));
        SlideDocumentWriter writer = mock(SlideDocumentWriter.class);
        SlideDocuments documents = documents(store, writer);

        DomainException refusal = assertThrows(DomainException.class,
                () -> documents.build(UUID.randomUUID(), List.of(jpegSlide(), jpegSlide())));

        assertTrue(refusal.getMessage().contains("larger than the 104857600 bytes"), refusal.getMessage());
        verifyNoInteractions(writer);
        assertNothingLeft();
    }

    @Test
    void refusesADocumentThatComesOutLargerThanItMayBe() throws IOException {
        Path jpeg = sparseFile(files.resolve("slide.jpg"), 1024);
        MediaStore store = mock(MediaStore.class);
        when(store.resolve(any())).thenReturn(Optional.of(jpeg));
        SlideDocumentWriter writer = mock(SlideDocumentWriter.class);
        when(writer.write(any(), any())).thenReturn(100L * 1024 * 1024 + 1);
        SlideDocuments documents = documents(store, writer);

        DomainException refusal = assertThrows(DomainException.class,
                () -> documents.build(UUID.randomUUID(), List.of(jpegSlide())));

        assertTrue(refusal.getMessage().contains("larger than the 104857600 bytes"), refusal.getMessage());
        assertNothingLeft();
    }

    private SlideDocuments documents(MediaStore store, SlideDocumentWriter writer) {
        MediaConfig config = mock(MediaConfig.class);
        when(config.uploadsDir()).thenReturn(uploads.toString());
        DiskReserve reserve = new DiskReserve(directory -> Long.MAX_VALUE / 2, RESERVE);
        return new SlideDocuments(store, null, writer, null, config, reserve);
    }

    private void assertNothingLeft() throws IOException {
        try (Stream<Path> left = Files.list(uploads)) {
            assertTrue(left.findAny().isEmpty());
        }
    }

    private static Path sparseFile(Path file, long size) throws IOException {
        try (RandomAccessFile content = new RandomAccessFile(file.toFile(), "rw")) {
            content.setLength(size);
        }
        return file;
    }

    private static MediaAsset jpegSlide() {
        return new MediaAsset(UUID.randomUUID(), UUID.randomUUID(), "0".repeat(64), "slide.jpg", "image/jpeg", 1, 1080,
                1350, null, "ab/cd/slide", Instant.EPOCH);
    }
}
