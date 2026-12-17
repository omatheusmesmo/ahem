package io.github.omatheusmesmo.ahem.domain;

/**
 * A business rule was broken. Adapters translate it to their own error shape.
 */
public class DomainException extends RuntimeException {

    public DomainException(String message) {
        super(message);
    }
}
