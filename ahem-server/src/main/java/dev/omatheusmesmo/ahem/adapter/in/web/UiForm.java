package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.HashMap;
import java.util.Map;

import jakarta.ws.rs.core.MultivaluedMap;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * A form that was refused: what the person typed, which field is wrong and why. Templates read the typed
 * values from here, so nothing is lost. Secrets and codes are never put into it.
 *
 * @param target the record the form belongs to, when a page repeats the same form for several records
 */
@RegisterForReflection
public record UiForm(String target, Map<String, String> values, String field, String message) {

    public static final UiForm NONE = new UiForm("", Map.of(), null, null);

    static UiForm of(Object target, Map<String, String> values, String field, String message) {
        return new UiForm(String.valueOf(target), values, field, message);
    }

    /**
     * The first value of every submitted field except the CSRF token.
     */
    static Map<String, String> typed(MultivaluedMap<String, String> form) {
        Map<String, String> values = new HashMap<>();
        form.forEach((name, submitted) -> {
            if (!UiCsrf.FORM_FIELD.equals(name) && !submitted.isEmpty() && submitted.getFirst() != null) {
                values.put(name, submitted.getFirst().replace("\r\n", "\n"));
            }
        });
        return values;
    }

    /**
     * Pairs of field name and value, leaving out the fields that were not submitted.
     */
    static Map<String, String> pairs(String... namesAndValues) {
        Map<String, String> values = new HashMap<>();
        for (int index = 0; index + 1 < namesAndValues.length; index += 2) {
            if (namesAndValues[index + 1] != null) {
                values.put(namesAndValues[index], namesAndValues[index + 1]);
            }
        }
        return values;
    }

    public boolean failed() {
        return message != null;
    }

    public boolean unplaced() {
        return failed() && field == null;
    }

    public UiForm row(Object wanted) {
        return target.equals(String.valueOf(wanted)) ? this : NONE;
    }

    public String value(String name, Object fallback) {
        String submitted = values.get(name);
        if (submitted != null) {
            return submitted;
        }
        return fallback == null ? "" : fallback.toString();
    }

    public boolean checked(String name, boolean fallback) {
        return failed() ? values.containsKey(name) : fallback;
    }

    public boolean invalid(String name) {
        return name.equals(field);
    }

    public String key(String name, int position) {
        return name + "-" + position;
    }

    public String key(String name, int position, int part) {
        return name + "-" + position + "-" + part;
    }

    public String attributes(String name) {
        return invalid(name) ? "aria-invalid=\"true\" aria-describedby=\"field-error\" autofocus" : "";
    }
}
