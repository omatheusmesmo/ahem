package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;

/** Instagram API with Instagram Login: {@code graph.instagram.com} and an Instagram User access token. */
@RegisterRestClient(configKey = "instagram-graph")
@RegisterProvider(OutboundRequestLoggingFilter.class)
public interface InstagramLoginGraphClient extends InstagramGraphApiClient {
}
