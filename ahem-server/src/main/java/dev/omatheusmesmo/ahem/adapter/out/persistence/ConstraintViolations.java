package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.Optional;
import java.util.stream.Stream;

import org.hibernate.exception.ConstraintViolationException;

/**
 * A flush can throw the Hibernate violation itself or wrap it in a JPA exception.
 */
final class ConstraintViolations {

    private ConstraintViolations() {
    }

    static Optional<ConstraintViolationException> in(Throwable failure) {
        return Stream.iterate(failure, cause -> cause != null, Throwable::getCause)
                .filter(ConstraintViolationException.class::isInstance)
                .map(ConstraintViolationException.class::cast)
                .findFirst();
    }
}
