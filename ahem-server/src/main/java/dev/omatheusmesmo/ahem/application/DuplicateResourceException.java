package dev.omatheusmesmo.ahem.application;

/**
 * Thrown when creating a resource whose natural key (such as series slug or post ordinal) already
 * exists.
 */
public class DuplicateResourceException extends RuntimeException {

    public DuplicateResourceException(String message) {
        super(message);
    }
}
