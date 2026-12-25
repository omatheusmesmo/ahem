package dev.omatheusmesmo.ahem.application.media;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.media.PublicMediaToken.Claims;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.MediaVariantRepository;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaVariant;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;

@ApplicationScoped
public class HmacPublicMediaLinks implements PublicMediaLinks {

    private static final Logger LOG = Logger.getLogger(HmacPublicMediaLinks.class);

    private final OwnerScope ownerScope;

    private final byte[] signingKey;
    private final PublicMediaConfig config;
    private final PublicMediaAddress address;
    private final Clock clock;
    private final MediaAssetRepository assets;
    private final PublicationRepository publications;
    private final MediaStore store;
    private final MediaVariantRepository variants;
    private final PublicMediaRequests requests;

    public HmacPublicMediaLinks(PublicMediaConfig config, PublicMediaAddress address, Clock clock,
            MediaAssetRepository assets, PublicationRepository publications, MediaStore store,
            MediaVariantRepository variants, OwnerScope ownerScope, PublicMediaRequests requests) {
        this.ownerScope = ownerScope;
        this.signingKey = config.signingKey().map(PublicMediaToken::keyBytes)
                .orElseThrow(PublicMediaToken::missingKey);
        this.config = config;
        this.address = address;
        this.clock = clock;
        this.assets = assets;
        this.publications = publications;
        this.store = store;
        this.variants = variants;
        this.requests = requests;
    }

    @Override
    public IssuedPublicLink issue(UUID ownerId, UUID assetId, UUID publicationId, Duration ttl) {
        return issue(ownerId, assetId, publicationId, ttl, null);
    }

    @Override
    public IssuedPublicLink issue(UUID ownerId, UUID assetId, UUID publicationId, Duration ttl, String variant) {
        if (assetId == null || publicationId == null) {
            throw new IllegalArgumentException("A public media link needs an asset and a publication");
        }
        String normalizedVariant = normalizeVariant(variant);
        Duration effective = ttl == null ? config.ttl() : ttl;
        if (effective == null || effective.isZero() || effective.isNegative()) {
            throw new IllegalArgumentException("Public media TTL must be positive");
        }
        MediaAsset asset = assets.findById(ownerId, assetId)
                .orElseThrow(() -> new ResourceNotFoundException("There is no media asset " + assetId));
        Instant expiresAt = clock.instant().plus(effective);
        String token = PublicMediaToken.sign(signingKey, ownerId, assetId, publicationId, expiresAt, normalizedVariant);
        return new IssuedPublicLink(publicUri(token, filenameFor(asset, normalizedVariant)), expiresAt);
    }

    @Override
    public Optional<ServedPublicMedia> open(String token, String clientAddress) {
        Optional<Resolved> resolved = resolve(token);
        if (resolved.isEmpty()) {
            return Optional.empty();
        }
        Resolved found = resolved.get();
        String address = clientAddress == null || clientAddress.isBlank() ? "unknown" : clientAddress;
        requests.served(found.claims().publicationId());
        LOG.infof("Public media access asset=%s client=%s", found.claims().assetId(), address);
        return Optional.of(new ServedPublicMedia(found.file(), found.contentType(), found.sizeBytes()));
    }

    @Override
    public boolean neverRequested(UUID publicationId, Instant since) {
        return requests.neverRequested(publicationId, since);
    }

    @Override
    public boolean isValid(String token) {
        return PublicMediaToken.verify(signingKey, token)
                .filter(claims -> clock.instant().isBefore(claims.expiresAt()))
                .isPresent();
    }

    private Optional<Resolved> resolve(String token) {
        Optional<Claims> verified = PublicMediaToken.verify(signingKey, token);
        if (verified.isEmpty()) {
            return Optional.empty();
        }
        Claims claims = verified.get();
        if (!clock.instant().isBefore(claims.expiresAt())) {
            return Optional.empty();
        }
        return ownerScope.actingAs(claims.ownerId(), () -> resolve(claims));
    }

    private Optional<Resolved> resolve(Claims claims) {
        Optional<Publication> publication = publications.findById(claims.ownerId(), claims.publicationId());
        if (publication.isEmpty() || publication.get().status() != PublicationStatus.PUBLISHING) {
            return Optional.empty();
        }
        boolean referenced = publication.get().items().stream()
                .flatMap(item -> item.media().stream())
                .anyMatch(media -> media.mediaAssetId().equals(claims.assetId()));
        if (!referenced) {
            return Optional.empty();
        }
        Optional<MediaAsset> asset = assets.findById(claims.ownerId(), claims.assetId());
        if (asset.isEmpty()) {
            return Optional.empty();
        }
        Optional<java.nio.file.Path> file;
        if (claims.variant() == null) {
            file = store.resolve(asset.get().storagePath());
        } else {
            Optional<MediaVariant> variant = variants.findByAssetIdAndName(asset.get().ownerId(), claims.assetId(),
                    claims.variant());
            file = variant.isPresent()
                    ? store.resolve(variant.get().storagePath())
                    : store.resolveVariant(asset.get().storagePath(), claims.variant());
        }
        if (file.isEmpty()) {
            return Optional.empty();
        }
        long sizeBytes;
        try {
            sizeBytes = Files.size(file.get());
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to read public media", failure);
        }
        return Optional.of(new Resolved(claims, file.get(), contentType(asset.get(), claims.variant()), sizeBytes));
    }

    private record Resolved(Claims claims, java.nio.file.Path file, String contentType, long sizeBytes) {
    }

    static String normalizeVariant(String variant) {
        if (variant == null || variant.isBlank()) {
            return null;
        }
        String normalized = variant.strip().toLowerCase(Locale.ROOT);
        if (!normalized.matches("[a-z0-9]{1,32}")) {
            throw new IllegalArgumentException("A public media variant is letters and digits");
        }
        return normalized;
    }

    private URI publicUri(String token, String filename) {
        String base = address.baseUrl();
        if (base.isEmpty()) {
            throw new IllegalStateException("Neither ahem.public-media.base-url nor ahem.public-base-url is set");
        }
        return URI.create(base + "/public/media/" + token + "/" + filename);
    }

    static String filenameFor(MediaAsset asset, String variant) {
        String cleaned = asset.originalFilename().replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
            cleaned = "media";
        }
        if (cleaned.length() > 200) {
            cleaned = cleaned.substring(cleaned.length() - 200);
        }
        if (isJpegVariant(variant)) {
            int dot = cleaned.lastIndexOf('.');
            String stem = dot > 0 ? cleaned.substring(0, dot) : cleaned;
            return stem + ".jpg";
        }
        return cleaned;
    }

    static String contentType(MediaAsset asset, String variant) {
        if (isJpegVariant(variant)) {
            return "image/jpeg";
        }
        return asset.contentType();
    }

    private static boolean isJpegVariant(String variant) {
        return MediaVariantService.INSTAGRAM_JPEG_VARIANT.equals(variant)
                || MediaVariantService.INSTAGRAM_REEL_COVER_JPEG_VARIANT.equals(variant);
    }
}
