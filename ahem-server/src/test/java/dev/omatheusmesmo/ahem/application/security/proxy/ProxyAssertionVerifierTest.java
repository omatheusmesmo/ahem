package dev.omatheusmesmo.ahem.application.security.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.net.URI;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ProxyTokens;

class ProxyAssertionVerifierTest {

    private static final KeyPair KEYS = ProxyTokens.newKeyPair();
    private static final Instant NOW = Instant.ofEpochSecond(Instant.now().getEpochSecond());

    private final ProxyAssertionVerifier verifier = new ProxyAssertionVerifier(
            new ProxyAssertionSettings(true, ProxyTokens.ISSUER, Set.of(ProxyTokens.AUDIENCE),
                    URI.create("https://example.cloudflareaccess.com/cdn-cgi/access/certs"),
                    new ProtectedPaths(List.of("/ui/*")), Optional.empty(), Duration.ofSeconds(30),
                    Duration.ofSeconds(5), Duration.ofSeconds(30), Duration.ofHours(1),
                    Duration.ofHours(24)),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void aPersonIsIdentifiedByTheEmailAddress() {
        ProxyIdentity identity = accepted(claims());

        assertEquals(Optional.of("owner@example.com"), identity.email());
        assertEquals("owner@example.com", identity.label());
    }

    @Test
    void aServiceTokenHasNoEmailAddress() {
        Map<String, Object> claims = ProxyTokens.serviceTokenClaims();
        claims.put("aud", ProxyTokens.AUDIENCE);

        ProxyIdentity identity = accepted(claims);

        assertEquals(Optional.empty(), identity.email());
        assertEquals("service-token:0123456789abcdef.access", identity.label());
    }

    @Test
    void theClockSkewIsTolerated() {
        Map<String, Object> justExpired = claims();
        justExpired.put("iat", NOW.getEpochSecond() - 300);
        justExpired.put("nbf", NOW.getEpochSecond() - 300);
        justExpired.put("exp", NOW.getEpochSecond() - 29);
        Map<String, Object> slightlyEarly = claims();
        slightlyEarly.put("iat", NOW.getEpochSecond() + 30);
        slightlyEarly.put("nbf", NOW.getEpochSecond() + 30);

        accepted(justExpired);
        accepted(slightlyEarly);
    }

    @Test
    void timeIssuerAndAudienceAreChecked() {
        assertEquals(ProxyAssertionResult.Reason.EXPIRED, refusal("exp", NOW.getEpochSecond() - 30));
        assertEquals(ProxyAssertionResult.Reason.EXPIRED, refusal("exp", null));
        assertEquals(ProxyAssertionResult.Reason.NOT_YET_VALID, refusal("nbf", NOW.getEpochSecond() + 31));
        assertEquals(ProxyAssertionResult.Reason.NOT_YET_VALID, refusal("iat", NOW.getEpochSecond() + 31));
        assertEquals(ProxyAssertionResult.Reason.ISSUER, refusal("iss", ProxyTokens.ISSUER + "/"));
        assertEquals(ProxyAssertionResult.Reason.ISSUER, refusal("iss", null));
        assertEquals(ProxyAssertionResult.Reason.AUDIENCE, refusal("aud", "another-application"));
        assertEquals(ProxyAssertionResult.Reason.AUDIENCE, refusal("aud", null));
    }

    @Test
    void onlyRs256IsAccepted() {
        assertEquals(ProxyAssertionResult.Reason.ALGORITHM,
                unreadable(ProxyTokens.unsigned("first", claims())));
        assertEquals(ProxyAssertionResult.Reason.ALGORITHM,
                unreadable(ProxyTokens.hmacWithPublicKey(KEYS, "first", claims())));
    }

    @Test
    void aValidSignatureWithAnotherAlgorithmNameIsRefused() {
        assertEquals(ProxyAssertionResult.Reason.ALGORITHM,
                unreadable(ProxyTokens.signedWithHeader(KEYS, "{\"alg\":\"RS384\",\"kid\":\"first\"}", claims())));
    }

    @Test
    void aCriticalHeaderOrAnUnusableKeyIdIsRefusedEvenWhenSigned() {
        List.of("{\"alg\":\"RS256\",\"kid\":\"first\",\"crit\":[\"b64\"],\"b64\":true}",
                "{\"alg\":\"RS256\"}",
                "{\"alg\":\"RS256\",\"kid\":\" \"}",
                "{\"alg\":\"RS256\",\"kid\":7}")
                .forEach(header -> assertEquals(ProxyAssertionResult.Reason.MALFORMED,
                        unreadable(ProxyTokens.signedWithHeader(KEYS, header, claims())), header));
    }

    @Test
    void claimsOfTheWrongTypeAreRefused() {
        assertEquals(ProxyAssertionResult.Reason.MALFORMED, refusal("email", 7));
        assertEquals(ProxyAssertionResult.Reason.MALFORMED, refusal("exp", "tomorrow"));
    }

    @Test
    void anAssertionThatExpiresBeforeItWasIssuedIsRefused() {
        assertEquals(ProxyAssertionResult.Reason.MALFORMED, refusal("exp", NOW.getEpochSecond() - 1));
    }

    @Test
    void anythingThatIsNotASignedTokenIsMalformed() {
        List.of("x", "a.b", "a.b.c.d", "..", "!!.!!.!!", "bnVsbA.bnVsbA.c2ln",
                "x".repeat(ProxyAssertionVerifier.MAX_LENGTH + 1))
                .forEach(token -> assertEquals(ProxyAssertionResult.Reason.MALFORMED, unreadable(token), token));
    }

    @Test
    void aSignatureOfAnotherKeyIsRefused() {
        ProxyAssertionResult result = verify(ProxyTokens.signed(ProxyTokens.newKeyPair(), "first", claims()));

        assertEquals(ProxyAssertionResult.Reason.SIGNATURE, rejected(result).reason());
    }

    @Test
    void theKeyIdIsSafeToLog() {
        assertEquals("a?b?", ProxyAssertionVerifier.printable("a b\n"));
        assertEquals(80, ProxyAssertionVerifier.printable("k".repeat(200)).length());
    }

    private static Map<String, Object> claims() {
        Map<String, Object> claims = ProxyTokens.claims("owner@example.com");
        claims.put("iat", NOW.getEpochSecond());
        claims.put("nbf", NOW.getEpochSecond());
        claims.put("exp", NOW.getEpochSecond() + 300);
        return claims;
    }

    private ProxyIdentity accepted(Map<String, Object> claims) {
        ProxyAssertionResult result = verify(ProxyTokens.signed(KEYS, "first", claims));
        return assertInstanceOf(ProxyAssertionResult.Accepted.class, result).identity();
    }

    private ProxyAssertionResult.Reason refusal(String claim, Object value) {
        Map<String, Object> claims = claims();
        claims.put(claim, value);
        return rejected(verify(ProxyTokens.signed(KEYS, "first", claims))).reason();
    }

    private ProxyAssertionResult verify(String token) {
        ProxyAssertionVerifier.Parsed parsed = assertInstanceOf(ProxyAssertionVerifier.Parsed.class,
                verifier.parse(token));
        return verifier.verify(parsed.assertion(), (RSAPublicKey) KEYS.getPublic());
    }

    private ProxyAssertionResult.Reason unreadable(String token) {
        return assertInstanceOf(ProxyAssertionVerifier.Unreadable.class, verifier.parse(token)).rejection().reason();
    }

    private static ProxyAssertionResult.Rejected rejected(ProxyAssertionResult result) {
        return assertInstanceOf(ProxyAssertionResult.Rejected.class, result);
    }
}
