package dev.omatheusmesmo.ahem.application.security.proxy;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

import io.hyperfoil.tools.jjq.mapper.JqMapper;

/**
 * Parses and checks an assertion with the JDK alone. Only RS256 is accepted: the algorithm comes from this list and
 * never from the token.
 */
@ApplicationScoped
public class ProxyAssertionVerifier {

    static final int MAX_LENGTH = 16 * 1024;
    private static final int MAX_KEY_ID_IN_LOG = 80;
    private static final Set<String> ALLOWED_ALGORITHMS = Set.of("RS256");
    private static final String JCA_ALGORITHM = "SHA256withRSA";

    private final ProxyAssertionSettings settings;
    private final JqMapper json;
    private final Clock clock;

    public ProxyAssertionVerifier(ProxyAssertionSettings settings, JqMapper json, Clock clock) {
        this.settings = settings;
        this.json = json;
        this.clock = clock;
    }

    sealed interface Parsing {
    }

    record Parsed(ParsedAssertion assertion) implements Parsing {
    }

    record Unreadable(ProxyAssertionResult.Rejected rejection) implements Parsing {
    }

    Parsing parse(String token) {
        if (token.length() > MAX_LENGTH) {
            return unreadable(ProxyAssertionResult.Reason.MALFORMED, "");
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3 || parts[0].isEmpty() || parts[1].isEmpty()) {
            return unreadable(ProxyAssertionResult.Reason.MALFORMED, "");
        }
        try {
            AssertionHeader header = json.fromJson(decodeText(parts[0]), AssertionHeader.class);
            if (header == null) {
                return unreadable(ProxyAssertionResult.Reason.MALFORMED, "");
            }
            String keyId = printable(header.kid());
            if (header.alg() == null || !ALLOWED_ALGORITHMS.contains(header.alg())) {
                return unreadable(ProxyAssertionResult.Reason.ALGORITHM, keyId);
            }
            if (header.kid() == null || header.kid().isBlank() || header.crit() != null || parts[2].isEmpty()) {
                return unreadable(ProxyAssertionResult.Reason.MALFORMED, keyId);
            }
            AssertionClaims claims = json.fromJson(decodeText(parts[1]), AssertionClaims.class);
            if (claims == null) {
                return unreadable(ProxyAssertionResult.Reason.MALFORMED, keyId);
            }
            byte[] signedContent = (parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII);
            return new Parsed(new ParsedAssertion(header.kid(), signedContent, decode(parts[2]), claims));
        } catch (RuntimeException undecodable) {
            return unreadable(ProxyAssertionResult.Reason.MALFORMED, "");
        }
    }

    ProxyAssertionResult verify(ParsedAssertion assertion, RSAPublicKey key) {
        String keyId = printable(assertion.keyId());
        if (!signatureMatches(assertion, key)) {
            return new ProxyAssertionResult.Rejected(ProxyAssertionResult.Reason.SIGNATURE, keyId);
        }
        AssertionClaims claims = assertion.claims();
        Optional<ProxyAssertionResult.Reason> refusal = refusal(claims);
        if (refusal.isPresent()) {
            return new ProxyAssertionResult.Rejected(refusal.get(), keyId);
        }
        return new ProxyAssertionResult.Accepted(
                new ProxyIdentity(text(claims.email()), text(claims.commonName())));
    }

    private Optional<ProxyAssertionResult.Reason> refusal(AssertionClaims claims) {
        Instant now = clock.instant();
        long latest = now.plus(settings.clockSkew()).getEpochSecond();
        long earliest = now.minus(settings.clockSkew()).getEpochSecond();
        if (!settings.issuer().equals(claims.iss())) {
            return Optional.of(ProxyAssertionResult.Reason.ISSUER);
        }
        if (!hasAudience(claims.aud())) {
            return Optional.of(ProxyAssertionResult.Reason.AUDIENCE);
        }
        if (claims.exp() == null || claims.exp() <= earliest) {
            return Optional.of(ProxyAssertionResult.Reason.EXPIRED);
        }
        if ((claims.nbf() != null && claims.nbf() > latest) || (claims.iat() != null && claims.iat() > latest)) {
            return Optional.of(ProxyAssertionResult.Reason.NOT_YET_VALID);
        }
        return Optional.empty();
    }

    private boolean hasAudience(Object audience) {
        if (audience instanceof Collection<?> values) {
            return values.stream()
                    .anyMatch(value -> value instanceof String text && settings.audiences().contains(text));
        }
        return audience instanceof String text && settings.audiences().contains(text);
    }

    private static boolean signatureMatches(ParsedAssertion assertion, RSAPublicKey key) {
        try {
            Signature verifier = Signature.getInstance(JCA_ALGORITHM);
            verifier.initVerify(key);
            verifier.update(assertion.signedContent());
            return verifier.verify(assertion.signature());
        } catch (GeneralSecurityException unverifiable) {
            return false;
        }
    }

    private static Unreadable unreadable(ProxyAssertionResult.Reason reason, String keyId) {
        return new Unreadable(new ProxyAssertionResult.Rejected(reason, keyId));
    }

    private static Optional<String> text(String value) {
        return Optional.ofNullable(value).map(String::strip).filter(text -> !text.isEmpty());
    }

    private static byte[] decode(String part) {
        return Base64.getUrlDecoder().decode(part);
    }

    private static String decodeText(String part) {
        return new String(decode(part), StandardCharsets.UTF_8);
    }

    static String printable(String keyId) {
        if (keyId == null) {
            return "";
        }
        StringBuilder clean = new StringBuilder();
        keyId.chars().limit(MAX_KEY_ID_IN_LOG)
                .forEach(point -> clean.append(point > 0x20 && point < 0x7f ? (char) point : '?'));
        return clean.toString();
    }
}
