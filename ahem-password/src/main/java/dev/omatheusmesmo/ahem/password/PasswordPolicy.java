package dev.omatheusmesmo.ahem.password;

import java.util.Arrays;

/**
 * Length over composition (NIST SP 800-63B): a password must have at least {@code minLength} characters, at
 * most {@link #MAX_LENGTH}, and must not be the user name. Characters are Unicode code points. The messages name
 * the rule and the length found, never the password itself.
 */
public record PasswordPolicy(int minLength) {

    public static final int ABSOLUTE_MIN_LENGTH = 20;
    public static final int MAX_LENGTH = 128;

    public PasswordPolicy {
        if (minLength < ABSOLUTE_MIN_LENGTH || minLength > MAX_LENGTH) {
            throw new IllegalArgumentException("The minimum password length must be between "
                    + ABSOLUTE_MIN_LENGTH + " and " + MAX_LENGTH + " characters.");
        }
    }

    public static PasswordPolicy defaults() {
        return new PasswordPolicy(ABSOLUTE_MIN_LENGTH);
    }

    public void check(char[] password, String userName) {
        char[] secret = password == null ? new char[0] : password;
        int length = Character.codePointCount(secret, 0, secret.length);
        if (length < minLength) {
            throw new PasswordRejectedException("The password must have at least " + minLength
                    + " characters; it has " + length + ".");
        }
        if (length > MAX_LENGTH) {
            throw new PasswordRejectedException("The password must have at most " + MAX_LENGTH
                    + " characters; it has " + length + ".");
        }
        if (userName != null && Arrays.equals(secret, userName.toCharArray())) {
            throw new PasswordRejectedException("The password must not be the same as the user name.");
        }
    }
}
