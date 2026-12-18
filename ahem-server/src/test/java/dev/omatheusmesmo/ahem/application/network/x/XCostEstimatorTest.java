package dev.omatheusmesmo.ahem.application.network.x;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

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
}
