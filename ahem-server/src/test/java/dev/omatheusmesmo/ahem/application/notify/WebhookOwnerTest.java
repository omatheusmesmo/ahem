package dev.omatheusmesmo.ahem.application.notify;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStatusChanged;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;

class WebhookOwnerTest {

    private final SignedWebhook webhook = mock(SignedWebhook.class);
    private final PublicationRepository publications = mock(PublicationRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final WebhookNotifier notifier = new WebhookNotifier(webhook, publications, users);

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

    private PublicationStatusChanged publishedBy(boolean instanceAdmin) {
        UUID publicationId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Publication publication = mock(Publication.class);
        AppUser owner = mock(AppUser.class);
        when(webhook.isConfigured()).thenReturn(true);
        when(publication.ownerId()).thenReturn(ownerId);
        when(publication.network()).thenReturn(Network.X);
        when(owner.isInstanceAdmin()).thenReturn(instanceAdmin);
        when(publications.findByIdAcrossOwners(publicationId)).thenReturn(Optional.of(publication));
        when(users.findById(ownerId)).thenReturn(Optional.of(owner));
        return new PublicationStatusChanged(publicationId, PublicationStatus.PUBLISHING, PublicationStatus.PUBLISHED,
                Instant.now());
    }
}
