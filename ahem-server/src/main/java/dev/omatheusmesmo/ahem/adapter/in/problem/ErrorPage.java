package dev.omatheusmesmo.ahem.adapter.in.problem;

import java.util.EnumSet;
import java.util.Set;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * What a web UI error page shows. The detail of a problem appears only for the types whose messages Ahem
 * writes itself, so that nothing of an unexpected exception or of another owner's record reaches a page.
 */
@RegisterForReflection
public record ErrorPage(int status, String title, String happened, String detail, String next, String errorId,
        String linkHref, String linkText) {

    private static final Set<ProblemType> AUTHORED = EnumSet.of(ProblemType.CALENDAR_RULE_VIOLATED,
            ProblemType.DUPLICATE_RESOURCE, ProblemType.ILLEGAL_STATUS_TRANSITION, ProblemType.LAST_INSTANCE_ADMIN,
            ProblemType.LOCKDOWN_ACTIVE, ProblemType.MEDIA_IN_USE, ProblemType.NETWORK_NOT_CONFIGURED,
            ProblemType.RULE_VIOLATED, ProblemType.SECOND_FACTOR_REQUIRED);

    public static ErrorPage of(String type, int status, String detail, String errorId, String reload) {
        ErrorPageText text = ErrorPageText.of(type, status);
        boolean authored = AUTHORED.stream().anyMatch(known -> known.uri().toString().equals(type));
        String href = "/ui/dashboard";
        String label = "Go to the dashboard";
        if (reload != null) {
            href = reload;
            label = "Reload the page";
        } else if (text == ErrorPageText.STEP_UP_REQUIRED) {
            href = "/ui/security/step-up";
            label = "Confirm your second factor";
        }
        return new ErrorPage(status, text.title(), text.happened(), authored ? detail : null, text.next(), errorId,
                href, label);
    }
}
