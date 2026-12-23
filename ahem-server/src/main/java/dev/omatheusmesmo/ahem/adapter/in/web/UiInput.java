package dev.omatheusmesmo.ahem.adapter.in.web;

import java.time.DateTimeException;
import java.util.function.Supplier;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;

/**
 * Reads a value from an address or a hidden field. A value that cannot be read is a 400, not a server error.
 */
final class UiInput {

    private UiInput() {
    }

    static <T> T parse(Supplier<T> parser) {
        try {
            return parser.get();
        } catch (IllegalArgumentException | DateTimeException invalid) {
            throw ProblemType.INVALID_REQUEST.problem().build();
        }
    }
}
