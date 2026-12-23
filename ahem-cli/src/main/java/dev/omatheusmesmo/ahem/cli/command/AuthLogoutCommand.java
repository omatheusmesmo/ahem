package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Connections;
import dev.omatheusmesmo.ahem.cli.OAuthClient;
import dev.omatheusmesmo.ahem.cli.OAuthClient.OAuthServerMetadata;
import dev.omatheusmesmo.ahem.cli.ServerConnection;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.StoredSettings;
import io.quarkus.arc.Arc;

@CommandDefinition(generateHelp = true, name = "logout", description = "Revoke the stored OAuth session and remove local OAuth tokens")
public class AuthLogoutCommand extends DefaultAccountCommand {

    @Mixin
    GlobalOptions options;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        StoredSettings existing = session.store().read().orElse(StoredSettings.empty());
        String token = existing.refreshToken() != null && !existing.refreshToken().isBlank()
                ? existing.refreshToken()
                : existing.accessToken();
        boolean revoked = false;
        if (token != null && !token.isBlank()) {
            OAuthClient oauth = Arc.container().instance(OAuthClient.class).get();
            try {
                ServerConnection connection = Arc.container().instance(Connections.class).get()
                        .open(session.settings());
                OAuthServerMetadata metadata = oauth.discover(connection);
                revoked = oauth.revoke(connection, metadata.revocationEndpoint(), existing.clientId(), token);
            } catch (CliException unreachable) {
                revoked = false;
            }
        }
        session.store().write(existing.clearOAuth());
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("loggedOut", true);
        fields.put("revoked", revoked);
        fields.put("file", session.store().configFile().toString());
        session.output().print(fields);
    }
}
