package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.out.media.FileStoreDiskSpace;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.media.DiskReserve;
import dev.omatheusmesmo.ahem.application.media.StorageService;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.MultipartBodies;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import io.restassured.response.Response;

@QuarkusTest
class MediaDiskReserveTest {

    private static final long RESERVE = 1024 * 1024;
    private static final Pattern CSRF = Pattern.compile("name=\"csrf-token\" value=\"([^\"]+)\"");

    @Inject
    DiskReserve reserve;

    @Inject
    StorageService storage;

    @Inject
    AuditService audit;

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    private final FakeDiskSpace disk = new FakeDiskSpace();

    @BeforeEach
    void replaceTheFreeSpaceSource() {
        QuarkusMock.installMockForType(disk, FileStoreDiskSpace.class);
    }

    @Test
    void refusesAnUploadOfKnownSizeAndLeavesNothingBehind() throws Exception {
        disk.free = RESERVE + 10_000;
        List<Path> before = mediaFiles();

        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "big.png", png(200_000), "image/png")
                .when().post("/api/v1/media")
                .then()
                .statusCode(507)
                .contentType("application/problem+json")
                .body("title", equalTo("Insufficient Storage"));

        assertNothingLeftSince(before);
    }

    @Test
    void refusesAChunkedUploadWhileItStreamsToTheUploadsDirectory() throws Exception {
        disk.shrinkAsFilled(Path.of(ConfigProvider.getConfig().getValue("ahem.media.uploads-dir", String.class)));
        disk.free = RESERVE + 10_000;
        List<Path> before = mediaFiles();

        HttpResponse<String> response = MultipartBodies.uploadChunked(RestAssured.port,
                ApiKeys.secretWith("editor"), png(2_000_000));

        assertEquals(507, response.statusCode(), response.body());
        assertNothingLeftSince(before);
    }

    @Test
    void acceptsAChunkedUploadThatFits() throws Exception {
        disk.free = RESERVE + 100_000_000;

        HttpResponse<String> response = MultipartBodies.uploadChunked(RestAssured.port,
                ApiKeys.secretWith("editor"), png(2_000_000));

        assertEquals(201, response.statusCode(), response.body());
        awaitNoClaims();
    }

    @Test
    void aLowDiskDoesNotFailReadiness() {
        disk.free = 0;

        RestAssured.given()
                .when().get(readiness)
                .then()
                .statusCode(200);
    }

    @Test
    void refusesAKitThatDoesNotFitBeforeWritingAnyOfIt() throws Exception {
        String slug = kit();
        disk.free = RESERVE + 150_000;
        List<Path> before = mediaFiles();

        ApiKeys.asAdmin()
                .contentType("application/json")
                .body("""
                        {"path":"%s","startDate":"2031-01-06"}
                        """.formatted(slug))
                .when().post("/api/v1/kits/import-path")
                .then()
                .statusCode(507)
                .contentType("application/problem+json");

        assertNothingLeftSince(before);
    }

    @Test
    void theWebImportShowsTheRefusalOnThePage() throws Exception {
        String slug = kit();
        disk.free = RESERVE + 150_000;
        Response signedIn = RestAssured.given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check");
        String session = signedIn.cookie("ahem-session");
        Response page = RestAssured.given().cookie("ahem-session", session).when().get("/ui/import");
        Matcher csrf = CSRF.matcher(page.asString());
        assertTrue(csrf.find(), page.asString());

        RestAssured.given().redirects().follow(false)
                .cookie("ahem-session", session)
                .cookies(page.cookies())
                .formParam("csrf-token", csrf.group(1))
                .formParam("path", slug)
                .formParam("startDate", "2031-01-06")
                .when().post("/ui/import/preview")
                .then().statusCode(507)
                .contentType("text/html")
                .body(containsString("There is not enough free space"));
    }

    @Test
    void theAdministratorSeesTheVolumeAndNobodyElse() {
        disk.free = RESERVE + 100_000_000;
        byte[] png = png(100_000);
        ApiKeys.withKey(ApiKeys.secretWith("editor"))
                .multiPart("file", "counted.png", png, "image/png")
                .when().post("/api/v1/media")
                .then().statusCode(201);

        ApiKeys.asAdmin()
                .when().get("/api/v1/admin/storage")
                .then()
                .statusCode(200)
                .body("freeBytes", equalTo((int) (RESERVE + 100_000_000)))
                .body("reserveBytes", equalTo((int) RESERVE))
                .body("mediaBytes", greaterThanOrEqualTo(png.length));
        ApiKeys.withKey(ApiKeys.secretWith("approver"))
                .when().get("/api/v1/admin/storage")
                .then().statusCode(403);
        String session = RestAssured.given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie("ahem-session");
        RestAssured.given().cookie("ahem-session", session)
                .when().get("/ui/admin/storage")
                .then().statusCode(200)
                .body(containsString("Used by media"));
    }

    @Test
    void theAdministratorIsWarnedOnceUntilTheSpaceHasRecovered() {
        disk.free = 10 * RESERVE;
        storage.checkFreeSpace();
        Instant since = Instant.now();

        disk.free = RESERVE + RESERVE / 2;
        storage.checkFreeSpace();
        storage.checkFreeSpace();
        disk.free = 2 * RESERVE + 1;
        storage.checkFreeSpace();
        disk.free = RESERVE;
        storage.checkFreeSpace();
        assertEquals(1, warningsSince(since));

        disk.free = 3 * RESERVE;
        storage.checkFreeSpace();
        disk.free = RESERVE;
        storage.checkFreeSpace();
        assertEquals(2, warningsSince(since));
    }

    private long warningsSince(Instant since) {
        return Rows.across(() -> audit.list(PageRequest.first(PageRequest.MAX_SIZE))).stream()
                .filter(event -> StorageService.LOW.equals(event.action()) && !event.at().isBefore(since))
                .count();
    }

    private static String kit() throws IOException {
        String slug = "kit-" + UUID.randomUUID().toString().substring(0, 8);
        Path kits = Path.of(ConfigProvider.getConfig().getValue("ahem.kits.root", String.class));
        Path folder = kits.resolve(slug).resolve("post-01-launch").resolve("1-x-thread");
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("1-post.txt"), "Launch post");
        Files.write(folder.resolve("1-post-image.png"), png(100_000));
        Files.writeString(folder.resolve("2-post.txt"), "Second post");
        Files.write(folder.resolve("2-post-image.png"), png(100_000));
        return slug;
    }

    private static byte[] png(int size) {
        byte[] tail = new byte[size];
        UUID id = UUID.randomUUID();
        System.arraycopy(id.toString().getBytes(), 0, tail, 0, 36);
        return MediaFixtures.png(64, 64, tail);
    }

    private static List<Path> mediaFiles() {
        try (Stream<Path> walk = Files.walk(SecurityTestResource.mediaRoot())) {
            return walk.filter(Files::isRegularFile).toList();
        } catch (IOException | UncheckedIOException vanished) {
            return mediaFiles();
        }
    }

    private void assertNothingLeftSince(List<Path> before) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        List<Path> added;
        do {
            added = mediaFiles().stream().filter(file -> !before.contains(file)).toList();
            if (added.isEmpty()) {
                break;
            }
            Thread.sleep(50);
        } while (System.nanoTime() < deadline);
        assertTrue(added.isEmpty(), "left behind: " + added);
        awaitNoClaims();
    }

    private void awaitNoClaims() throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (reserve.claimedBytes() != 0 && System.nanoTime() < deadline) {
            Thread.sleep(50);
        }
        assertEquals(0, reserve.claimedBytes());
    }

    static class FakeDiskSpace extends FileStoreDiskSpace {

        volatile long free = Long.MAX_VALUE;
        private volatile Path filling;
        private volatile long filledBefore;

        /** Only this directory is low, and writing to it uses the free space up. */
        void shrinkAsFilled(Path directory) {
            filledBefore = bytesIn(directory);
            filling = directory;
        }

        private static long bytesIn(Path directory) {
            try (Stream<Path> walk = Files.walk(directory)) {
                return walk.mapToLong(path -> path.toFile().isFile() ? path.toFile().length() : 0).sum();
            } catch (IOException | UncheckedIOException vanished) {
                return 0;
            }
        }

        @Override
        public long usableBytes(Path directory) {
            if (filling == null) {
                return free;
            }
            return filling.equals(directory) ? free - (bytesIn(filling) - filledBefore) : Long.MAX_VALUE;
        }
    }
}
