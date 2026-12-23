package dev.omatheusmesmo.ahem.adapter.out.proxyassertion;

import java.net.URI;
import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.client.api.ClientRequestOptions;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkus.rest.client.reactive.Url;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterRestClient(configKey = "proxy-assertion-keys")
@RegisterProvider(OutboundRequestLoggingFilter.class)
public interface ProxyKeysRestClient {

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    KeySet keys(@Url URI location, ClientRequestOptions options);

    @JqMapped
    @RegisterForReflection
    record KeySet(List<Key> keys) {
    }

    @JqMapped
    @RegisterForReflection
    record Key(String kid, String kty, String alg, String use, @JqName("n") String modulus,
            @JqName("e") String exponent) {
    }
}
