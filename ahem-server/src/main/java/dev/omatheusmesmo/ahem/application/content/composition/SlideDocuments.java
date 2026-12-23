package dev.omatheusmesmo.ahem.application.content.composition;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.content.FormatLimits;
import dev.omatheusmesmo.ahem.application.media.DiskReserve;
import dev.omatheusmesmo.ahem.application.media.MediaConfig;
import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.application.port.ImageTranscoder;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.SlideDocumentWriter;
import dev.omatheusmesmo.ahem.domain.CompositionFinding;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaPurgedException;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;

/**
 * The files behind a LinkedIn document built from image slides. PNG slides become JPEG in temporary
 * files, one decode at a time to bound memory, and the finished PDF is an ordinary media asset of the
 * owner: the same slides give the same bytes and therefore the same asset.
 */
@ApplicationScoped
class SlideDocuments {

    private static final String JPEG = "image/jpeg";
    private static final String FILENAME = "slides.pdf";

    private final MediaStore store;
    private final ImageTranscoder transcoder;
    private final SlideDocumentWriter writer;
    private final MediaService media;
    private final MediaConfig config;
    private final DiskReserve reserve;
    private final Semaphore decoding = new Semaphore(1);

    SlideDocuments(MediaStore store, ImageTranscoder transcoder, SlideDocumentWriter writer, MediaService media,
            MediaConfig config, DiskReserve reserve) {
        this.store = store;
        this.transcoder = transcoder;
        this.writer = writer;
        this.media = media;
        this.config = config;
        this.reserve = reserve;
    }

    /** What can be told about the slides without decoding them or writing anything. */
    List<CompositionFinding> check(UUID accountId, List<MediaAsset> slides) {
        List<CompositionFinding> findings = new ArrayList<>();
        for (int index = 0; index < slides.size(); index++) {
            MediaAsset slide = slides.get(index);
            try {
                Path file = file(slide);
                if (JPEG.equals(slide.contentType())) {
                    writer.check(file, index + 1);
                }
            } catch (DomainException refused) {
                findings.add(CompositionFinding.error(accountId, "media",
                        refused.getMessage() + ": " + CompositionEngine.name(slide)));
            } catch (IOException failure) {
                throw new UncheckedIOException("Failed to read a slide", failure);
            }
        }
        return findings;
    }

    /**
     * The converted slides and the document are on disk together, each no larger than the document may be.
     *
     * @throws DomainException when a slide cannot be used or the document is too large
     */
    MediaAsset build(UUID ownerId, List<MediaAsset> slides) {
        try {
            Path uploads = Path.of(config.uploadsDir()).toAbsolutePath().normalize();
            Files.createDirectories(uploads);
            DiskReserve.Claim temporaryFiles = reserve.claim(uploads, 2 * maxDocumentBytes());
            try {
                Path work = Files.createTempDirectory(uploads, "slides-");
                try {
                    return save(ownerId, write(work, jpegs(work, slides)));
                } finally {
                    delete(work);
                }
            } finally {
                temporaryFiles.close();
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to build the document from the slides", failure);
        }
    }

    private List<Path> jpegs(Path work, List<MediaAsset> slides) throws IOException {
        List<Path> jpegs = new ArrayList<>(slides.size());
        long total = 0;
        for (int index = 0; index < slides.size(); index++) {
            MediaAsset slide = slides.get(index);
            Path jpeg = JPEG.equals(slide.contentType())
                    ? file(slide)
                    : transcode(slide, work.resolve("slide-" + index + ".jpg"));
            total += Files.size(jpeg);
            requireWithinSize(total);
            jpegs.add(jpeg);
        }
        return jpegs;
    }

    private Path transcode(MediaAsset slide, Path jpeg) throws IOException {
        Path png = file(slide);
        decoding.acquireUninterruptibly();
        try {
            transcoder.transcodePngToJpegAtFullSize(png, jpeg);
            return jpeg;
        } catch (DomainException refused) {
            throw new DomainException(refused.getMessage() + ": " + CompositionEngine.name(slide));
        } finally {
            decoding.release();
        }
    }

    private Path write(Path work, List<Path> jpegs) throws IOException {
        Path document = work.resolve(FILENAME);
        try (OutputStream output = new BufferedOutputStream(Files.newOutputStream(document))) {
            requireWithinSize(writer.write(jpegs, output));
        }
        return document;
    }

    private MediaAsset save(UUID ownerId, Path document) throws IOException {
        try {
            return upload(ownerId, document);
        } catch (RuntimeException raced) {
            return upload(ownerId, document);
        }
    }

    private MediaAsset upload(UUID ownerId, Path document) throws IOException {
        try (InputStream content = Files.newInputStream(document)) {
            return media.uploadIndependently(ownerId, content, FILENAME).asset();
        }
    }

    private Path file(MediaAsset slide) {
        if (slide.purged()) {
            throw new MediaPurgedException(slide.id());
        }
        return store.resolve(slide.storagePath())
                .orElseThrow(() -> new DomainException("The file of a slide is missing, upload it again"));
    }

    private static long maxDocumentBytes() {
        return FormatLimits.of(PublicationFormat.LINKEDIN_DOCUMENT).media().maxSizeBytes();
    }

    private static void requireWithinSize(long bytes) {
        long limit = maxDocumentBytes();
        if (bytes > limit) {
            throw new DomainException("The document built from the slides is larger than the " + limit
                    + " bytes LinkedIn accepts. Use fewer or smaller slides.");
        }
    }

    private static void delete(Path work) throws IOException {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(work)) {
            for (Path file : files) {
                Files.delete(file);
            }
        }
        Files.delete(work);
    }
}
