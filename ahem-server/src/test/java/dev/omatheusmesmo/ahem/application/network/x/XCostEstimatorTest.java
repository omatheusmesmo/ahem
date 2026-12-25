package dev.omatheusmesmo.ahem.application.network.x;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class XCostEstimatorTest {

    @Inject
    XCostEstimator estimator;

    @Test
    void estimateThreadChargesUrlPostAtHigherRate() {
        BigDecimal total = estimator.estimateThread(List.of(
                new PublicationItem(UUID.randomUUID(), 0, null, "Video lead"),
                new PublicationItem(UUID.randomUUID(), 1, null, "Image reply"),
                new PublicationItem(UUID.randomUUID(), 2, null, "More at https://example.com")));
        assertEquals(new BigDecimal("0.230000"), total);
    }

    @Test
    void aPublicationStoredWithoutAPriceGetsOneAndAStoredPriceIsKept() {
        Instant now = Instant.parse("2027-01-04T12:00:00Z");
        Publication unpriced = draft(PublicationFormat.X_THREAD, "More at https://example.com", now);
        Publication stored = unpriced.withEstimatedCost(new BigDecimal("0.015000"), now);

        assertEquals(new BigDecimal("0.200000"), estimator.pricedWhenMissing(unpriced, now).estimatedCostUsd());
        assertEquals(new BigDecimal("0.015000"), estimator.pricedWhenMissing(stored, now).estimatedCostUsd());
        assertNull(estimator.pricedWhenMissing(draft(PublicationFormat.LINKEDIN_POST, "https://example.com", now), now)
                .estimatedCostUsd());
    }

    private static Publication draft(PublicationFormat format, String text, Instant now) {
        return Publication.draft(UUID.randomUUID(), UUID.randomUUID(), null, UUID.randomUUID(), format, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, text)), now);
    }
}
