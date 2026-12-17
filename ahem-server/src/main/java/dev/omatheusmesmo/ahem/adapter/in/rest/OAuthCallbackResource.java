package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@Path("/oauth/callback")
public class OAuthCallbackResource {

    private final OAuthService oauthService;

    public OAuthCallbackResource(OAuthService oauthService) {
        this.oauthService = oauthService;
    }

    @GET
    @Path("/{network}")
    @Produces(MediaType.TEXT_HTML)
    public String callback(
            @PathParam("network") String rawNetwork,
            @QueryParam("code") String code,
            @QueryParam("state") String state,
            @QueryParam("error") String error,
            @QueryParam("error_description") String errorDescription) {
        Network network = NetworkPathParser.parse(rawNetwork);
        SocialAccount account = oauthService.completeCallback(network, code, state, error, errorDescription);
        String networkLabel = escapeHtml(NetworkClientSettings.slug(account.network()));
        String handle = escapeHtml(account.handle());
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="utf-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <meta name="robots" content="noindex">
                  <title>Connected - Ahem</title>
                  <link rel="icon" href="/ui/assets/favicon.svg" type="image/svg+xml">
                  <link rel="stylesheet" href="/ui/assets/ahem.css">
                </head>
                <body>
                  <main class="card">
                    <h1 class="brand"><img src="/ui/assets/ahem-mark.svg" alt=""><span><span class="bell">\\a</span>hem</span></h1>
                    <p>Connected <strong>%s</strong> on <strong>%s</strong>.</p>
                    <p class="note">You can close this tab now.</p>
                  </main>
                </body>
                </html>
                """
                .formatted(handle, networkLabel);
    }

    private static String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
