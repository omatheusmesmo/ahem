package dev.omatheusmesmo.ahem.application.content;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Roles;

/**
 * Computes the list of allowed next actions for a publication given its current status and the
 * caller's roles.
 */
public final class AllowedActions {

    private AllowedActions() {
    }

    public static List<String> forCaller(PublicationStatus status, Set<String> roles) {
        boolean isEditor = roles.contains(Roles.EDITOR);
        boolean isApprover = roles.contains(Roles.APPROVER);
        List<String> actions = new ArrayList<>();
        switch (status) {
            case DRAFT -> {
                if (isEditor) {
                    actions.add("edit");
                    actions.add("schedule");
                }
                if (isApprover) {
                    actions.add("publish_now");
                }
                if (isEditor) {
                    actions.add("cancel");
                }
            }
            case SCHEDULED -> {
                if (isEditor) {
                    actions.add("edit");
                    actions.add("schedule");
                }
                if (isApprover) {
                    actions.add("approve");
                    actions.add("publish_now");
                }
                if (isEditor) {
                    actions.add("cancel");
                }
            }
            case APPROVED -> {
                if (isEditor) {
                    actions.add("unapprove");
                }
                if (isApprover) {
                    actions.add("publish_now");
                }
                if (isEditor) {
                    actions.add("cancel");
                }
            }
            case FAILED -> {
                if (isApprover) {
                    actions.add("retry");
                }
            }
            case PUBLISHING, PUBLISHED, NEEDS_ATTENTION, CANCELLED -> {
            }
        }
        return List.copyOf(actions);
    }
}
