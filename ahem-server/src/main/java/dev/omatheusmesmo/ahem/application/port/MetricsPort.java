package dev.omatheusmesmo.ahem.application.port;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;

import dev.omatheusmesmo.ahem.application.logging.LogText;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;

public interface MetricsPort {

    Network network();

    Set<PublicationFormat> formats();

    CollectResult collect(Publication publication);

    sealed interface CollectResult permits CollectResult.Collected, CollectResult.Unavailable, CollectResult.Retryable {

        record Collected(MetricValues values, String note) implements CollectResult {
            public Collected {
                Objects.requireNonNull(values, "values");
            }

            public Collected(MetricValues values) {
                this(values, null);
            }
        }

        record Unavailable(String reason) implements CollectResult {
            public Unavailable {
                reason = LogText.storedReason(Objects.requireNonNull(reason, "reason"));
            }
        }

        record Retryable(String reason, Duration retryAfter) implements CollectResult {
            public Retryable {
                reason = LogText.storedReason(Objects.requireNonNull(reason, "reason"));
            }

            public Retryable(String reason) {
                this(reason, null);
            }
        }
    }
}
