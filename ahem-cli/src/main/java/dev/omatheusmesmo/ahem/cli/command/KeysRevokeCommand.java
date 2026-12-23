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

@CommandDefinition(generateHelp = true, name = "revoke", description = "Revoke an API key")
public class KeysRevokeCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "API key id")
    String id;

    @Option(name = "totp", description = "Current authenticator code; asked for on a terminal when left out")
    String totp;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID keyId = KeysCommand.parseId(id);
        StepUp.send(totp, code -> {
            session.api().callVoid(session.settings(),
                    (api, authorization) -> api.revokeKey(authorization, code, keyId));
            return null;
        });
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("revoked", keyId.toString());
        fields.put("ok", true);
        session.output().print(fields);
    }
}
