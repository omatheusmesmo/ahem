package dev.omatheusmesmo.ahem.adapter.in.problem;

import java.util.Arrays;
import java.util.Optional;

/**
 * The fixed wording of a web UI error page. The text never comes from the request. A page is chosen by the
 * problem type, then by the status. The entries with a code are the ones {@code /ui/error?code=} accepts.
 */
public enum ErrorPageText {

    CSRF("csrf", 403, "Form out of date",
            "The form did not carry the token of your current session, so nothing was changed.",
            "Go back, reload the page and send the form again."),
    NOT_FOUND("not-found", 404, "Page not found",
            "There is nothing at this address that your account can see.",
            "Check the address, or start again from the dashboard."),
    INVALID_INPUT("invalid-input", 400, "Invalid request",
            "Ahem could not use what was sent.",
            "Go back, check the values and try again."),
    CONFLICT("conflict", 409, "Changed by someone else",
            "What you were working on changed after you opened it, so nothing was saved.",
            "Reload the page to see the current version, then try again."),
    STEP_UP_REQUIRED("step-up-required", 403, "Confirm your identity",
            "This action needs a fresh code from your authenticator app.",
            "Confirm your second factor, then repeat the action."),
    FORBIDDEN(null, 403, "Request refused",
            "Your role does not allow this.",
            "Ask the instance administrator if you need it."),
    REFUSED(null, 409, "Action not possible",
            "Ahem refused this action, so nothing was changed.",
            "Go back, reload the page and check what is still possible."),
    TOO_LARGE(null, 413, "Request too large",
            "What you sent is larger than this server accepts.",
            "Send a smaller file or less text."),
    TOO_MANY(null, 429, "Too many requests",
            "Ahem received more requests than it allows.",
            "Wait a moment, then try again."),
    UNAVAILABLE(null, 503, "Temporarily unavailable",
            "A service that this action needs did not answer.",
            "Wait a moment and try again. If it keeps failing, search the server log for the errorId."),
    UNEXPECTED(null, 500, "Something went wrong",
            "Ahem failed unexpectedly.",
            "Try again. If it keeps failing, search the server log for the errorId to find the cause.");

    private static final int CLIENT_ERROR = 400;
    private static final int SERVER_ERROR = 500;

    private final String code;
    private final int status;
    private final String title;
    private final String happened;
    private final String next;

    ErrorPageText(String code, int status, String title, String happened, String next) {
        this.code = code;
        this.status = status;
        this.title = title;
        this.happened = happened;
        this.next = next;
    }

    public static Optional<ErrorPageText> byCode(String code) {
        return Arrays.stream(values()).filter(text -> text.code != null && text.code.equals(code)).findFirst();
    }

    static ErrorPageText of(String type, int status) {
        if (ProblemType.CSRF_TOKEN_INVALID.uri().toString().equals(type)) {
            return CSRF;
        }
        if (ProblemType.CONCURRENT_UPDATE.uri().toString().equals(type)) {
            return CONFLICT;
        }
        if (ProblemType.STEP_UP_REQUIRED.uri().toString().equals(type)) {
            return STEP_UP_REQUIRED;
        }
        return switch (status) {
            case 403 -> ProblemType.SECOND_FACTOR_REQUIRED.uri().toString().equals(type) ? REFUSED : FORBIDDEN;
            case 404 -> NOT_FOUND;
            case 409 -> REFUSED;
            case 413 -> TOO_LARGE;
            case 429 -> TOO_MANY;
            case 503 -> UNAVAILABLE;
            default -> fallback(status);
        };
    }

    private static ErrorPageText fallback(int status) {
        return status >= CLIENT_ERROR && status < SERVER_ERROR ? INVALID_INPUT : UNEXPECTED;
    }

    public int status() {
        return status;
    }

    public String title() {
        return title;
    }

    public String happened() {
        return happened;
    }

    public String next() {
        return next;
    }
}
