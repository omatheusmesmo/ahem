package dev.omatheusmesmo.ahem.mcp;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.client.ClientResponseContext;
import jakarta.ws.rs.client.ClientResponseFilter;

import org.jboss.logging.Logger;
import org.jboss.logging.MDC;

/**
 * Writes one line per answer of the server, with the id the server logged the request under. That id is the only
 * link between a tool call and the server log while tracing is off: the server ignores an id sent by a client.
 */
@ApplicationScoped
public class McpServerCallLogFilter implements ClientRequestFilter, ClientResponseFilter {

    static final String CATEGORY = "ahem.outbound";

    private static final Logger LOG = Logger.getLogger(CATEGORY);
    private static final String STARTED = McpServerCallLogFilter.class.getName() + ".started";
    private static final String REQUEST_ID_HEADER = "X-Request-Id";
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Override
    public void filter(ClientRequestContext request) {
        request.setProperty(STARTED, System.nanoTime());
    }

    @Override
    public void filter(ClientRequestContext request, ClientResponseContext response) {
        Map<String, String> fields = fieldsOf(request, response);
        fields.forEach(MDC::put);
        try {
            LOG.log(response.getStatus() >= 400 ? Logger.Level.WARN : Logger.Level.INFO, "outbound call completed");
        } finally {
            fields.keySet().forEach(MDC::remove);
        }
    }

    private static Map<String, String> fieldsOf(ClientRequestContext request, ClientResponseContext response) {
        Map<String, String> fields = new HashMap<>();
        fields.put("event", "outbound.completed");
        fields.put("method", request.getMethod());
        fields.put("path", request.getUri().getRawPath());
        fields.put("status", String.valueOf(response.getStatus()));
        if (request.getProperty(STARTED) instanceof Long started) {
            fields.put("durationMs", String.valueOf(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)));
        }
        String requestId = response.getHeaders() == null ? null : response.getHeaderString(REQUEST_ID_HEADER);
        if (requestId != null && REQUEST_ID.matcher(requestId).matches()) {
            fields.put("requestId", requestId);
        }
        return fields;
    }
}
