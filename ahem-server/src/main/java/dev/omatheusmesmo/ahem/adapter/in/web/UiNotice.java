package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Arrays;
import java.util.Locale;

import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * The success messages of the web UI. A redirect carries only the code and any counts, so that no text a page
 * shows comes from the address.
 */
enum UiNotice {

    OAUTH_GRANT_REVOKED("OAuth grant revoked."),
    API_KEY_REVOKED("API key revoked."),
    API_KEY_LOCKDOWN("Lock down is on: no API key is created until it is lifted."),
    API_KEY_INVALID("Give the key a name, a role you hold and, if you want it to expire, a number of days from 1"
            + " to 9999."),
    ACCOUNT_DISCONNECTED("Account disconnected."),
    ACCOUNT_CONNECTED("Account connected."),
    ACCOUNT_LIMIT("Nothing was connected. All the accounts you may connect are in use. Disconnect one, or ask the"
            + " administrator for a higher limit."),
    CONNECT_BLOCKED("Nothing was sent to the network. Fix what the panel of that network lists, then connect"
            + " again."),
    NO_DEVELOPER_APP("There is no developer app to connect with. Add your own below, or ask the administrator"
            + " to enable this network."),
    TOKEN_CONNECTED("Account connected with the token."),
    TOKEN_MALFORMED("Nothing was connected. Paste the token alone, without spaces or anything around it."),
    TOKEN_REFUSED("Nothing was connected. The network did not accept the token, or could not be reached. Generate a"
            + " new token and paste it again."),
    TOKEN_PERSONAL("Nothing was connected. This account is personal: switch it to a professional account (Creator or"
            + " Business), then generate a new token."),
    APP_SAVED("Developer app saved."),
    ENTER_AGAIN("Your identity is confirmed, and nothing was saved yet. Enter the values again: Ahem does not keep"
            + " a secret while it checks you."),
    APP_REMOVED("Developer app removed."),
    APP_INCOMPLETE("Give both the client id and the client secret."),
    APP_MALFORMED("Nothing was saved. A client id, client secret or configuration id has no spaces or special"
            + " characters inside: copy each one again from the developer portal."),
    APP_IN_USE_ON_SAVE("Disconnect the accounts that use this app before changing its client id."),
    APP_IN_USE_ON_DELETE("Disconnect the accounts that use this app before removing it."),
    INVITATION_REVOKED("Invitation revoked."),
    USER_DISABLED("User disabled. Their sessions, API keys and OAuth grants are revoked. Publications they approved"
            + " stay approved: review the approved ones, using the audit log entries PUBLICATION_APPROVED and"
            + " PUBLICATION_BULK_APPROVED of this user."),
    USER_ENABLED("User enabled."),
    LIMITS_SAVED("Limits saved."),
    ROLE_SAVED("Role saved."),
    X_BUDGET_SAVED("X budget saved."),
    WEBHOOK_SAVED("Webhook saved."),
    WEBHOOK_REMOVED("Webhook removed."),
    DELETION_STARTED("Deletion started. The user disappears from this list when everything is removed."),
    DELETION_UNCONFIRMED("Tick the box to confirm that everything of this user is deleted."),
    SESSION_SIGNED_OUT("The session was signed out."),
    PASSKEY_ADDED("Passkey added. Other sessions were signed out."),
    PASSKEY_REMOVED("Passkey removed. Other sessions were signed out. Delete it from the authenticator too."),
    PASSKEY_NOT_ADDED("Nothing was added. The answer of the authenticator was not accepted, or it took too long, or"
            + " the passkey is already registered. Start again."),
    PASSKEY_NOT_STARTED("Passkeys cannot be added now: they are not set up on this server, you have as many as"
            + " allowed, or an earlier attempt is still open. In the last case, start again."),
    PASSKEY_NEEDS_TOTP("Enrol an authenticator app before you add a passkey."),
    PASSKEY_ONLY_ON("Passkey only is on. Codes from your authenticator app are no longer accepted. Other sessions"
            + " were signed out."),
    PASSKEY_ONLY_OFF("Passkey only is off. Codes from your authenticator app are accepted again. Other sessions were"
            + " signed out."),
    PASSKEY_ONLY_REFUSED("Passkey only was not turned on. It needs a passkey that works on this address and at least"
            + " one unused recovery code."),
    PASSKEY_LAST_KEPT("Nothing was removed. This is your last passkey that works on this address: turn passkey only"
            + " off first, or add another passkey."),
    METRICS_COLLECTED("Metrics collected."),
    METRICS_SAVED("Manual metrics saved."),
    LINKEDIN_METRICS_SAVED("LinkedIn metrics saved and task closed."),
    TASK_DONE("Task marked as done."),
    TASK_DISMISSED("Task dismissed."),
    PUBLICATION_UPDATED("Publication updated."),
    SCHEDULE_UPDATED("Schedule updated."),
    APPROVED("Publication approved."),
    SCHEDULED_AND_APPROVED("Publication scheduled and approved."),
    UNAPPROVED("Approval withdrawn."),
    CANCELLED("Publication cancelled."),
    RETRIED("Retry requested."),
    PUBLISH_REQUESTED("Publishing requested."),
    BULK_APPROVED("Approved %d publication(s)."),
    RESCHEDULED("Publication rescheduled."),
    COMPOSITION_SAVED("Composition saved."),
    IMPORT_FINISHED("Import finished: created %d, updated %d");

    private final String text;

    UiNotice(String text) {
        this.text = text;
    }

    String code() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    String message() {
        return text(code());
    }

    /** Names the account as it is stored, never as the address says it. */
    static String connected(SocialAccount account) {
        return String.format(Locale.ROOT, "Connected %s on %s.", account.handle(), UiText.human(account.network()));
    }

    static String text(String code) {
        return text(code, 0, 0);
    }

    static String text(String code, int first, int second) {
        return Arrays.stream(values())
                .filter(notice -> notice.code().equals(code))
                .findFirst()
                .map(notice -> String.format(Locale.ROOT, notice.text, first, second))
                .orElse(null);
    }
}
