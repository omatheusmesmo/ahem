package dev.omatheusmesmo.ahem.application.security.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.math.BigInteger;
import java.net.URI;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.ProxyKeySource;
import dev.omatheusmesmo.ahem.support.ProxyTokens;

class ProxySigningKeysTest {

    private static final KeyPair PAIR = ProxyTokens.newKeyPair();
    private static final RSAPublicKey PUBLIC = (RSAPublicKey) PAIR.getPublic();

    private final Deque<Runnable> queued = new ArrayDeque<>();
    private final MovingClock clock = new MovingClock();
    private int fetches;
    private List<ProxyKeySource.PublishedKey> published = List.of(key("first"));
    private boolean broken;

    private final ProxyAssertionSettings settings = new ProxyAssertionSettings(true, ProxyTokens.ISSUER,
            Set.of(ProxyTokens.AUDIENCE), URI.create("https://example.cloudflareaccess.com/cdn-cgi/access/certs"),
            new ProtectedPaths(List.of("/ui/*")), Optional.empty(), Duration.ofSeconds(30), Duration.ofSeconds(5),
            Duration.ofSeconds(30), Duration.ofHours(1), Duration.ofHours(24));

    private final ProxySigningKeys keys = new ProxySigningKeys(settings,
            (location, timeout) -> {
                fetches++;
                if (broken) {
                    throw new IllegalStateException("unreachable");
                }
                return published;
            }, clock, executor());

    @Test
    void concurrentCallersShareOneFetch() {
        CompletableFuture<Void> first = keys.refresh();
        CompletableFuture<Void> second = keys.refresh();
        assertSame(first, second);

        runQueued();

        assertTrue(second.isDone());
        assertEquals(1, fetches);
        assertTrue(keys.find("first").isPresent());
    }

    @Test
    void fetchesAreSpacedByTheMinimumInterval() {
        fetchNow();
        clock.advance(Duration.ofSeconds(29));

        assertTrue(keys.refresh().isDone());
        assertTrue(queued.isEmpty());

        clock.advance(Duration.ofSeconds(1));
        fetchNow();
        assertEquals(2, fetches);
    }

    @Test
    void aFailedFetchKeepsThePreviousKeys() {
        fetchNow();
        broken = true;
        clock.advance(Duration.ofMinutes(1));

        fetchNow();

        assertTrue(keys.loaded());
        assertTrue(keys.find("first").isPresent());
    }

    @Test
    void keysThatCannotBeRefreshedAreDroppedAtTheHardMaximumAge() {
        fetchNow();
        broken = true;
        clock.advance(Duration.ofHours(24).minusSeconds(1));
        fetchNow();
        assertTrue(keys.find("first").isPresent());

        clock.advance(Duration.ofSeconds(1));

        assertFalse(keys.loaded());
        assertTrue(keys.find("first").isEmpty());

        broken = false;
        clock.advance(Duration.ofSeconds(30));
        fetchNow();
        assertTrue(keys.find("first").isPresent());
    }

    @Test
    void anAssertionSignedWithAnOutlivedKeyIsRefusedAsUnavailable() {
        ProxyAssertionService service = new ProxyAssertionService(new ProxyAssertionVerifier(settings, clock), keys);
        fetchNow();
        broken = true;
        clock.advance(Duration.ofHours(24));
        Map<String, Object> claims = ProxyTokens.claims("owner@example.com");
        claims.put("iat", clock.instant().getEpochSecond());
        claims.put("nbf", clock.instant().getEpochSecond());
        claims.put("exp", clock.instant().getEpochSecond() + 300);

        CompletableFuture<ProxyAssertionResult> result = service.authenticate(ProxyTokens.signed(PAIR, "first", claims));
        runQueued();

        ProxyAssertionResult.Rejected rejected = assertInstanceOf(ProxyAssertionResult.Rejected.class, result.join());
        assertEquals(ProxyAssertionResult.Reason.KEYS_UNAVAILABLE, rejected.reason());
    }

    @Test
    void aFetchThatNeverSucceededLeavesNoKeys() {
        broken = true;

        fetchNow();

        assertFalse(keys.loaded());
    }

    @Test
    void oldKeysAreFetchedAgainAndARemovedKeyIsForgotten() {
        fetchNow();
        published = List.of(key("second"));
        clock.advance(Duration.ofMinutes(59));
        keys.refreshIfStale();
        assertTrue(queued.isEmpty());

        clock.advance(Duration.ofMinutes(1));
        keys.refreshIfStale();
        runQueued();

        assertTrue(keys.find("second").isPresent());
        assertTrue(keys.find("first").isEmpty());
    }

    @Test
    void onlyUsableRsaSigningKeysAreKeptAndTheirNumberIsBounded() {
        String weak = Base64.getUrlEncoder().encodeToString(BigInteger.ONE.shiftLeft(511).toByteArray());
        List<ProxyKeySource.PublishedKey> usable = IntStream.range(0, ProxySigningKeys.MAX_KEYS + 1)
                .mapToObj(number -> key("key-" + number))
                .toList();
        published = Stream.concat(Stream.of(
                new ProxyKeySource.PublishedKey("weak", "RSA", "RS256", "sig", weak, "AQAB"),
                new ProxyKeySource.PublishedKey("elliptic", "EC", "ES256", "sig", null, null),
                new ProxyKeySource.PublishedKey("encryption", "RSA", "RS256", "enc", modulus(), "AQAB")),
                usable.stream()).toList();

        fetchNow();

        assertTrue(keys.find("weak").isEmpty());
        assertTrue(keys.find("elliptic").isEmpty());
        assertTrue(keys.find("encryption").isEmpty());
        assertTrue(keys.find("key-" + (ProxySigningKeys.MAX_KEYS - 1)).isPresent());
        assertTrue(keys.find("key-" + ProxySigningKeys.MAX_KEYS).isEmpty());
    }

    private void fetchNow() {
        keys.refresh();
        runQueued();
    }

    private void runQueued() {
        while (!queued.isEmpty()) {
            queued.poll().run();
        }
    }

    private ExecutorService executor() {
        ExecutorService executor = mock(ExecutorService.class);
        doAnswer(invocation -> queued.add(invocation.getArgument(0))).when(executor)
                .execute(any(Runnable.class));
        return executor;
    }

    private static ProxyKeySource.PublishedKey key(String id) {
        return new ProxyKeySource.PublishedKey(id, "RSA", "RS256", "sig", modulus(), "AQAB");
    }

    private static String modulus() {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(PUBLIC.getModulus().toByteArray());
    }

    private static final class MovingClock extends Clock {

        private Instant now = Instant.parse("2026-12-21T12:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
