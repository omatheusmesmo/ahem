package dev.omatheusmesmo.ahem.adapter.out.network;

import java.util.stream.Stream;

import dev.omatheusmesmo.ahem.application.logging.LogText;
import io.hyperfoil.tools.jjq.value.JqValue;

/**
 * Takes the error message and code out of the answer of a network. Nothing else of the answer is kept: the body can
 * repeat what was sent, hold data of other people or be a whole HTML page.
 */
public final class NetworkErrorText {

    private static final int MAX_MESSAGE = 500;
    private static final int MAX_CODE = 80;

    private NetworkErrorText() {
    }

    /**
     * The first of the fields that holds a text or a number, or {@code null}. Objects and arrays are skipped.
     */
    public static String first(JqValue... fields) {
        return Stream.of(fields)
                .filter(field -> field.isString() || field.isNumber())
                .map(JqValue::asText)
                .filter(text -> !text.isBlank())
                .findFirst()
                .orElse(null);
    }

    /**
     * The message with its code, the code alone when the network gave no message, or {@code null} when it gave
     * neither.
     */
    public static String describe(String api, String message, String code) {
        String cut = code == null ? null : LogText.truncate(code, MAX_CODE);
        if (message == null) {
            return cut == null ? null : api + " error code " + cut;
        }
        String text = LogText.truncate(message, MAX_MESSAGE);
        return cut == null ? text : text + " (code " + cut + ")";
    }
}
