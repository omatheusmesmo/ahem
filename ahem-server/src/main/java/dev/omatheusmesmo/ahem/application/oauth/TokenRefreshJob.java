package dev.omatheusmesmo.ahem.application.oauth;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.logging.LogFields;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;

@ApplicationScoped
public class TokenRefreshJob {

    private final TokenRefreshService refreshService;

    public TokenRefreshJob(TokenRefreshService refreshService) {
        this.refreshService = refreshService;
    }

    @Scheduled(every = "{ahem.oauth.refresh-every}", concurrentExecution = ConcurrentExecution.SKIP, skipExecutionIf = Scheduled.ApplicationNotRunning.class)
    void run() {
        LogFields.job("token-refresh").run(refreshService::refreshExpiringTokens);
    }
}
