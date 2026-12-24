package dev.omatheusmesmo.ahem.application.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import io.smallrye.config.WithDefault;

class NoticeCatalogueTest {

    @Test
    void everyDefaultAlertHasAnEntryAndNoEntryIsLeftOver() throws NoSuchMethodException {
        WithDefault defaults = NotifyConfig.Alerts.class.getMethod("actions").getAnnotation(WithDefault.class);
        Set<String> alerts = Set.of(defaults.value().split(","));

        assertEquals(alerts, Arrays.stream(AlertNotice.values()).map(Enum::name).collect(Collectors.toSet()));
    }

    @Test
    void everyNotifiedStatusHasAnEntry() {
        Arrays.stream(PublicationStatus.values())
                .filter(WebhookNotifier::shouldNotify)
                .forEach(status -> assertTrue(PublicationNotice.of(status).sentence("LinkedIn").contains("LinkedIn")));
    }
}
