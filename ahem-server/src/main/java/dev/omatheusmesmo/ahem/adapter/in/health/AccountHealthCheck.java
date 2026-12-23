package dev.omatheusmesmo.ahem.adapter.in.health;

import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealthStatus;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import io.smallrye.health.api.HealthGroup;

/**
 * Informational health group counting the accounts in {@code NEEDS_REAUTH}, {@code EXPIRED},
 * {@code EXPIRING_SOON} or {@code REFRESH_FAILING}. The path is anonymous, so it names no account. Always reports
 * {@code UP} so it never fails readiness or container probes.
 */
@HealthGroup("accounts")
@ApplicationScoped
public class AccountHealthCheck implements HealthCheck {

    static final String NAME = "Connected accounts";
    private static final int PAGE_SIZE = 50;
    private static final int MAX_PAGES = 20;

    private final AccountService accountService;

    public AccountHealthCheck(AccountService accountService) {
        this.accountService = accountService;
    }

    @Override
    public HealthCheckResponse call() {
        int needsReauth = 0;
        int expired = 0;
        int expiringSoon = 0;
        int refreshFailing = 0;

        for (int page = 0; page < MAX_PAGES; page++) {
            List<AccountHealth> batch = accountService.healthAcrossOwners(new PageRequest(page, PAGE_SIZE));
            if (batch.isEmpty()) {
                break;
            }
            for (AccountHealth health : batch) {
                AccountHealthStatus status = health.healthStatus();
                if (status == AccountHealthStatus.HEALTHY) {
                    continue;
                }
                switch (status) {
                    case NEEDS_REAUTH -> needsReauth++;
                    case EXPIRED -> expired++;
                    case EXPIRING_SOON -> expiringSoon++;
                    case REFRESH_FAILING -> refreshFailing++;
                    case HEALTHY -> {
                    }
                }
            }
            if (batch.size() < PAGE_SIZE) {
                break;
            }
        }

        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME)
                .withData("needsReauthCount", needsReauth)
                .withData("expiredCount", expired)
                .withData("expiringSoonCount", expiringSoon)
                .withData("refreshFailingCount", refreshFailing)
                .up();
        return response.build();
    }
}
