package dev.omatheusmesmo.ahem.domain;

/**
 * A value that must never be printed, such as an OAuth token. It is a class with a private field and
 * no accessor on purpose: a log statement, a string concatenation or a JSON serializer that receives
 * it by accident shows the mask or nothing. Only {@link #reveal()} gives the value.
 */
public final class Secret {

    public static final String MASK = "****";

    private final String value;

    private Secret(String value) {
        this.value = value;
    }

    public static Secret of(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("A secret cannot be empty");
        }
        return new Secret(value);
    }

    public String reveal() {
        return value;
    }

    @Override
    public String toString() {
        return MASK;
    }
}
