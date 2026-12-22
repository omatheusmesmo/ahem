package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;

import dev.omatheusmesmo.ahem.application.retention.RetentionRule;

public interface RetentionRepository {

    /**
     * Deletes at most {@code limit} rows that {@code rule} no longer keeps. {@code cutoff} is the
     * instant before which a row is old enough to go, and {@code now} protects rows that are still in
     * use. Returns how many rows were deleted.
     */
    int delete(RetentionRule rule, Instant cutoff, Instant now, int limit);
}
