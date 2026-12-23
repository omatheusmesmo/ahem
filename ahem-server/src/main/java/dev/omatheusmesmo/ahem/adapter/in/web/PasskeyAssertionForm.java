package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Arrays;
import java.util.Optional;

import jakarta.ws.rs.FormParam;

import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;

/**
 * The passkey fields of the forms that take a second factor. The {@code passkey} field says which of the two steps
 * of a ceremony a submission is, and a form without it carries a code.
 */
public class PasskeyAssertionForm {

    static final String ERROR = "passkey";
    private static final int SHORT = 1024;
    private static final int LONG = 16 * 1024;

    @FormParam("passkey")
    String step;
    @FormParam("id")
    String id;
    @FormParam("rawId")
    String rawId;
    @FormParam("type")
    String type;
    @FormParam("clientDataJSON")
    String clientDataJson;
    @FormParam("authenticatorData")
    String authenticatorData;
    @FormParam("signature")
    String signature;
    @FormParam("userHandle")
    String userHandle;

    boolean isStart() {
        return "start".equals(step);
    }

    boolean isAnswer() {
        return "answer".equals(step);
    }

    /**
     * Empty when a field is missing or too long. Checked here and not by constraints, which would answer before the
     * CSRF check and would tell such an answer apart from a wrong one.
     */
    Optional<PasskeyAssertionAnswer> answer() {
        boolean complete = isWithin(SHORT, id, rawId, type, signature)
                && isWithin(LONG, clientDataJson, authenticatorData)
                && (userHandle == null || userHandle.length() <= SHORT);
        return complete
                ? Optional.of(new PasskeyAssertionAnswer(id, rawId, type, clientDataJson, authenticatorData,
                        signature, userHandle == null || userHandle.isEmpty() ? null : userHandle))
                : Optional.empty();
    }

    private static boolean isWithin(int length, String... values) {
        return Arrays.stream(values).allMatch(value -> value != null && !value.isBlank() && value.length() <= length);
    }
}
