package dev.omatheusmesmo.ahem.application.oauth;

import java.util.Locale;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;

/**
 * Writes one line for every change of an account connection, once it is committed.
 */
@ApplicationScoped
class AccountChangeLog {

    private static final Logger LOG = Logger.getLogger(AccountChangeLog.class);

    void onChange(@Observes(during = TransactionPhase.AFTER_SUCCESS) AccountChange change) {
        LogFields.event("account." + change.kind().name().toLowerCase(Locale.ROOT))
                .and(LogField.ACCOUNT_ID, change.accountId())
                .and(LogField.OWNER_ID, change.ownerId())
                .and(LogField.NETWORK, change.network())
                .log(LOG, change.kind() == AccountChange.Kind.NEEDS_REAUTH ? Level.WARN : Level.INFO,
                        "account connection changed");
    }
}
