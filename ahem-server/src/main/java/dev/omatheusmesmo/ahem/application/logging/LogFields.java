package dev.omatheusmesmo.ahem.application.logging;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;
import org.jboss.logging.MDC;

/**
 * Context fields of a log event. The message of an event is constant and every value is a field, so events can be
 * searched by field and a value can never forge a line. Fields without a value are left out.
 * <p>
 * The fields of {@link #run}, {@link #call} and {@link #log} are removed afterwards and the previous values come back,
 * so nothing sticks to a thread that is used again.
 */
public final class LogFields {

    private final Map<String, String> values = new LinkedHashMap<>();

    private LogFields() {
    }

    public static LogFields none() {
        return new LogFields();
    }

    public static LogFields of(String name, Object value) {
        return none().and(name, value);
    }

    public static LogFields event(String event) {
        return of(LogField.EVENT, event);
    }

    /**
     * A copy of the fields that are set now, for work that goes on in another thread.
     */
    public static LogFields current() {
        LogFields copy = none();
        MDC.getMap().forEach(copy::and);
        return copy;
    }

    /**
     * The fields of one run of a scheduled job.
     */
    public static LogFields job(String job) {
        return of(LogField.JOB, job).and(LogField.RUN_ID, UUID.randomUUID());
    }

    public LogFields and(String name, Object value) {
        if (value != null) {
            values.put(name, LogText.redact(LogText.printable(value.toString())));
        }
        return this;
    }

    public LogFields and(LogFields others) {
        values.putAll(others.values);
        return this;
    }

    public void log(Logger logger, Level level, String message) {
        log(logger, level, message, null);
    }

    public void log(Logger logger, Level level, String message, Throwable cause) {
        if (logger.isEnabled(level)) {
            run(() -> logger.log(level, message, cause));
        }
    }

    public void run(Runnable work) {
        call(() -> {
            work.run();
            return null;
        });
    }

    public <T> T call(Supplier<T> work) {
        Map<String, Object> previous = new LinkedHashMap<>();
        values.forEach((name, value) -> {
            previous.put(name, MDC.get(name));
            MDC.put(name, value);
        });
        try {
            return work.get();
        } finally {
            previous.forEach(LogFields::restore);
        }
    }

    /**
     * Leaves the fields in the current logging context. Only for a context that ends with the work itself, which is
     * the case of an HTTP request: Quarkus keeps its fields in the request's own Vert.x context.
     */
    public void bind() {
        values.forEach(MDC::put);
    }

    /**
     * The value a field has in the current logging context, if it is set.
     */
    public static Optional<String> currentValue(String name) {
        return Optional.ofNullable(MDC.get(name)).map(Object::toString);
    }

    private static void restore(String name, Object value) {
        if (value == null) {
            MDC.remove(name);
        } else {
            MDC.put(name, value);
        }
    }
}
