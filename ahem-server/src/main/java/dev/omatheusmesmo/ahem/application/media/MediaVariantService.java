package dev.omatheusmesmo.ahem.application.media;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.ImageTranscoder;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaPurgeRepository;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.MediaVariantRepository;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaPurgedException;
import dev.omatheusmesmo.ahem.domain.MediaVariant;
import io.quarkus.narayana.jta.QuarkusTransaction;

@ApplicationScoped
public class MediaVariantService {

    public static final String INSTAGRAM_JPEG_VARIANT = "jpeg";
    public static final String INSTAGRAM_REEL_COVER_JPEG_VARIANT = "reelcoverjpeg";

    private final MediaAssetRepository assets;
    private final MediaVariantRepository variants;
    private final MediaStore store;
    private final ImageTranscoder transcoder;
    private final MediaConfig config;
    private final MediaPurgeRepository cleanup;
    private final DiskReserve reserve;

    public MediaVariantService(MediaAssetRepository assets, MediaVariantRepository variants, MediaStore store,
            ImageTranscoder transcoder, MediaConfig config, MediaPurgeRepository cleanup, DiskReserve reserve) {
        this.cleanup = cleanup;
        this.reserve = reserve;
        this.assets = assets;
        this.variants = variants;
        this.store = store;
        this.transcoder = transcoder;
        this.config = config;
    }

    public Optional<MediaVariantContent> prepareInstagramJpeg(UUID ownerId, UUID assetId) {
        return prepareInstagramJpeg(ownerId, assetId, INSTAGRAM_JPEG_VARIANT, false, false);
    }

    /** Like {@link #prepareInstagramJpeg}, but never refused for disk space: stored media stays publishable. */
    public Optional<MediaVariantContent> prepareInstagramJpegForPublishing(UUID ownerId, UUID assetId) {
        return prepareInstagramJpeg(ownerId, assetId, INSTAGRAM_JPEG_VARIANT, false, true);
    }

    /** The cover of a reel, never refused for disk space: stored media stays publishable. */
    public Optional<MediaVariantContent> prepareInstagramReelCoverJpegForPublishing(UUID ownerId, UUID assetId) {
        return prepareInstagramJpeg(ownerId, assetId, INSTAGRAM_REEL_COVER_JPEG_VARIANT, true, true);
    }

    private Optional<MediaVariantContent> prepareInstagramJpeg(UUID ownerId, UUID assetId, String variantName,
            boolean reelCover, boolean publishing) {
        Optional<MediaAsset> found = assets.findById(ownerId, assetId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        MediaAsset asset = found.get();
        if (asset.purged()) {
            throw new MediaPurgedException(asset.id());
        }
        validateDimensions(asset, reelCover);
        if ("image/jpeg".equals(asset.contentType())) {
            validateJpeg(asset.width(), asset.height(), asset.sizeBytes(), reelCover);
            return registerOriginalJpeg(asset, variantName);
        }
        if (!"image/png".equals(asset.contentType())) {
            throw new DomainException("Instagram images must be PNG or JPEG");
        }

        Optional<MediaVariantContent> cached = resolveCached(asset, variantName, reelCover);
        if (cached.isPresent()) {
            return cached;
        }
        return transcode(asset, variantName, reelCover, publishing);
    }

    private Optional<MediaVariantContent> registerOriginalJpeg(MediaAsset asset, String variantName) {
        Optional<Path> file = store.resolve(asset.storagePath());
        if (file.isEmpty()) {
            return Optional.empty();
        }
        MediaVariant variant = variants.save(asset.ownerId(), new MediaVariant(asset.id(), variantName, asset.sha256(),
                asset.sizeBytes(), asset.storagePath()));
        return Optional.of(new MediaVariantContent("image/jpeg", variant.sha256(), variant.sizeBytes(), file.get()));
    }

    private Optional<MediaVariantContent> resolveCached(MediaAsset asset, String variantName, boolean reelCover) {
        Optional<MediaVariant> existing = variants.findByAssetIdAndName(asset.ownerId(), asset.id(), variantName);
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        MediaVariant variant = existing.get();
        Optional<Path> file = store.resolve(variant.storagePath());
        if (file.isEmpty()) {
            variants.deleteByAssetIdAndName(asset.ownerId(), asset.id(), variantName);
            return Optional.empty();
        }
        long actualSize = size(file.get());
        validateJpeg(asset.width(), asset.height(), actualSize, reelCover);
        return Optional.of(new MediaVariantContent("image/jpeg", variant.sha256(), actualSize, file.get()));
    }

    private Optional<MediaVariantContent> transcode(MediaAsset asset, String variantName, boolean reelCover,
            boolean publishing) {
        Optional<Path> source = store.resolve(asset.storagePath());
        if (source.isEmpty()) {
            return Optional.empty();
        }
        Path temporaryFile = null;
        try {
            Path uploads = Path.of(config.uploadsDir()).toAbsolutePath().normalize();
            Files.createDirectories(uploads);
            temporaryFile = Files.createTempFile(uploads, "instagram-", ".jpg");
            ImageTranscoder.TranscodedImage converted = transcoder.transcodePngToJpeg(source.get(), temporaryFile);
            long sizeBytes = Files.size(temporaryFile);
            validateJpeg(converted.width(), converted.height(), sizeBytes, reelCover);
            MediaVariant variant = storeVariant(asset, variantName, temporaryFile, publishing);
            Path file = store.resolve(variant.storagePath())
                    .orElseThrow(() -> new IllegalStateException("Stored Instagram JPEG variant is missing"));
            return Optional.of(new MediaVariantContent("image/jpeg", variant.sha256(), variant.sizeBytes(), file));
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to prepare Instagram JPEG", failure);
        } finally {
            if (temporaryFile != null) {
                try {
                    Files.deleteIfExists(temporaryFile);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private MediaVariant storeVariant(MediaAsset asset, String variantName, Path temporaryFile, boolean publishing) {
        return QuarkusTransaction.joiningExisting().call(() -> {
            cleanup.holdFiles(asset.ownerId());
            StoredMedia stored = storeFile(asset.ownerId(), temporaryFile, publishing);
            return variants.save(asset.ownerId(), new MediaVariant(asset.id(), variantName, stored.sha256(),
                    stored.sizeBytes(), stored.storagePath()));
        });
    }

    private StoredMedia storeFile(UUID ownerId, Path file, boolean publishing) {
        try (InputStream input = Files.newInputStream(file)) {
            return publishing ? store.store(ownerId, input, reserve.exempt()) : store.store(ownerId, input);
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to store the Instagram JPEG", failure);
        }
    }

    private static void validateDimensions(MediaAsset asset, boolean reelCover) {
        if (reelCover) {
            InstagramImagePolicy.validateReelCoverDimensions(asset.width(), asset.height());
        } else {
            InstagramImagePolicy.validateDimensions(asset.width(), asset.height());
        }
    }

    private static void validateJpeg(int width, int height, long sizeBytes, boolean reelCover) {
        if (reelCover) {
            InstagramImagePolicy.validateReelCoverJpeg(width, height, sizeBytes);
        } else {
            InstagramImagePolicy.validateJpeg(width, height, sizeBytes);
        }
    }

    private static long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to read Instagram JPEG variant", failure);
        }
    }
}
