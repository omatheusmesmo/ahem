package dev.omatheusmesmo.ahem.application.port;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;

import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;

public interface MetricsPort {

    Network network();

    Set<PublicationFormat> formats();

    CollectResult collect(Publication publication);

    sealed interface CollectResult permits CollectResult.Collected, CollectResult.Unavailable, CollectResult.Retryable {

        record Collected(MetricValues values) implements CollectResult {
            public Collected {
                Objects.requireNonNull(values, "values");
            }
        }

        record Unavailable(String reason) implements CollectResult {
            public Unavailable {
                Objects.requireNonNull(reason, "reason");
            }
        }

        record Retryable(String reason, Duration retryAfter) implements CollectResult {
            public Retryable {
                Objects.requireNonNull(reason, "reason");
            }

            public Retryable(String reason) {
                this(reason, null);
            }
        }
    }
}
