package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import com.fasterxml.jackson.annotation.JsonProperty;

@RegisterRestClient(configKey = "linkedin-api")
@Path("/v2")
public interface LinkedInUserInfoApiClient {

    @GET
    @Path("/userinfo")
    @Produces(MediaType.APPLICATION_JSON)
    UserInfoResponse userinfo(@HeaderParam("Authorization") String authorization);

    record UserInfoResponse(String sub, String name, @JsonProperty("given_name") String givenName) {
    }
}
