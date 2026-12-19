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
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.MediaVariantRepository;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaVariant;

@ApplicationScoped
public class MediaVariantService {

    public static final String INSTAGRAM_JPEG_VARIANT = "jpeg";

    private final MediaAssetRepository assets;
    private final MediaVariantRepository variants;
    private final MediaStore store;
    private final ImageTranscoder transcoder;
    private final MediaConfig config;

    public MediaVariantService(MediaAssetRepository assets, MediaVariantRepository variants, MediaStore store,
            ImageTranscoder transcoder, MediaConfig config) {
        this.assets = assets;
        this.variants = variants;
        this.store = store;
        this.transcoder = transcoder;
        this.config = config;
    }

    public Optional<MediaVariantContent> prepareInstagramJpeg(UUID assetId) {
        Optional<MediaAsset> found = assets.findById(assetId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        MediaAsset asset = found.get();
        InstagramImagePolicy.validateDimensions(asset.width(), asset.height());
        if ("image/jpeg".equals(asset.contentType())) {
            InstagramImagePolicy.validateJpeg(asset.width(), asset.height(), asset.sizeBytes());
            return registerOriginalJpeg(asset);
        }
        if (!"image/png".equals(asset.contentType())) {
            throw new DomainException("Instagram feed images must be PNG or JPEG");
        }

        Optional<MediaVariantContent> cached = resolveCached(asset);
        if (cached.isPresent()) {
            return cached;
        }
        return transcode(asset);
    }

    private Optional<MediaVariantContent> registerOriginalJpeg(MediaAsset asset) {
        Optional<Path> file = store.resolve(asset.storagePath());
        if (file.isEmpty()) {
            return Optional.empty();
        }
        MediaVariant variant = variants.save(new MediaVariant(asset.id(), INSTAGRAM_JPEG_VARIANT, asset.sha256(),
                asset.sizeBytes(), asset.storagePath()));
        return Optional.of(new MediaVariantContent("image/jpeg", variant.sha256(), variant.sizeBytes(), file.get()));
    }

    private Optional<MediaVariantContent> resolveCached(MediaAsset asset) {
        Optional<MediaVariant> existing = variants.findByAssetIdAndName(asset.id(), INSTAGRAM_JPEG_VARIANT);
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        MediaVariant variant = existing.get();
        Optional<Path> file = store.resolve(variant.storagePath());
        if (file.isEmpty()) {
            variants.deleteByAssetIdAndName(asset.id(), INSTAGRAM_JPEG_VARIANT);
            return Optional.empty();
        }
        long actualSize = size(file.get());
        InstagramImagePolicy.validateJpeg(asset.width(), asset.height(), actualSize);
        return Optional.of(new MediaVariantContent("image/jpeg", variant.sha256(), actualSize, file.get()));
    }

    private Optional<MediaVariantContent> transcode(MediaAsset asset) {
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
            InstagramImagePolicy.validateJpeg(converted.width(), converted.height(), sizeBytes);
            StoredMedia stored;
            try (InputStream input = Files.newInputStream(temporaryFile)) {
                stored = store.store(input);
            }
            MediaVariant variant = variants.save(new MediaVariant(asset.id(), INSTAGRAM_JPEG_VARIANT,
                    stored.sha256(), stored.sizeBytes(), stored.storagePath()));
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

    private static long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to read Instagram JPEG variant", failure);
        }
    }
}
