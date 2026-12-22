package dev.omatheusmesmo.ahem.password;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/**
 * Argon2id v1.3 (RFC 9106) hashes in the PHC string format, computed with BouncyCastle's low-level generator
 * (no JCA provider registration, pure Java, native-image friendly). The defaults produce 256-bit hashes with
 * 128-bit salts. This class holds no secret between calls; callers own and wipe the {@code char[]} they pass.
 * <p>
 * Own code because Quarkus has no Argon2 support. Requested upstream in
 * <a href="https://github.com/quarkusio/quarkus/issues/59567">quarkusio/quarkus#59567</a>.
 */
public final class Argon2idPhc {

    public static final int DEFAULT_MEMORY_KB = 19_456;
    public static final int DEFAULT_ITERATIONS = 2;
    public static final int DEFAULT_PARALLELISM = 1;
    public static final int MIN_SALT_BYTES = 16;
    public static final int MAX_SALT_BYTES = 64;
    public static final int MIN_HASH_BYTES = 32;
    public static final int MAX_HASH_BYTES = 64;
    public static final int MIN_ITERATIONS = 1;
    public static final int MAX_ITERATIONS = 10;
    public static final int MIN_PARALLELISM = 1;
    public static final int MAX_PARALLELISM = 4;
    public static final int MAX_MEMORY_KB = 131_072;

    private static final Pattern PHC_ARGON2ID = Pattern.compile(
            "^\\$argon2id\\$v=19\\$m=(\\d+),t=(\\d+),p=(\\d+)\\$([A-Za-z0-9+/]+)\\$([A-Za-z0-9+/]+)$");

    private final SecureRandom random;

    public Argon2idPhc(SecureRandom random) {
        this.random = random;
    }

    public String hash(char[] password) {
        return hash(password, DEFAULT_MEMORY_KB, DEFAULT_ITERATIONS, DEFAULT_PARALLELISM);
    }

    public String hash(char[] password, int memoryKb, int iterations, int parallelism) {
        if (password == null) {
            throw new IllegalArgumentException("password must not be null");
        }
        validateCost(memoryKb, iterations, parallelism);
        byte[] salt = new byte[MIN_SALT_BYTES];
        byte[] derived = null;
        try {
            random.nextBytes(salt);
            derived = derive(password, salt, memoryKb, iterations, parallelism, MIN_HASH_BYTES);
            Base64.Encoder encoder = Base64.getEncoder().withoutPadding();
            return "$argon2id$v=19$m=" + memoryKb + ",t=" + iterations + ",p=" + parallelism
                    + "$" + encoder.encodeToString(salt)
                    + "$" + encoder.encodeToString(derived);
        } finally {
            Arrays.fill(salt, (byte) 0);
            if (derived != null) {
                Arrays.fill(derived, (byte) 0);
            }
        }
    }

    public boolean isValid(String encoded) {
        Optional<Parsed> parsed = parse(encoded);
        parsed.ifPresent(Parsed::clear);
        return parsed.isPresent();
    }

    public Optional<Parsed> parse(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = PHC_ARGON2ID.matcher(encoded);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        int memoryKb;
        int iterations;
        int parallelism;
        try {
            memoryKb = Integer.parseInt(matcher.group(1));
            iterations = Integer.parseInt(matcher.group(2));
            parallelism = Integer.parseInt(matcher.group(3));
        } catch (NumberFormatException invalid) {
            return Optional.empty();
        }
        if (!isValidCost(memoryKb, iterations, parallelism)) {
            return Optional.empty();
        }
        byte[] salt;
        byte[] hash;
        try {
            Base64.Decoder decoder = Base64.getDecoder();
            salt = decoder.decode(matcher.group(4));
            hash = decoder.decode(matcher.group(5));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
        if (salt.length < MIN_SALT_BYTES || salt.length > MAX_SALT_BYTES
                || hash.length < MIN_HASH_BYTES || hash.length > MAX_HASH_BYTES) {
            Arrays.fill(salt, (byte) 0);
            Arrays.fill(hash, (byte) 0);
            return Optional.empty();
        }
        return Optional.of(new Parsed(memoryKb, iterations, parallelism, salt, hash));
    }

    public byte[] derive(char[] password, Parsed parsed) {
        return derive(password, parsed.salt(), parsed.memoryKb(), parsed.iterations(), parsed.parallelism(),
                parsed.hash().length);
    }

    /**
     * A decoded PHC hash. The salt and the hash are the caller's to wipe with {@link #clear()}. Two instances are
     * equal when their contents are, compared without stopping at the first different byte, and {@link #toString()}
     * never prints the salt or the hash.
     */
    public record Parsed(int memoryKb, int iterations, int parallelism, byte[] salt, byte[] hash) {

        public void clear() {
            Arrays.fill(salt, (byte) 0);
            Arrays.fill(hash, (byte) 0);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Parsed that
                    && memoryKb == that.memoryKb
                    && iterations == that.iterations
                    && parallelism == that.parallelism
                    && MessageDigest.isEqual(salt, that.salt)
                    && MessageDigest.isEqual(hash, that.hash);
        }

        @Override
        public int hashCode() {
            return Objects.hash(memoryKb, iterations, parallelism, Arrays.hashCode(salt), Arrays.hashCode(hash));
        }

        @Override
        public String toString() {
            return "Parsed[memoryKb=" + memoryKb + ", iterations=" + iterations + ", parallelism=" + parallelism
                    + ", salt=***, hash=***]";
        }
    }

    private static byte[] derive(char[] password, byte[] salt, int memoryKb, int iterations, int parallelism,
            int hashLength) {
        byte[] passwordBytes = toUtf8Bytes(password);
        Argon2Parameters params = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(memoryKb)
                .withIterations(iterations)
                .withParallelism(parallelism)
                .withSalt(salt)
                .build();
        byte[] out = new byte[hashLength];
        try {
            Argon2BytesGenerator generator = new Argon2BytesGenerator();
            generator.init(params);
            generator.generateBytes(passwordBytes, out);
            return out;
        } finally {
            params.clear();
            Arrays.fill(passwordBytes, (byte) 0);
        }
    }

    private static byte[] toUtf8Bytes(char[] password) {
        ByteBuffer encoded = null;
        try {
            encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(password));
            byte[] bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            return bytes;
        } catch (CharacterCodingException invalid) {
            throw new IllegalArgumentException("Password contains invalid Unicode characters", invalid);
        } finally {
            if (encoded != null && encoded.hasArray()) {
                Arrays.fill(encoded.array(), (byte) 0);
            }
        }
    }

    private static void validateCost(int memoryKb, int iterations, int parallelism) {
        if (!isValidCost(memoryKb, iterations, parallelism)) {
            throw new IllegalArgumentException("Invalid Argon2id cost parameters");
        }
    }

    private static boolean isValidCost(int memoryKb, int iterations, int parallelism) {
        return parallelism >= MIN_PARALLELISM && parallelism <= MAX_PARALLELISM
                && iterations >= MIN_ITERATIONS && iterations <= MAX_ITERATIONS
                && memoryKb >= 8 * parallelism && memoryKb <= MAX_MEMORY_KB;
    }
}
