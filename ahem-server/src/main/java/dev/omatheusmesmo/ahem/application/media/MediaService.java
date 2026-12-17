package dev.omatheusmesmo.ahem.application.media;

import java.io.InputStream;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.domain.MediaAsset;

@ApplicationScoped
public class MediaService {

    private static final int MAX_FILENAME_LENGTH = 512;

    private final MediaStore store;
    private final MediaAssetRepository assets;
    private final Clock clock;

    public MediaService(MediaStore store, MediaAssetRepository assets, Clock clock) {
        this.store = store;
        this.assets = assets;
        this.clock = clock;
    }

    @Transactional
    public UploadOutcome upload(InputStream content, String originalFilename) {
        StoredMedia stored = store.store(content);
        Optional<MediaAsset> existing = assets.findBySha256(stored.sha256());
        if (existing.isPresent()) {
            return new UploadOutcome(existing.get(), false);
        }
        MediaProbeResult probe;
        try {
            probe = MediaProbe.probe(stored.absolutePath());
        } catch (RuntimeException failure) {
            store.delete(stored.storagePath());
            throw failure;
        }
        MediaAsset created = new MediaAsset(
                UUID.randomUUID(),
                stored.sha256(),
                sanitizeFilename(originalFilename),
                probe.contentType(),
                stored.sizeBytes(),
                probe.width(),
                probe.height(),
                probe.durationMs(),
                stored.storagePath(),
                clock.instant());
        return new UploadOutcome(assets.save(created), true);
    }

    public Optional<MediaAsset> findById(UUID id) {
        return assets.findById(id);
    }

    public Optional<MediaAsset> findBySha256(String sha256) {
        if (sha256 == null || sha256.isBlank()) {
            return Optional.empty();
        }
        return assets.findBySha256(sha256.strip().toLowerCase());
    }

    public Optional<MediaContent> resolveContent(UUID id) {
        return assets.findById(id)
                .flatMap(asset -> store.resolve(asset.storagePath())
                        .map(path -> new MediaContent(asset, path)));
    }

    @Transactional
    public boolean delete(UUID id) {
        Optional<MediaAsset> existing = assets.findById(id);
        if (existing.isEmpty()) {
            return false;
        }
        if (assets.isReferencedByNonTerminalPublication(id)) {
            throw new MediaInUseException(
                    "Media asset " + id + " is referenced by an active or unpublished publication");
        }
        boolean deleted = assets.deleteById(id);
        if (deleted) {
            store.delete(existing.get().storagePath());
        }
        return deleted;
    }

    private static String sanitizeFilename(String raw) {
        if (raw == null || raw.isBlank()) {
            return "upload";
        }
        Path name = Path.of(raw.replace('\\', '/')).getFileName();
        String cleaned = name == null ? "upload" : name.toString().strip();
        if (cleaned.isEmpty()) {
            return "upload";
        }
        return cleaned.length() > MAX_FILENAME_LENGTH ? cleaned.substring(0, MAX_FILENAME_LENGTH) : cleaned;
    }

    public record UploadOutcome(MediaAsset asset, boolean created) {
    }
}
