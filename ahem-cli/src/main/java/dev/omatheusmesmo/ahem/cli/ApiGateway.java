package dev.omatheusmesmo.ahem.cli;

import java.net.URI;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;

import dev.omatheusmesmo.ahem.api.ProblemResponse;
import io.quarkus.arc.Unremovable;
import io.quarkus.rest.client.reactive.QuarkusRestClientBuilder;

@ApplicationScoped
@Unremovable
public class ApiGateway {

    public <T> T call(Settings settings, BiFunction<AhemApi, String, T> request) throws CliException {
        AhemApi api = QuarkusRestClientBuilder.newBuilder().baseUri(URI.create(settings.server())).build(AhemApi.class);
        String authorization = settings.apiKey() == null ? null : "Bearer " + settings.apiKey();
        try {
            return request.apply(api, authorization);
        } catch (WebApplicationException e) {
            throw fromResponse(e);
        } catch (ProcessingException e) {
            throw new CliException(CliException.UNREACHABLE, 0, "Server unreachable", settings.server());
        } finally {
            close(api);
        }
    }

    public void callVoid(Settings settings, BiConsumer<AhemApi, String> request) throws CliException {
        call(settings, (api, authorization) -> {
            request.accept(api, authorization);
            return null;
        });
    }

    private static CliException fromResponse(WebApplicationException e) {
        int status = e.getResponse().getStatus();
        int exitCode = status == 401 || status == 403 ? CliException.AUTHENTICATION : CliException.FAILURE;
        ProblemResponse problem = readProblem(e);
        if (problem == null) {
            return new CliException(exitCode, status, e.getResponse().getStatusInfo().getReasonPhrase(), null);
        }
        return new CliException(exitCode, status, problem.title(), problem.detail());
    }

    private static ProblemResponse readProblem(WebApplicationException e) {
        try {
            return e.getResponse().readEntity(ProblemResponse.class);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void close(AhemApi api) {
        if (api instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ignored) {
                return;
            }
        }
    }
}
