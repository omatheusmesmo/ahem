package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "revoke", description = "Sign a web session out")
public class SessionsRevokeCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Session id, as shown by sessions list")
    String id;

    @Option(name = "totp", description = "Current authenticator code, when the key owner has one enrolled")
    String totp;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID sessionId = KeysCommand.parseId(id);
        session.api().callVoid(session.settings(),
                (api, authorization) -> api.revokeSession(authorization, totp, sessionId));
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("revoked", sessionId.toString());
        fields.put("ok", true);
        session.output().print(fields);
    }
}
