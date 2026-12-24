package dev.omatheusmesmo.ahem.application.notify;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.TenantSession;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStatusChanged;
import dev.omatheusmesmo.ahem.application.settings.UserSettingsService;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;

class WebhookOwnerTest {

    private final SignedWebhook webhook = mock(SignedWebhook.class);
    private final PublicationRepository publications = mock(PublicationRepository.class);
    private final UserSettingsService settings = mock(UserSettingsService.class);
    private final WebhookNotifier notifier = new WebhookNotifier(webhook,
            new ChatCards(mock(OAuthConfig.class)), publications, settings,
            new OwnerScope(mock(TenantSession.class)));

    private UserSettingsService.Webhook own;

    @Test
    void eventsOfAnotherUserNeverReachTheOperatorWebhook() {
        notifier.onStatusChanged(publishedBy(false));

        verify(webhook, never()).send(anyString(), any());
    }

    @Test
    void eventsOfTheInstanceAdministratorAreDelivered() {
        notifier.onStatusChanged(publishedBy(true));

        verify(webhook).send(anyString(), any());
    }

    @Test
    void aUserWithAWebhookIsNotifiedThereAndNowhereElse() {
        own = new UserSettingsService.Webhook(URI.create("https://93.184.216.34/hook"), null);

        notifier.onStatusChanged(publishedBy(false));

        verify(webhook, timeout(5000)).send(eq(own.url()), isNull(), anyString(), any());
        verify(webhook, never()).send(anyString(), any());
    }

    private PublicationStatusChanged publishedBy(boolean instanceAdmin) {
        UUID publicationId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Publication publication = mock(Publication.class);
        when(webhook.isConfigured()).thenReturn(true);
        when(publication.ownerId()).thenReturn(ownerId);
        when(publication.network()).thenReturn(Network.X);
        when(publications.findByIdAcrossOwners(publicationId)).thenReturn(Optional.of(publication));
        when(settings.isOperator(ownerId)).thenReturn(instanceAdmin);
        when(settings.webhook(ownerId)).thenReturn(Optional.ofNullable(own));
        return new PublicationStatusChanged(publicationId, PublicationStatus.PUBLISHING, PublicationStatus.PUBLISHED,
                Instant.now());
    }
}
