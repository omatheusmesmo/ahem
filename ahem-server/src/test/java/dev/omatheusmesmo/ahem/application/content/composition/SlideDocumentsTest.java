package dev.omatheusmesmo.ahem.application.content.composition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.application.media.DiskReserve;
import dev.omatheusmesmo.ahem.application.media.InsufficientStorageException;
import dev.omatheusmesmo.ahem.application.media.MediaConfig;

class SlideDocumentsTest {

    private static final long RESERVE = 1024L * 1024L;

    @TempDir
    Path uploads;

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
}
