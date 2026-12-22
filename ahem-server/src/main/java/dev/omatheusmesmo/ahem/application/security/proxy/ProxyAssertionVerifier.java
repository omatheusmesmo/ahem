package dev.omatheusmesmo.ahem.application.security.proxy;

import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import org.jose4j.jwa.AlgorithmConstraints.ConstraintType;
import org.jose4j.jws.AlgorithmIdentifiers;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.MalformedClaimException;
import org.jose4j.jwt.NumericDate;
import org.jose4j.jwt.consumer.ErrorCodes;
import org.jose4j.jwt.consumer.InvalidJwtException;
import org.jose4j.jwt.consumer.JwtConsumer;
import org.jose4j.jwt.consumer.JwtConsumerBuilder;
import org.jose4j.lang.JoseException;

/**
 * Checks an assertion with jose4j, the JOSE library that SmallRye JWT is built on. Only RS256 is accepted: the
 * algorithm comes from here and never from the token. The key comes from {@link ProxySigningKeys}, so headers that
 * name or carry a key are never followed.
 * <p>
 * The messages of jose4j exceptions quote the whole assertion, so they are never logged or passed on: only the
 * reason is.
 */
@ApplicationScoped
public class ProxyAssertionVerifier {

    static final int MAX_LENGTH = 16 * 1024;
    private static final int MAX_KEY_ID_IN_LOG = 80;
    private static final String CRITICAL_HEADER = "crit";
    private static final String EMAIL_CLAIM = "email";
    private static final String COMMON_NAME_CLAIM = "common_name";

    private final ProxyAssertionSettings settings;
    private final Clock clock;

    public ProxyAssertionVerifier(ProxyAssertionSettings settings, Clock clock) {
        this.settings = settings;
        this.clock = clock;
    }

    sealed interface Parsing {
    }

    record Parsed(ParsedAssertion assertion) implements Parsing {
    }

    record Unreadable(ProxyAssertionResult.Rejected rejection) implements Parsing {
    }

    /**
     * Reads the header only, to learn which key is needed. Nothing is trusted before {@link #verify}.
     */
    Parsing parse(String token) {
        if (token.length() > MAX_LENGTH) {
            return unreadable(ProxyAssertionResult.Reason.MALFORMED, "");
        }
        try {
            JsonWebSignature signed = new JsonWebSignature();
            signed.setCompactSerialization(token);
            String keyId = signed.getKeyIdHeaderValue();
            if (!AlgorithmIdentifiers.RSA_USING_SHA256.equals(signed.getAlgorithmHeaderValue())) {
                return unreadable(ProxyAssertionResult.Reason.ALGORITHM, printable(keyId));
            }
            if (keyId == null || keyId.isBlank() || signed.getHeaders().getObjectHeaderValue(CRITICAL_HEADER) != null
                    || token.endsWith(".")) {
                return unreadable(ProxyAssertionResult.Reason.MALFORMED, printable(keyId));
            }
            return new Parsed(new ParsedAssertion(keyId, token));
        } catch (JoseException | RuntimeException undecodable) {
            return unreadable(ProxyAssertionResult.Reason.MALFORMED, "");
        }
    }

    ProxyAssertionResult verify(ParsedAssertion assertion, RSAPublicKey key) {
        String keyId = printable(assertion.keyId());
        try {
            JwtClaims claims = consumer(key).processToClaims(assertion.token());
            return new ProxyAssertionResult.Accepted(new ProxyIdentity(
                    text(claims.getStringClaimValue(EMAIL_CLAIM)),
                    text(claims.getStringClaimValue(COMMON_NAME_CLAIM))));
        } catch (InvalidJwtException refused) {
            return new ProxyAssertionResult.Rejected(reason(refused), keyId);
        } catch (MalformedClaimException unreadable) {
            return new ProxyAssertionResult.Rejected(ProxyAssertionResult.Reason.MALFORMED, keyId);
        }
    }

    private JwtConsumer consumer(RSAPublicKey key) {
        return new JwtConsumerBuilder()
                .setVerificationKey(key)
                .setJwsAlgorithmConstraints(ConstraintType.PERMIT, AlgorithmIdentifiers.RSA_USING_SHA256)
                .setExpectedIssuer(settings.issuer())
                .setExpectedAudience(settings.audiences().toArray(String[]::new))
                .setRequireExpirationTime()
                .setIssuedAtRestrictions(0, Integer.MAX_VALUE)
                .setAllowedClockSkewInSeconds(Math.toIntExact(settings.clockSkew().toSeconds()))
                .setEvaluationTime(NumericDate.fromSeconds(clock.instant().getEpochSecond()))
                .build();
    }

    /**
     * An assertion can fail several checks at once. The first match in this order is reported.
     */
    private static ProxyAssertionResult.Reason reason(InvalidJwtException refused) {
        if (refused.hasErrorCode(ErrorCodes.SIGNATURE_INVALID)) {
            return ProxyAssertionResult.Reason.SIGNATURE;
        }
        if (refused.hasErrorCode(ErrorCodes.ISSUER_INVALID) || refused.hasErrorCode(ErrorCodes.ISSUER_MISSING)) {
            return ProxyAssertionResult.Reason.ISSUER;
        }
        if (refused.hasErrorCode(ErrorCodes.AUDIENCE_INVALID) || refused.hasErrorCode(ErrorCodes.AUDIENCE_MISSING)) {
            return ProxyAssertionResult.Reason.AUDIENCE;
        }
        if (refused.hasErrorCode(ErrorCodes.EXPIRED) || refused.hasErrorCode(ErrorCodes.EXPIRATION_MISSING)) {
            return ProxyAssertionResult.Reason.EXPIRED;
        }
        if (refused.hasErrorCode(ErrorCodes.NOT_YET_VALID)
                || refused.hasErrorCode(ErrorCodes.ISSUED_AT_INVALID_FUTURE)) {
            return ProxyAssertionResult.Reason.NOT_YET_VALID;
        }
        return ProxyAssertionResult.Reason.MALFORMED;
    }

    private static Unreadable unreadable(ProxyAssertionResult.Reason reason, String keyId) {
        return new Unreadable(new ProxyAssertionResult.Rejected(reason, keyId));
    }

    private static Optional<String> text(String value) {
        return Optional.ofNullable(value).map(String::strip).filter(text -> !text.isEmpty());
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
