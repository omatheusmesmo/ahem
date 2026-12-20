package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;

@RegisterRestClient(configKey = "linkedin-api")
@RegisterProvider(OutboundRequestLoggingFilter.class)
@Path("/v2")
public interface LinkedInUserInfoApiClient {

    @GET
    @Path("/userinfo")
    @Produces(MediaType.APPLICATION_JSON)
    UserInfoResponse userinfo(@HeaderParam("Authorization") String authorization);

    @JqMapped
    record UserInfoResponse(String sub, String name, @JqName("given_name") String givenName) {
    }
}
