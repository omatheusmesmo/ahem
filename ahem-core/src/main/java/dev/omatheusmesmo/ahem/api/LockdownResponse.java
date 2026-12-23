package dev.omatheusmesmo.ahem.api;

import java.time.Instant;

/**
 * State of the lock down switch.
 *
 * @param enteredAt when the current or last lock down started, {@code null} if there was never one
 * @param liftedAt when the last lock down ended, {@code null} if none ever ended
 */
public record LockdownResponse(boolean active, Instant enteredAt, String enteredBy, Instant liftedAt) {
}
