package dev.omatheusmesmo.ahem.application.retention;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.content.PostService;
import dev.omatheusmesmo.ahem.application.content.SeriesService;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionPlan;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionService;
import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.application.port.CompositionRepository;
import dev.omatheusmesmo.ahem.application.port.MediaPurgeRepository;
import dev.omatheusmesmo.ahem.application.port.MediaStore;
import dev.omatheusmesmo.ahem.application.port.MediaUsageRepository;
import dev.omatheusmesmo.ahem.application.port.MediaVariantRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Composition;
import dev.omatheusmesmo.ahem.domain.CompositionFinding;
import dev.omatheusmesmo.ahem.domain.CompositionTarget;
import dev.omatheusmesmo.ahem.domain.FindingSeverity;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaPurgedException;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.MediaVariant;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.TenantRows;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;

/**
 * The purge runs over the whole database, so each test looks only at the assets it created itself.
 */
@QuarkusTest
class MediaCleanupTest {

    private static final Duration PUBLISHED = Duration.ofDays(7);
    private static final Duration UNUSED = Duration.ofDays(30);
    private static final Duration MARGIN = Duration.ofHours(1);
    private static final int ALL = 5000;

    @Inject
    MediaRetentionService cleanup;

    @Inject
    MediaPurgeBatch batch;

    @Inject
    MediaPurgeRepository purges;

    @Inject
    MediaService media;

    @Inject
    MediaStore store;

    @Inject
    MediaUsageRepository usage;

    @Inject
    MediaVariantRepository variants;

    @Inject
    SeriesService series;

    @Inject
    PostService posts;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    PublicationRepository publications;

    @Inject
    CompositionRepository compositions;

    @Inject
    CompositionService composing;

    @Inject
    OwnerScope scope;

    @Inject
    MutableClock clock;

    private Instant now;

    @BeforeEach
    void pinTheClock() {
        now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        clock.fix(now);
    }

    @AfterEach
    void releaseTheClock() {
        clock.reset();
    }

    @ParameterizedTest
    @EnumSource(PublicationStatus.class)
    void removesTheFileOnlyWhenThePublicationCanNoLongerBeSent(PublicationStatus status) throws SQLException {
        MediaAsset asset = oldAsset();
        publication(asset, status, ago(PUBLISHED.plus(MARGIN)));

        cleanup.purge();

        boolean removed = status == PublicationStatus.PUBLISHED || status == PublicationStatus.CANCELLED;
        assertEquals(removed, reload(asset).purged());
        assertEquals(!removed, exists(asset));
    }

    @Test
    void keepsAPublishedFileUntilItsRetentionPassed() throws SQLException {
        MediaAsset asset = oldAsset();
        publication(asset, PublicationStatus.PUBLISHED, ago(PUBLISHED.minus(MARGIN)));

        cleanup.purge();

        assertFalse(reload(asset).purged());
        assertTrue(exists(asset));
    }

    @Test
    void keepsAnAssetThatAScheduledPublicationShares() throws SQLException {
        MediaAsset asset = oldAsset();
        publication(asset, PublicationStatus.PUBLISHED, ago(UNUSED));
        publication(asset, PublicationStatus.SCHEDULED, ago(UNUSED));

        cleanup.purge();

        assertTrue(exists(asset));
    }

    @Test
    void removesAnUnusedUploadOnlyAfterItsRetention() throws SQLException {
        MediaAsset recent = upload(png());
        backdate(recent, UNUSED.minus(MARGIN));
        MediaAsset old = upload(png());
        backdate(old, UNUSED.plus(MARGIN));

        cleanup.purge();

        assertFalse(reload(recent).purged());
        assertTrue(reload(old).purged());
        assertFalse(exists(old));
    }

    @Test
    void stopsCountingARemovedFileAsStored() throws SQLException {
        MediaAsset asset = oldAsset();
        long before = usage.storedBytesAcrossOwners();

        cleanup.purge();

        assertTrue(reload(asset).purged());
        assertTrue(usage.storedBytesAcrossOwners() <= before - asset.sizeBytes());
    }

    @Test
    void keepsAFileThatAnotherRowStillPointsAt() throws SQLException {
        MediaAsset asset = oldAsset();
        UUID other = UUID.randomUUID();
        update("insert into media_asset (id, owner_user_id, sha256, original_filename, content_type, size_bytes,"
                + " storage_path, created_at, last_uploaded_at) select ?, owner_user_id, ?, original_filename,"
                + " content_type, size_bytes, storage_path, created_at, ? from media_asset where id = ?",
                other, UUID.randomUUID().toString().replace("-", "").repeat(2), now, asset.id());

        cleanup.purge();

        assertTrue(reload(asset).purged());
        assertTrue(exists(asset));
    }

    @Test
    void removesVariantsWithTheirOriginal() throws SQLException {
        MediaAsset asset = oldAsset();
        var derived = store.store(Owners.admin(), new ByteArrayInputStream(png()));
        Rows.across(() -> variants.save(Owners.admin(), new MediaVariant(asset.id(), "jpeg", derived.sha256(),
                derived.sizeBytes(), derived.storagePath())));

        cleanup.purge();

        assertTrue(Rows.across(() -> variants.findByAssetIdAndName(Owners.admin(), asset.id(), "jpeg")).isEmpty());
        assertTrue(store.resolve(derived.storagePath()).isEmpty());
    }

    @Test
    void keepsWhatACompositionStillHoldsForLater() throws SQLException {
        MediaAsset asset = oldAsset();
        UUID postId = post();
        Rows.across(() -> compositions.save(Owners.admin(),
                new Composition(postId, null, "Text", false, List.of(asset.id()), List.of(), null), now));

        cleanup.purge();

        assertTrue(exists(asset));
    }

    @Test
    void removesWhatACompositionHeldOnceEverythingItMadeHasEnded() throws SQLException {
        MediaAsset asset = oldAsset();
        UUID postId = composition(asset, ago(UNUSED));
        publication(draft(null, postId).composedAt(1), PublicationStatus.PUBLISHED, ago(PUBLISHED.plus(MARGIN)));

        cleanup.purge();

        assertTrue(reload(asset).purged());
        assertFalse(exists(asset));
    }

    @Test
    void keepsWhatACompositionHeldWhenItWasEditedAfterPublishing() throws SQLException {
        MediaAsset asset = oldAsset();
        UUID postId = composition(asset, ago(PUBLISHED));
        publication(draft(null, postId).composedAt(1), PublicationStatus.PUBLISHED, ago(PUBLISHED.plus(MARGIN)));

        cleanup.purge();

        assertFalse(reload(asset).purged());
        assertTrue(exists(asset));
    }

    @Test
    void readingAPublishedCompositionWithPurgedMediaReportsNoErrorAndANewTargetAsksForTheFile() throws SQLException {
        MediaAsset asset = oldAsset();
        UUID postId = post();
        Publication published = draft(null, postId).composedAt(1);
        CompositionTarget done = target(published.accountId());
        Instant savedAt = ago(UNUSED);
        Rows.across(() -> compositions.save(Owners.admin(),
                new Composition(postId, null, "Text", false, List.of(asset.id()), List.of(done), null), savedAt));
        publication(published, PublicationStatus.PUBLISHED, ago(PUBLISHED.plus(MARGIN)));
        cleanup.purge();
        assertTrue(reload(asset).purged());

        CompositionPlan plan = scope.actingAs(Owners.admin(), () -> composing.preview(Owners.admin(), postId, null));

        assertTrue(plan.findings().stream().noneMatch(finding -> finding.severity() == FindingSeverity.ERROR),
                plan.findings().toString());
        assertTrue(scope.actingAs(Owners.admin(), () -> composing.apply(Owners.admin(), postId, false)).created()
                .isEmpty());

        UUID added = UUID.randomUUID();
        Rows.across(() -> accounts.save(new SocialAccount(added, Owners.admin(), Network.LINKEDIN, "ext-" + added,
                "@" + added, "Account", AccountStatus.ACTIVE, now, now)));
        Composition wider = new Composition(postId, null, "Text", false, List.of(asset.id()),
                List.of(done, new CompositionTarget(added, PublicationFormat.LINKEDIN_POST, null, false, null, null, null,
                        null, null)),
                null);
        List<CompositionFinding> findings = scope
                .actingAs(Owners.admin(), () -> composing.preview(Owners.admin(), postId, wider))
                .findings();
        assertTrue(findings.stream().anyMatch(finding -> finding.severity() == FindingSeverity.ERROR
                && finding.message().contains("Upload the same file again")), findings.toString());
    }

    private static CompositionTarget target(UUID accountId) {
        return new CompositionTarget(accountId, PublicationFormat.X_THREAD, null, false, null, null, null, null, null);
    }

    @Test
    void aRuleThatIsTurnedOffRemovesNothing() throws SQLException {
        MediaAsset unused = oldAsset();
        MediaAsset published = oldAsset();
        publication(published, PublicationStatus.PUBLISHED, ago(UNUSED));

        batch.purge(Instant.EPOCH, ago(UNUSED), now, ALL);
        assertFalse(reload(published).purged());
        assertTrue(reload(unused).purged());

        MediaAsset other = oldAsset();
        batch.purge(ago(PUBLISHED), Instant.EPOCH, now, ALL);
        assertFalse(reload(other).purged());
        assertTrue(reload(published).purged());
    }

    @Test
    void purgedBytesLeaveTheUserLimitAndARestoreHasToFitItAgain() throws SQLException {
        TestUser user = TestUsers.create("editor");
        String token = user.authorize("editor").accessToken();
        byte[] content = png();
        UUID id = UUID.fromString(postMedia(token, content).then().statusCode(201).extract().path("id"));
        update("update media_asset set last_uploaded_at = ? where id = ?", ago(UNUSED.plus(MARGIN)), id);
        cleanup.purge();
        assertEquals(0, mediaBytes(user));

        setLimit(user, content.length - 1);
        postMedia(token, content).then().statusCode(413);
        assertTrue(Rows.across(() -> media.findById(user.id(), id)).orElseThrow().purged());

        assertTrue(Rows.across(() -> media.listAvailable(user.id(), new PageRequest(0, 10))).isEmpty());
        assertEquals(1, Rows.across(() -> media.list(user.id(), new PageRequest(0, 10))).size());

        setLimit(user, content.length);
        postMedia(token, content).then().statusCode(200);
        assertEquals(content.length, mediaBytes(user));
    }

    private static Response postMedia(String token, byte[] content) {
        return ApiKeys.withKey(token).multiPart("file", "cleanup.png", content, "image/png").post("/api/v1/media");
    }

    private static void setLimit(TestUser user, long bytes) {
        ApiKeys.asAdmin().contentType("application/json").body(Map.of("mediaBytes", bytes))
                .when().put("/api/v1/admin/users/" + user.id() + "/limits")
                .then().statusCode(200);
    }

    private static int mediaBytes(TestUser user) {
        return ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + user.id() + "/usage")
                .then().statusCode(200)
                .extract().path("mediaBytes");
    }

    private UUID composition(MediaAsset asset, Instant savedAt) {
        UUID postId = post();
        Rows.across(() -> compositions.save(Owners.admin(),
                new Composition(postId, null, "Text", false, List.of(asset.id()), List.of(), null), savedAt));
        return postId;
    }

    @Test
    void aStopBetweenTheCommitAndTheDeletionLeavesTheFileForTheNextRun() throws SQLException {
        MediaAsset asset = oldAsset();

        batch.purge(now.minus(PUBLISHED), now.minus(UNUSED), now, ALL);

        assertTrue(reload(asset).purged());
        assertTrue(exists(asset));

        cleanup.purge();

        assertFalse(exists(asset));
    }

    @Test
    void uploadingThePurgedContentAgainRestoresTheRowAndTheFile() throws SQLException, IOException {
        byte[] content = png();
        MediaAsset asset = upload(content);
        backdate(asset, UNUSED.plus(MARGIN));
        cleanup.purge();
        assertTrue(Rows.across(() -> media.resolveContent(Owners.admin(), asset.id())).isEmpty());
        assertTrue(Rows.across(() -> media.findBySha256(Owners.admin(), asset.sha256())).isEmpty());

        MediaAsset restored = upload(content);

        assertEquals(asset.id(), restored.id());
        assertNull(restored.purgedAt());
        assertArrayEquals(content, Files.readAllBytes(store.resolve(restored.storagePath()).orElseThrow()));
        cleanup.purge();
        assertFalse(reload(asset).purged());
    }

    @Test
    void purgedMediaCannotBeUsedAgain() throws SQLException {
        MediaAsset asset = oldAsset();
        cleanup.purge();

        MediaPurgedException refused = assertThrows(MediaPurgedException.class,
                () -> scope.actingAs(Owners.admin(), () -> publications.save(draft(asset))));

        assertTrue(refused.getMessage().contains("Upload the same file again"));
    }

    @Test
    void aPublicationBeingSavedKeepsItsFile() throws Exception {
        MediaAsset asset = oldAsset();
        CountDownLatch saved = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Void> saving = CompletableFuture
                .runAsync(() -> Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> {
                    publications.save(draft(asset));
                    saved.countDown();
                    await(release);
                })));
        await(saved);

        cleanup.purge();
        release.countDown();
        saving.get(30, TimeUnit.SECONDS);
        cleanup.purge();

        assertFalse(reload(asset).purged());
        assertTrue(exists(asset));
    }

    @Test
    void aPublicationSavedDuringThePurgeWaitsAndIsRefused() throws Exception {
        MediaAsset asset = oldAsset();
        Publication late = draft(asset);
        CountDownLatch purged = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Void> purging = CompletableFuture.runAsync(() -> QuarkusTransaction.requiringNew().run(() -> {
            purges.purge(now.minus(PUBLISHED), now.minus(UNUSED), now, ALL);
            purged.countDown();
            await(release);
        }));
        await(purged);

        CompletableFuture<Publication> saving = CompletableFuture
                .supplyAsync(() -> scope.actingAs(Owners.admin(), () -> publications.save(late)));
        assertThrows(TimeoutException.class, () -> saving.get(1, TimeUnit.SECONDS));
        release.countDown();
        purging.get(30, TimeUnit.SECONDS);
        ExecutionException refused = assertThrows(ExecutionException.class, () -> saving.get(30, TimeUnit.SECONDS));

        assertTrue(refused.getCause() instanceof MediaPurgedException, refused.getCause().toString());
    }

    @Test
    void aFileIsNotDeletedWhileAnUploadOfItsOwnerIsRunning() throws Exception {
        MediaAsset asset = oldAsset();
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Void> uploading = CompletableFuture
                .runAsync(() -> QuarkusTransaction.requiringNew().run(() -> {
                    purges.holdFiles(Owners.admin());
                    held.countDown();
                    await(release);
                }));
        await(held);

        cleanup.purge();
        assertTrue(exists(asset));
        release.countDown();
        uploading.get(30, TimeUnit.SECONDS);
        cleanup.purge();

        assertFalse(exists(asset));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(30, TimeUnit.SECONDS));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private Instant ago(Duration duration) {
        return now.minus(duration);
    }

    private static byte[] png() {
        return MediaFixtures.png(64, 64, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
    }

    private MediaAsset upload(byte[] content) {
        try {
            return Rows.across(() -> media.upload(Owners.admin(), new ByteArrayInputStream(content), "cleanup.png")).asset();
        } catch (UncheckedIOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private MediaAsset oldAsset() throws SQLException {
        MediaAsset asset = upload(png());
        backdate(asset, UNUSED.plus(MARGIN));
        return asset;
    }

    private MediaAsset reload(MediaAsset asset) {
        return Rows.across(() -> media.findById(Owners.admin(), asset.id())).orElseThrow();
    }

    private boolean exists(MediaAsset asset) {
        return store.resolve(asset.storagePath()).map(Path::toFile).isPresent();
    }

    private void backdate(MediaAsset asset, Duration age) throws SQLException {
        update("update media_asset set last_uploaded_at = ? where id = ?", ago(age), asset.id());
    }

    private UUID post() {
        String slug = "cleanup-" + UUID.randomUUID().toString().substring(0, 8);
        return Rows.across(() -> {
            series.create(Owners.admin(), slug, "Series", "UTC");
            return posts.create(Owners.admin(), slug, 1, "p1", "Post", null).id();
        });
    }

    private Publication draft(MediaAsset asset) {
        return draft(asset, post());
    }

    private Publication draft(MediaAsset asset, UUID postId) {
        UUID accountId = UUID.randomUUID();
        Rows.across(() -> accounts.save(new SocialAccount(accountId, Owners.admin(), Network.X, "ext-" + accountId,
                "@" + accountId, "Account", AccountStatus.ACTIVE, now, now)));
        List<PublicationItemMedia> attached = asset == null ? List.of()
                : List.of(new PublicationItemMedia(asset.id(), 0, MediaRole.PRIMARY, null));
        PublicationItem item = new PublicationItem(UUID.randomUUID(), 0, null, "Text", attached, null);
        return Publication.draft(UUID.randomUUID(), Owners.admin(), postId, accountId, PublicationFormat.X_THREAD,
                false, List.of(item), now);
    }

    private void publication(MediaAsset asset, PublicationStatus status, Instant ended) throws SQLException {
        publication(draft(asset), status, ended);
    }

    private void publication(Publication publication, PublicationStatus status, Instant ended) throws SQLException {
        Publication stored = Rows.across(() -> publications.save(publication));
        update("update publication set status = ?, updated_at = ?, published_at = ? where id = ?", status.name(),
                ended, status == PublicationStatus.PUBLISHED ? ended : null, stored.id());
    }

    private void update(String sql, Object... values) throws SQLException {
        try (Connection connection = TenantRows.asOwner();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                Object value = values[index];
                if (value instanceof Instant instant) {
                    value = instant.atOffset(ZoneOffset.UTC);
                }
                statement.setObject(index + 1, value);
            }
            statement.executeUpdate();
        }
    }
}
