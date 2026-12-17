package io.github.omatheusmesmo.ahem.application;

/**
 * A bounded slice of a list query. Pages start at 0.
 */
public record PageRequest(int page, int size) {

    public static final int MAX_SIZE = 100;

    public PageRequest {
        if (page < 0) {
            throw new IllegalArgumentException("page starts at 0, got " + page);
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_SIZE + ", got " + size);
        }
    }

    public static PageRequest first(int size) {
        return new PageRequest(0, size);
    }
}
