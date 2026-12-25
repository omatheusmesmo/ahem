package dev.omatheusmesmo.ahem.application.media;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.media.MediaService.UploadOutcome;
import dev.omatheusmesmo.ahem.application.media.UploadRefusedException.Reason;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.Role;
import io.quarkus.runtime.configuration.MemorySize;

/**
 * Uploads by ticket, for a client that can send bytes over HTTP but holds no credential for the API: issuing a
 * signed {@link UploadTicket} and redeeming it.
 */
@ApplicationScoped
public class MediaUploads {

    private static final Logger LOG = Logger.getLogger(MediaUploads.class);
    private static final int BUFFER_SIZE = 8192;
    private static final int COPIES_DURING_UPLOAD = 2;
    private static final Set<Role> UPLOAD_ROLE = Set.of(Role.EDITOR);

    private final byte[] signingKey;
    private final long maxBytes;
    private final MediaConfig config;
    private final OAuthConfig oauth;
    private final Clock clock;
    private final MediaService media;
    private final DiskReserve reserve;
    private final LockdownService lockdown;
    private final AppUserRepository users;
    private final OwnerScope ownerScope;

    public MediaUploads(PublicMediaConfig publicMedia,
            @ConfigProperty(name = "quarkus.http.limits.max-body-size") MemorySize maxBodySize,
            MediaConfig config, OAuthConfig oauth, Clock clock, MediaService media, DiskReserve reserve,
            LockdownService lockdown, AppUserRepository users, OwnerScope ownerScope) {
        this.signingKey = publicMedia.signingKey().map(PublicMediaToken::keyBytes)
                .orElseThrow(PublicMediaToken::missingKey);
        this.maxBytes = maxBodySize.asLongValue();
        this.config = config;
        this.oauth = oauth;
        this.clock = clock;
        this.media = media;
        this.reserve = reserve;
        this.lockdown = lockdown;
        this.users = users;
        this.ownerScope = ownerScope;
    }

    /**
     * A ticket for one file of the given owner, or the asset the owner already has with that content.
     */
    public IssuedUpload issue(UUID ownerId, String filename, long sizeBytes, String sha256) {
        lockdown.requirePublishingAllowed();
        if (sizeBytes > maxBytes) {
            throw new UploadRefusedException(Reason.TOO_LARGE,
                    "The file is larger than the " + maxBytes + "-byte limit of this server. Send a smaller file.");
        }
        Optional<MediaAsset> existing = media.findBySha256(ownerId, sha256);
        if (existing.isPresent()) {
            return new IssuedUpload(existing.get(), null, null);
        }
        String base = NetworkClientSettings.publicBaseUrl(oauth);
        if (base.isEmpty()) {
            throw new DomainException("ahem.public-base-url (AHEM_PUBLIC_BASE_URL) is not set, so there is no"
                    + " address to upload to. Ask the administrator to set it.");
        }
        reserve.claim(uploadsDir(), sizeBytes, COPIES_DURING_UPLOAD).close();
        Instant expiresAt = clock.instant().plus(config.uploadTicketTtl());
        String ticket = new UploadTicket(ownerId, sha256, sizeBytes, expiresAt, filename).sign(signingKey);
        return new IssuedUpload(null, URI.create(base + "/public/uploads/" + ticket), expiresAt);
    }

    /** Signature and expiry only, without the database, so that it may run on the event loop. */
    public boolean isValid(String ticket) {
        return verify(ticket).isPresent();
    }

    /**
     * Stores the body of a ticket holder. The bytes are spooled to disk and must have the size and the SHA-256 the
     * ticket was issued for.
     *
     * @param contentLength the declared length of the body, or {@code null}
     * @throws PublicMediaNotFoundException when the ticket is bad, expired, or its owner is not active
     */
    public UploadOutcome redeem(String ticket, String contentLength, InputStream body, String clientAddress) {
        UploadTicket claims = verify(ticket).orElseThrow(PublicMediaNotFoundException::new);
        requireActiveOwner(claims.ownerId());
        lockdown.requirePublishingAllowed();
        requireDeclaredLength(contentLength, claims.sizeBytes());
        Path directory = uploadsDir();
        Path spool = null;
        try (DiskReserve.Claim claim = reserve.claim(directory, claims.sizeBytes(), COPIES_DURING_UPLOAD)) {
            Files.createDirectories(directory);
            spool = Files.createTempFile(directory, "ticket-", ".part");
            receive(body, spool, claim, claims);
            lockdown.requirePublishingAllowed();
            UploadOutcome outcome = store(claims, spool);
            LogFields.event("media.uploaded")
                    .and(LogField.MEDIA_ID, outcome.asset().id())
                    .and(LogField.CLIENT_ADDRESS, clientAddress)
                    .log(LOG, Level.INFO, "media uploaded");
            return outcome;
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to receive the uploaded media", failure);
        } finally {
            delete(spool);
        }
    }

    private Optional<UploadTicket> verify(String ticket) {
        return UploadTicket.verify(signingKey, ticket).filter(claims -> !claims.expiredAt(clock.instant()));
    }

    private UploadOutcome store(UploadTicket claims, Path spool) throws IOException {
        return ownerScope.actingAs(claims.ownerId(), () -> {
            try (InputStream content = Files.newInputStream(spool)) {
                return media.upload(claims.ownerId(), content, claims.filename());
            }
        });
    }

    private void requireActiveOwner(UUID ownerId) {
        ownerScope.actingAs(ownerId, () -> users.findById(ownerId))
                .filter(AppUser::isActive)
                .filter(owner -> owner.effectiveRoles(UPLOAD_ROLE).contains(Role.EDITOR))
                .orElseThrow(PublicMediaNotFoundException::new);
    }

    private Path uploadsDir() {
        return Path.of(config.uploadsDir());
    }

    private static void requireDeclaredLength(String contentLength, long expected) {
        if (contentLength != null && !contentLength.strip().equals(Long.toString(expected))) {
            throw new UploadRefusedException(Reason.LENGTH_MISMATCH,
                    "Content-Length differs from the size the upload was requested for. Send that exact file.");
        }
    }

    private static void receive(InputStream body, Path spool, DiskReserve.Claim claim, UploadTicket claims)
            throws IOException {
        MessageDigest digest = sha256();
        long received = 0;
        byte[] buffer = new byte[BUFFER_SIZE];
        try (OutputStream out = Files.newOutputStream(spool)) {
            int read = body.read(buffer);
            while (read >= 0) {
                received += read;
                if (received > claims.sizeBytes()) {
                    throw new UploadRefusedException(Reason.TOO_LARGE,
                            "The body is larger than the size the upload was requested for.");
                }
                claim.ensure(read);
                out.write(buffer, 0, read);
                claim.written(read);
                digest.update(buffer, 0, read);
                read = body.read(buffer);
            }
        }
        if (received != claims.sizeBytes() || !HexFormat.of().formatHex(digest.digest()).equals(claims.sha256())) {
            throw new DomainException("The uploaded bytes do not match the size and SHA-256 the upload was requested"
                    + " for. Send that exact file, or request a new upload.");
        }
    }

    private static void delete(Path spool) {
        if (spool == null) {
            return;
        }
        try {
            Files.deleteIfExists(spool);
        } catch (IOException failure) {
            LogFields.event("media.upload_spool_left")
                    .and(LogField.REASON, failure.getClass().getSimpleName())
                    .log(LOG, Level.WARN, "temporary upload file not deleted");
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }

    /**
     * @param existing the asset the owner already has, in which case there is nothing to upload
     */
    public record IssuedUpload(MediaAsset existing, URI uploadUrl, Instant expiresAt) {
    }
}
