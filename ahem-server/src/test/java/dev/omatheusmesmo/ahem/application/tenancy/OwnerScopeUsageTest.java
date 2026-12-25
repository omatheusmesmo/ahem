package dev.omatheusmesmo.ahem.application.tenancy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Every place that reaches past the signed in user, in one list. A new one fails here until it is added, which
 * is the moment to ask whether a request can reach it and what it would answer with.
 * <p>
 * {@code @name} is a method that runs across users, {@code .name} a call to a repository or service method that
 * does, and {@code actingAs} work run as a user named by the code instead of by the request.
 */
class OwnerScopeUsageTest {

    private static final Path SOURCES = Path.of("src/main/java/dev/omatheusmesmo/ahem");

    private static final Pattern ANNOTATED = Pattern.compile(
            "^ *@AcrossOwners\\n(?: *@.*\\n)*[^(\\n]*?\\b(\\w+)\\(", Pattern.MULTILINE);

    private static final Pattern SCOPED = Pattern.compile("(?:\\.|::)\\s*(actingAs|acrossOwners)\\b(?!\\s*\\(\\s*\\))");

    private static final Pattern CALLED = Pattern.compile("(?:\\.|::)\\s*(\\w+AcrossOwners)\\b");

    private static final Pattern REFERENCE = Pattern.compile("\\b(OwnerScope|AcrossOwners)\\b(?!\\()");

    private static final Set<String> PLUMBING = Set.of("adapter/out/persistence/RowSecuritySettings");

    private static final Map<String, String> EXPECTED = Map.ofEntries(
            Map.entry("adapter/in/health/AccountHealthCheck", ".healthAcrossOwners"),
            Map.entry("adapter/in/security/WebSessionIdentityProvider", "actingAs"),
            Map.entry("adapter/out/network/youtube/YouTubeAccountHealthEnricher", ".usageForAcrossOwners"),
            Map.entry("adapter/out/network/youtube/YouTubeMetricsReconfirmationJob",
                    ".deleteNonManualByAccountAcrossOwners .deleteNonManualByPublicationAcrossOwners"
                            + " .findByIdAcrossOwners .findStaleApiSnapshotsByNetworkAcrossOwners"
                            + " .markReconfirmedAcrossOwners @reconfirmStaleSnapshots"),
            Map.entry("adapter/out/network/youtube/YouTubePublisher", ".usageForAcrossOwners"),
            Map.entry("adapter/out/persistence/AuditEventRepositoryAdapter", "@hasSuccessfulSignIn @latestAction"),
            Map.entry("adapter/out/persistence/MediaAssetRepositoryAdapter",
                    "@existsByStoragePathAcrossOwners @storedBytesAcrossOwners"),
            Map.entry("adapter/out/persistence/MediaPurgeRepositoryAdapter",
                    "@purge @queuedAfter @removeFromQueue"),
            Map.entry("adapter/out/persistence/MediaRelocationRepositoryAdapter",
                    "@findAssetsOutsideOwnerDirectoryAcrossOwners @findBySha256AcrossOwners"
                            + " @findVariantsOutsideOwnerDirectoryAcrossOwners @relocateAcrossOwners"),
            Map.entry("adapter/out/persistence/MediaVariantRepositoryAdapter", "@existsByStoragePathAcrossOwners"),
            Map.entry("adapter/out/persistence/MetricSnapshotRepositoryAdapter",
                    "@deleteNonManualByAccountAcrossOwners @deleteNonManualByPublicationAcrossOwners"
                            + " @findStaleApiSnapshotsByNetworkAcrossOwners @markReconfirmedAcrossOwners"),
            Map.entry("adapter/out/persistence/NetworkAppRepositoryAdapter", "@listAcrossOwners"),
            Map.entry("adapter/out/persistence/OAuthClientRepositoryAdapter", "@lockAndCountWithoutGrant"),
            Map.entry("adapter/out/persistence/OAuthPendingRepositoryAdapter", "@consume @find"),
            Map.entry("adapter/out/persistence/PasskeyRepositoryAdapter", "@findByCredentialIdAcrossOwners"),
            Map.entry("adapter/out/persistence/PublicationClaimRepositoryAdapter",
                    "@claimDuePublicationsAcrossOwners @countPublishedOnAccountAcrossOwners @releaseLease @renewLease"),
            Map.entry("adapter/out/persistence/PublicationRepositoryAdapter",
                    "@findByIdAcrossOwners @findPublishedDueForCheckpointAcrossOwners @holdDueAcrossOwners"),
            Map.entry("adapter/out/persistence/RetentionRepositoryAdapter", "@delete"),
            Map.entry("adapter/out/persistence/SocialAccountRepositoryAdapter",
                    "@claimLongPostsCheckAcrossOwners @expiryWarnedForAcrossOwners @findByIdAcrossOwners @findByIdForUpdateAcrossOwners"
                            + " @isSharedThroughInstanceAppAcrossOwners @listAcrossOwners"
                            + " @markExpiryWarnedAcrossOwners"),
            Map.entry("adapter/out/persistence/UserPurgeRepositoryAdapter",
                    "@cancelQueuedPublications @detachRecordedSpend @dropPendingAuthorizations @handOverQuotaUsage @purge"
                            + " @unsharedMediaOutsideOwnDirectory @usersBeingDeleted"),
            Map.entry("adapter/out/persistence/UserSettingsRepositoryAdapter", "@ownersWithWebhookAcrossOwners"),
            Map.entry("adapter/out/persistence/YouTubeQuotaRepositoryAdapter", "@usageForAcrossOwners"),
            Map.entry("adapter/out/webauthn/StoredPasskeyUserProvider", ".findByCredentialIdAcrossOwners"),
            Map.entry("application/limits/LimitsService", "actingAs"),
            Map.entry("application/media/HmacPublicMediaLinks", "actingAs"),
            Map.entry("application/media/MediaOwnerDirectoryMigration",
                    ".existsByStoragePathAcrossOwners .findAssetsOutsideOwnerDirectoryAcrossOwners"
                            + " .findBySha256AcrossOwners .findVariantsOutsideOwnerDirectoryAcrossOwners"
                            + " .relocateAcrossOwners @run"),
            Map.entry("application/media/MediaService", ".existsByStoragePathAcrossOwners"),
            Map.entry("application/media/MediaUploads", "actingAs"),
            Map.entry("application/media/StorageService", ".storedBytesAcrossOwners"),
            Map.entry("application/oauth/AccountTokenRefresher", ".findByIdForUpdateAcrossOwners"),
            Map.entry("application/oauth/LongPostsRefresher",
                    ".claimLongPostsCheckAcrossOwners .findByIdAcrossOwners"),
            Map.entry("application/retention/MediaPurgeBatch", ".existsByStoragePathAcrossOwners"),
            Map.entry("application/metrics/MetricsCollectionJob",
                    ".findPublishedDueForCheckpointAcrossOwners actingAs"),
            Map.entry("application/notify/SecurityAlertNotifier", ".findByIdAcrossOwners actingAs"),
            Map.entry("application/notify/WebhookNotifier", ".findByIdAcrossOwners actingAs"),
            Map.entry("application/oauth/AccountService",
                    ".deleteNonManualByAccountAcrossOwners .findByIdAcrossOwners"
                            + " .findByIdForUpdateAcrossOwners .isSharedThroughInstanceAppAcrossOwners .listAcrossOwners"
                            + " @expiryAcrossOwners @healthAcrossOwners"),
            Map.entry("application/oauth/ExpiryWarningService",
                    ".expiryAcrossOwners .expiryWarnedForAcrossOwners .markExpiryWarnedAcrossOwners"),
            Map.entry("application/oauth/NetworkAppService",
                    ".listAcrossOwners @countNeedingReencryption @reencrypt"),
            Map.entry("application/oauth/OAuthService", "actingAs"),
            Map.entry("application/oauth/TokenRefreshService", ".listAcrossOwners actingAs"),
            Map.entry("application/publishing/PublicationDispatcher", ".claimDuePublicationsAcrossOwners"),
            Map.entry("application/publishing/PublicationStepExecutor", "actingAs"),
            Map.entry("application/publishing/PublicationStepTransactions",
                    ".countPublishedOnAccountAcrossOwners .findByIdAcrossOwners"),
            Map.entry("application/security/ApiKeyService",
                    "@authenticate @bootstrapKeyLingers @registerBootstrapKey"),
            Map.entry("application/security/AppUserService",
                    "@ensureBootstrapAdmin @verifyPasskeySecondFactor @verifyPassword @verifySecondFactor"),
            Map.entry("application/security/InvitationService", "@accept @choose @findUsable"),
            Map.entry("application/security/LockdownService", ".holdDueAcrossOwners"),
            Map.entry("application/security/PasskeyService", "actingAs"),
            Map.entry("application/security/UserDeletionService", "actingAs"),
            Map.entry("application/security/WebSessionService", "actingAs"),
            Map.entry("application/security/oauth/DeviceAuthorizationService",
                    "@approve @deny @findPending @redeem @request"),
            Map.entry("application/security/oauth/OAuthAuthorizationServerService",
                    "@authenticateAccessToken @exchangeAuthorizationCode @refreshTokens @revokeToken"),
            Map.entry("application/settings/UserSettingsService",
                    ".ownersWithWebhookAcrossOwners @countNeedingReencryption @reencrypt"),
            Map.entry("application/vault/EncryptedCredentialVault", "@migrateOne @rotate"),
            Map.entry("application/vault/VaultMigrationService", "@migrate"));

    @Test
    void everyWayPastTheSignedInUserIsListed() throws IOException {
        assertEquals(new TreeMap<>(EXPECTED), found());
    }

    @Test
    void onlyListedFilesReferToTheScope() throws IOException {
        for (Path file : sources()) {
            String name = name(file);
            if (!name.startsWith("application/tenancy/") && !PLUMBING.contains(name)
                    && REFERENCE.matcher(Files.readString(file)).find()) {
                assertTrue(EXPECTED.containsKey(name), name + " refers to OwnerScope or AcrossOwners");
            }
        }
    }

    @Test
    void theRestApiAndTheWebUiHaveNone() throws IOException {
        assertFalse(found().keySet().stream()
                .anyMatch(file -> file.startsWith("adapter/in/rest/") || file.startsWith("adapter/in/web/")));
    }

    @Test
    void everyRepositoryMethodNamedForItRunsAcrossUsers() throws IOException {
        Map<String, String> usage = found();
        for (Path file : sources()) {
            String name = name(file);
            if (!name.startsWith("adapter/out/persistence/") || !name.endsWith("RepositoryAdapter")) {
                continue;
            }
            Matcher declared = Pattern.compile("^ {4}public [^\\n=]*?\\s(\\w+AcrossOwners)\\(", Pattern.MULTILINE)
                    .matcher(Files.readString(file));
            while (declared.find()) {
                assertEquals(true, Set.of(usage.getOrDefault(name, "").split(" ")).contains("@" + declared.group(1)),
                        name + "." + declared.group(1));
            }
        }
    }

    private static Map<String, String> found() throws IOException {
        Map<String, String> usage = new TreeMap<>();
        for (Path file : sources()) {
            String name = name(file);
            if (name.startsWith("application/tenancy/")) {
                continue;
            }
            String source = Files.readString(file);
            Set<String> uses = new TreeSet<>();
            collect(ANNOTATED, source, "@", uses);
            collect(SCOPED, source, "", uses);
            if (!name.startsWith("adapter/out/persistence/") && !name.startsWith("application/port/")) {
                collect(CALLED, source, ".", uses);
            }
            if (!uses.isEmpty()) {
                usage.put(name, String.join(" ", uses));
            }
        }
        return usage;
    }

    private static void collect(Pattern pattern, String source, String prefix, Set<String> uses) {
        Matcher matcher = pattern.matcher(source);
        while (matcher.find()) {
            uses.add(prefix + matcher.group(1));
        }
    }

    private static List<Path> sources() throws IOException {
        try (Stream<Path> files = Files.walk(SOURCES)) {
            return files.filter(file -> file.toString().endsWith(".java")).toList();
        }
    }

    private static String name(Path file) {
        String relative = SOURCES.relativize(file).toString().replace('\\', '/');
        return relative.substring(0, relative.length() - ".java".length());
    }
}
