package dev.omatheusmesmo.ahem.application.security.oauth;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The code a person types on the verification page, as RFC 8628 section 6.1 suggests: eight letters of a twenty
 * letter alphabet without vowels, shown in two groups of four and compared without case or separators.
 */
public final class UserCode {

    private static final String ALPHABET = "BCDFGHJKLMNPQRSTVWXZ";
    private static final int LENGTH = 8;
    private static final int GROUP = 4;
    private static final int MAX_INPUT_LENGTH = 64;
    private static final Pattern SEPARATORS = Pattern.compile("[\\s\\p{Pd}_.]");
    private static final Pattern CODE = Pattern.compile("[" + ALPHABET + "]{" + LENGTH + "}");

    private UserCode() {
    }

    static String generate(SecureRandom random) {
        StringBuilder code = new StringBuilder(LENGTH);
        for (int index = 0; index < LENGTH; index++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    /** The bare eight letters of what a person typed, or empty when it cannot be a code. */
    public static Optional<String> normalize(String entered) {
        if (entered == null || entered.length() > MAX_INPUT_LENGTH) {
            return Optional.empty();
        }
        String bare = SEPARATORS.matcher(entered).replaceAll("").toUpperCase(Locale.ROOT);
        return CODE.matcher(bare).matches() ? Optional.of(bare) : Optional.empty();
    }

    public static String format(String code) {
        return code.substring(0, GROUP) + "-" + code.substring(GROUP);
    }
}
