package dev.omatheusmesmo.ahem.tracing;

import java.net.URI;
import java.util.HashSet;
import java.util.Set;

import jakarta.inject.Singleton;

import org.eclipse.microprofile.config.Config;

import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdkBuilder;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import io.quarkus.opentelemetry.runtime.AutoConfiguredOpenTelemetrySdkBuilderCustomizer;

/**
 * Puts {@link RedactingSpanExporter} in front of every span exporter. The hosts that a client span may name are those
 * of the configured rest clients: an address that only arrives at run time (a webhook, a signed upload) can be a
 * secret in itself.
 */
@Singleton
public class SpanRedaction implements AutoConfiguredOpenTelemetrySdkBuilderCustomizer {

    private static final String REST_CLIENT_PREFIX = "quarkus.rest-client.";
    private static final String URL_SUFFIX = ".url";
    private static final String NOOP_EXPORTER = "NoopSpanExporter";

    private final Config config;

    public SpanRedaction(Config config) {
        this.config = config;
    }

    @Override
    public void customize(AutoConfiguredOpenTelemetrySdkBuilder builder) {
        builder.addSpanExporterCustomizer((exporter, properties) -> redacting(exporter));
    }

    private SpanExporter redacting(SpanExporter exporter) {
        if (NOOP_EXPORTER.equals(exporter.getClass().getSimpleName())) {
            return exporter;
        }
        return new RedactingSpanExporter(exporter, configuredHosts());
    }

    private Set<String> configuredHosts() {
        Set<String> hosts = new HashSet<>();
        for (String name : config.getPropertyNames()) {
            if (name.startsWith(REST_CLIENT_PREFIX) && name.endsWith(URL_SUFFIX)) {
                config.getOptionalValue(name, URI.class).map(URI::getHost).ifPresent(hosts::add);
            }
        }
        return Set.copyOf(hosts);
    }
}
