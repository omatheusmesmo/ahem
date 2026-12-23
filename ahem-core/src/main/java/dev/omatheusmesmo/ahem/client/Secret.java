package dev.omatheusmesmo.ahem.client;

/**
 * A credential that must never be printed. It has no accessor a serializer can find and its
 * {@code toString()} is a mask; only {@link #reveal()} gives the value.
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
