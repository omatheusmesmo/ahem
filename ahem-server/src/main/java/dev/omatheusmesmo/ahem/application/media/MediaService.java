package dev.omatheusmesmo.ahem.application.media;

import java.io.InputStream;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.limits.LimitsService;
import dev.omatheusmesmo.ahem.application.port.CompositionRepository;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaPurgeRepository;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.MediaVariantRepository;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaVariant;

@ApplicationScoped
public class MediaService {

    private static final int MAX_FILENAME_LENGTH = 512;

    private final MediaStore store;
    private final MediaAssetRepository assets;
    private final MediaVariantRepository variants;
    private final CompositionRepository compositions;
    private final Clock clock;
    private final LimitsService limits;
    private final MediaPurgeRepository cleanup;

    public MediaService(MediaStore store, MediaAssetRepository assets, MediaVariantRepository variants,
            CompositionRepository compositions, Clock clock, LimitsService limits, MediaPurgeRepository cleanup) {
        this.cleanup = cleanup;
        this.limits = limits;
        this.store = store;
        this.assets = assets;
        this.variants = variants;
        this.compositions = compositions;
        this.clock = clock;
    }

    @Transactional
    public UploadOutcome upload(UUID ownerId, InputStream content, String originalFilename) {
        cleanup.holdFiles(ownerId);
        return register(ownerId, store.store(ownerId, content), originalFilename);
    }

    /** Uploads under a claim on the disk reserve that already covers the file. */
    @Transactional
    public UploadOutcome upload(UUID ownerId, InputStream content, String originalFilename, DiskReserve.Claim claim) {
        cleanup.holdFiles(ownerId);
        return register(ownerId, store.store(ownerId, content, claim), originalFilename);
    }

    private UploadOutcome register(UUID ownerId, StoredMedia stored, String originalFilename) {
        Optional<MediaAsset> existing = assets.findBySha256(ownerId, stored.sha256());
        if (existing.isPresent()) {
            return new UploadOutcome(uploadedAgain(existing.get(), stored), false);
        }
        MediaProbeResult probe;
        try {
            limits.requireRoomForMedia(ownerId, stored.sizeBytes());
            probe = MediaProbe.probe(stored.absolutePath());
        } catch (RuntimeException failure) {
            deleteIfUnreferenced(stored.storagePath());
            throw failure;
        }
        MediaAsset created = new MediaAsset(
                UUID.randomUUID(),
                ownerId,
                stored.sha256(),
                sanitizeFilename(originalFilename),
                probe.contentType(),
                stored.sizeBytes(),
                probe.width(),
                probe.height(),
                probe.durationMs(),
                stored.storagePath(),
                clock.instant(),
                probe.videoCodec(),
                probe.audioCodec(),
                probe.frameRate(),
                probe.minFrameRate(),
                probe.maxFrameRate(),
                probe.audioSampleRate(),
                probe.audioChannels());
        return new UploadOutcome(assets.save(created), true);
    }

    /**
     * Commits the asset on its own, so that a file a caller generated keeps its row when the caller's
     * transaction rolls back: it stays visible, deletable and reused by the next identical upload.
     */
    @Transactional(TxType.REQUIRES_NEW)
    public UploadOutcome uploadIndependently(UUID ownerId, InputStream content, String originalFilename) {
        return upload(ownerId, content, originalFilename);
    }

    /**
     * A restored file counts for the user limit again. The limit locks the user, and whoever writes a publication
     * locks the user before the asset, so the check of a purged row comes before the lock of the row and once more
     * after it, in case the cleanup ran in between.
     */
    private MediaAsset uploadedAgain(MediaAsset existing, StoredMedia stored) {
        if (existing.purged()) {
            requireRoomToRestore(existing, stored);
        }
        MediaAsset current = assets.lockById(existing.ownerId(), existing.id()).orElseThrow();
        if (current.purged()) {
            requireRoomToRestore(current, stored);
        }
        String storagePath = current.purged() ? stored.storagePath() : current.storagePath();
        return assets.markUploaded(current.ownerId(), current.id(), storagePath, clock.instant());
    }

    private void requireRoomToRestore(MediaAsset purged, StoredMedia stored) {
        try {
            limits.requireRoomForMedia(purged.ownerId(), purged.sizeBytes());
        } catch (RuntimeException failure) {
            deleteIfUnreferenced(stored.storagePath());
            throw failure;
        }
    }

    public List<MediaAsset> list(UUID ownerId, PageRequest page) {
        return assets.list(ownerId, page);
    }

    /** The media whose file is stored, which is what can be attached to something new. */
    public List<MediaAsset> listAvailable(UUID ownerId, PageRequest page) {
        return assets.listAvailable(ownerId, page);
    }

    public Optional<MediaAsset> findById(UUID ownerId, UUID id) {
        return assets.findById(ownerId, id);
    }

    public Optional<MediaAsset> findBySha256(UUID ownerId, String sha256) {
        if (sha256 == null || sha256.isBlank()) {
            return Optional.empty();
        }
        return assets.findBySha256(ownerId, sha256.strip().toLowerCase()).filter(asset -> !asset.purged());
    }

    public Optional<MediaContent> resolveContent(UUID ownerId, UUID id) {
        return assets.findById(ownerId, id)
                .filter(asset -> !asset.purged())
                .flatMap(asset -> store.resolve(asset.storagePath())
                        .map(path -> new MediaContent(asset, path)));
    }

    @Transactional
    public boolean delete(UUID ownerId, UUID id) {
        Optional<MediaAsset> existing = assets.findById(ownerId, id);
        if (existing.isEmpty()) {
            return false;
        }
        if (assets.isReferencedByNonTerminalPublication(ownerId, id)) {
            throw new MediaInUseException(
                    "Media asset " + id + " is referenced by an active or unpublished publication");
        }
        if (compositions.referencesMedia(ownerId, id)) {
            throw new MediaInUseException(
                    "Media asset " + id + " is part of the composition of a post; remove it there first");
        }
        List<MediaVariant> assetVariants = variants.findByAssetId(ownerId, id);
        boolean deleted = assets.deleteById(ownerId, id);
        if (deleted) {
            for (MediaVariant variant : assetVariants) {
                deleteIfUnreferenced(variant.storagePath());
            }
            deleteIfUnreferenced(existing.get().storagePath());
        }
        return deleted;
    }

    private void deleteIfUnreferenced(String storagePath) {
        if (!assets.existsByStoragePathAcrossOwners(storagePath)
                && !variants.existsByStoragePathAcrossOwners(storagePath)) {
            store.delete(storagePath);
        }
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
