package dev.omatheusmesmo.ahem.application;

/**
 * Thrown when a requested entity or referenced asset does not exist.
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
