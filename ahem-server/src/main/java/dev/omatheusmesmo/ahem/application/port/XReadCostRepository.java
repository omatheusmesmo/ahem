package dev.omatheusmesmo.ahem.application.port;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface XReadCostRepository {

    void record(UUID accountId, UUID publicationId, int tweetCount, BigDecimal costUsd, Instant recordedAt);

    BigDecimal sumCostUsd(UUID ownerId, Instant from, Instant to);
}
