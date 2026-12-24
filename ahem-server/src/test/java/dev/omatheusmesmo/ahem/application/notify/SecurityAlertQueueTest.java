package dev.omatheusmesmo.ahem.application.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.AuditEventRepository;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.port.TenantSession;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AuditEvent;

class SecurityAlertQueueTest {

    @Test
    void fullQueueDropsTheAlertWithoutBlockingAndTheNextAlertsCountIt() throws InterruptedException {
        NotifyConfig config = mock(NotifyConfig.class);
        NotifyConfig.Alerts alerts = mock(NotifyConfig.Alerts.class);
        when(config.alerts()).thenReturn(alerts);
        when(alerts.enabled()).thenReturn(true);
        when(alerts.actions()).thenReturn(Set.of("API_KEY_CREATED"));
        when(alerts.queueCapacity()).thenReturn(1);
        when(alerts.failedSignInThreshold()).thenReturn(5);
        when(alerts.failedSignInWindow()).thenReturn(Duration.ofMinutes(15));
        when(alerts.newAddressLookback()).thenReturn(Duration.ofDays(30));
        CountDownLatch delivering = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        BlockingQueue<SecurityAlertPayload> sent = new LinkedBlockingQueue<>();
        SignedWebhook webhook = mock(SignedWebhook.class);
        when(webhook.isConfigured()).thenReturn(true);
        doAnswer(invocation -> {
            delivering.countDown();
            release.await(10, TimeUnit.SECONDS);
            sent.add(invocation.getArgument(1));
            return null;
        }).when(webhook).send(eq(SecurityAlertNotifier.EVENT_NAME), any());
        SecurityAlertNotifier notifier = new SecurityAlertNotifier(config, webhook,
                new ChatCards(mock(OAuthConfig.class)), mock(AuditEventRepository.class),
                mock(AppUserRepository.class), mock(PublicationRepository.class), mock(PostRepository.class),
                mock(SocialAccountRepository.class), Clock.systemUTC(), new OwnerScope(mock(TenantSession.class)));

        try {
            AuditEvent inFlight = event();
            notifier.onAuditCommitted(inFlight);
            assertTrue(delivering.await(10, TimeUnit.SECONDS));
            AuditEvent queued = event();
            notifier.onAuditCommitted(queued);
            notifier.onAuditCommitted(event());
            release.countDown();

            assertEquals(inFlight.id().toString(), sent.poll(10, TimeUnit.SECONDS).eventId());
            SecurityAlertPayload second = sent.poll(10, TimeUnit.SECONDS);
            assertEquals(queued.id().toString(), second.eventId());
            assertEquals(1, second.droppedAlerts());
        } finally {
            release.countDown();
            notifier.close();
        }
    }

    private static AuditEvent event() {
        return new AuditEvent(UUID.randomUUID(), Instant.now(), "admin", "web", "API_KEY_CREATED", "key", "SUCCESS",
                "203.0.113.7");
    }
}
