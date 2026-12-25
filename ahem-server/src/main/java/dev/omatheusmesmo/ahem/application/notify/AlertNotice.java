package dev.omatheusmesmo.ahem.application.notify;

import java.util.Arrays;
import java.util.Optional;

/**
 * The wording and severity of each default security alert. The name of a constant is the name of the alert. An alert
 * without a constant, which the operator adds through {@code ahem.notify.alerts.actions}, has no entry here.
 */
public enum AlertNotice {
    LOGIN_LOCKED(Severity.DANGER, "Sign-in locked", "A sign-in was blocked after too many failures"),
    LOGIN_PROXY_MISMATCH(Severity.DANGER, "Proxy identity mismatch",
            "A sign-in was refused because the proxy identity did not match the account"),
    REPEATED_LOGIN_FAILURES(Severity.DANGER, "Repeated failed sign-ins",
            "Several sign-ins failed in a short time, the last one from {from}"),
    LOGIN_NEW_ADDRESS(Severity.ATTENTION, "New sign-in address",
            "A user signed in from {from}, an address not seen recently"),
    TOTP_ENROLLED(Severity.ATTENTION, "Second factor added", "A second factor was enrolled"),
    TOTP_REPLACED(Severity.ATTENTION, "Second factor replaced", "A second factor was replaced"),
    PASSKEY_REGISTERED(Severity.ATTENTION, "Passkey added", "A passkey was added"),
    PASSKEY_REMOVED(Severity.ATTENTION, "Passkey removed", "A passkey was removed"),
    PASSKEY_ONLY_ENABLED(Severity.ATTENTION, "Passkey only turned on", "Passkey only sign-in was turned on"),
    PASSKEY_ONLY_DISABLED(Severity.ATTENTION, "Passkey only turned off", "Passkey only sign-in was turned off"),
    RECOVERY_CODE_USED(Severity.ATTENTION, "Recovery code used", "A recovery code was used"),
    API_KEY_CREATED(Severity.ATTENTION, "API key created", "An API key was created"),
    API_KEY_REVOKED(Severity.ATTENTION, "API key revoked", "An API key was revoked"),
    OAUTH_APPROVER_GRANTED(Severity.ATTENTION, "Approver role granted", "An app was granted the approver role"),
    OAUTH_DEVICE_APPROVED(Severity.ATTENTION, "Device sign-in approved", "A sign-in from another device was approved"),
    ACCOUNT_DISCONNECTED(Severity.ATTENTION, "Account disconnected", "A social account was disconnected"),
    VAULT_ROTATED(Severity.ATTENTION, "Vault rotated", "The vault keys were rotated"),
    VAULT_MIGRATED(Severity.ATTENTION, "Vault migrated", "The vault was migrated to another key provider"),
    SIGN_OUT_EVERYWHERE(Severity.ATTENTION, "Signed out everywhere", "Every web session of a user was ended"),
    LOCKDOWN_ENTERED(Severity.DANGER, "Lock down started", "A lock down was started"),
    LOCKDOWN_LIFTED(Severity.GOOD, "Lock down lifted", "The lock down was lifted"),
    USER_ROLE_CHANGED(Severity.ATTENTION, "User role changed", "The role of a user was changed"),
    USER_DISABLED(Severity.ATTENTION, "User disabled", "A user was disabled"),
    USER_ENABLED(Severity.ATTENTION, "User enabled", "A user was enabled"),
    USER_DELETION_REQUESTED(Severity.DANGER, "User deletion requested", "The deletion of a user was requested"),
    USER_DELETED(Severity.DANGER, "User deleted", "A user was deleted"),
    INVITATION_CREATED(Severity.ATTENTION, "Invitation created", "A user invitation was created"),
    INVITATION_ACCEPTED(Severity.ATTENTION, "Invitation accepted", "A user invitation was accepted"),
    PASSWORD_CHANGED(Severity.ATTENTION, "Password changed", "A password was changed"),
    PUBLICATION_PUBLISH_NOW(Severity.ATTENTION, "Publish now requested", "Publish now was requested"),
    PUBLICATION_APPROVED_DUE(Severity.ATTENTION, "Publication approved and due",
            "A publication that is already due was approved"),
    KIT_IMPORTED(Severity.ATTENTION, "Content kit imported", "A content kit was imported"),
    ACCOUNT_CONNECTED(Severity.ATTENTION, "Account connected", "A social account was connected"),
    STEP_UP_NEW_ADDRESS(Severity.ATTENTION, "New confirmation address",
            "A user confirmed their identity from {from}, an address not seen recently"),
    STORAGE_LOW(Severity.ATTENTION, "Storage running low", "The media storage is running low");

    private static final String FROM = "{from}";
    private static final String ANY_ACCOUNT = "A social account";

    private final Severity severity;
    private final String title;
    private final String sentence;

    AlertNotice(Severity severity, String title, String sentence) {
        this.severity = severity;
        this.title = title;
        this.sentence = sentence;
    }

    public static Optional<AlertNotice> of(String alert) {
        return Arrays.stream(values()).filter(notice -> notice.name().equals(alert)).findFirst();
    }

    public Severity severity() {
        return severity;
    }

    public String title() {
        return title;
    }

    /**
     * The sentence of an event of the server itself, which has no address to name.
     */
    public String sentence() {
        return sentence;
    }

    /**
     * The sentence with the address in it: where the sentence names a place for it, otherwise at its end.
     */
    public String sentenceFrom(String address) {
        return sentence.contains(FROM) ? sentence.replace(FROM, address) : sentence + " from " + address;
    }

    /**
     * The sentence of an account alert that says which kind of account it is, such as "An Instagram account". The
     * words are written by Ahem: a handle never goes in here.
     */
    public String sentenceFrom(String address, String account) {
        return sentenceFrom(address).replace(ANY_ACCOUNT, account);
    }
}
