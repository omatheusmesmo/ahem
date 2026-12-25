package dev.omatheusmesmo.ahem.application.notify;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.notify")
public interface NotifyConfig {

    Optional<String> webhookUrl();

    Optional<String> webhookSecret();

    @WithDefault("PT5S")
    Duration webhookTimeout();

    Alerts alerts();

    interface Alerts {

        @WithDefault("true")
        boolean enabled();

        @WithDefault("LOGIN_LOCKED,LOGIN_PROXY_MISMATCH,REPEATED_LOGIN_FAILURES,LOGIN_NEW_ADDRESS,TOTP_ENROLLED,"
                + "TOTP_REPLACED,PASSKEY_REGISTERED,PASSKEY_REMOVED,PASSKEY_ONLY_ENABLED,PASSKEY_ONLY_DISABLED,"
                + "RECOVERY_CODE_USED,API_KEY_CREATED,API_KEY_REVOKED,OAUTH_APPROVER_GRANTED,OAUTH_DEVICE_APPROVED,"
                + "ACCOUNT_DISCONNECTED,"
                + "VAULT_ROTATED,VAULT_MIGRATED,SIGN_OUT_EVERYWHERE,LOCKDOWN_ENTERED,LOCKDOWN_LIFTED,"
                + "USER_ROLE_CHANGED,USER_DISABLED,USER_ENABLED,USER_DELETION_REQUESTED,USER_DELETED,INVITATION_CREATED,INVITATION_ACCEPTED,PASSWORD_CHANGED,"
                + "PUBLICATION_PUBLISH_NOW,PUBLICATION_APPROVED_DUE,KIT_IMPORTED,ACCOUNT_CONNECTED,STEP_UP_NEW_ADDRESS,STORAGE_LOW")
        Set<String> actions();

        @WithDefault("100")
        int queueCapacity();

        @WithDefault("5")
        int failedSignInThreshold();

        @WithDefault("PT15M")
        Duration failedSignInWindow();

        @WithDefault("P30D")
        Duration newAddressLookback();
    }
}
