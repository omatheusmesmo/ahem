package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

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
        AtomicBoolean revoked = new AtomicBoolean();
        session.store().update(stored -> {
            revoked.set(revoke(session, stored));
            return stored.clearOAuth();
        });
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("loggedOut", true);
        fields.put("revoked", revoked.get());
        fields.put("file", session.store().configFile().toString());
        session.output().print(fields);
    }

    private static boolean revoke(Session session, StoredSettings stored) {
        String token = stored.refreshToken() != null && !stored.refreshToken().isBlank()
                ? stored.refreshToken()
                : stored.accessToken();
        if (token == null || token.isBlank()) {
            return false;
        }
        OAuthClient oauth = Arc.container().instance(OAuthClient.class).get();
        try {
            ServerConnection connection = Arc.container().instance(Connections.class).get().open(session.settings());
            OAuthServerMetadata metadata = oauth.discover(connection);
            return oauth.revoke(connection, metadata.revocationEndpoint(), stored.clientId(), token);
        } catch (CliException unreachable) {
            return false;
        }
    }
}
