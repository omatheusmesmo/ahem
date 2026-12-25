package dev.omatheusmesmo.ahem.application.retention;

/**
 * One kind of row the cleanup removes. The constants are declared in the order they run: tokens go
 * before their grants, and grants before their clients, so that one run can remove a whole family.
 */
public enum RetentionRule {

    AUDIT_EVENTS("audit_event"),
    AUTHORIZATION_CODES("oauth_authorization_code expired"),
    DEVICE_AUTHORIZATIONS("oauth_device_authorization expired"),
    TOKENS("oauth_token expired"),
    PENDING_AUTHORIZATIONS("oauth_pending expired"),
    REVOKED_GRANT_TOKENS("oauth_token of revoked grants"),
    REVOKED_GRANTS("oauth_grant revoked"),
    LAPSED_GRANTS("oauth_grant lapsed"),
    UNUSED_CLIENTS("oauth_client without grant"),
    INVITATIONS("user_invitation expired"),
    WEB_SESSIONS("web_session expired or revoked"),
    PASSKEY_CEREMONIES("passkey_ceremony expired");

    private final String label;

    RetentionRule(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
