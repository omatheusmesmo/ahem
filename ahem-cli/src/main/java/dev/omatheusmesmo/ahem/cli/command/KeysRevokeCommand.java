package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "revoke", description = "Revoke an API key")
public class KeysRevokeCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "API key id")
    String id;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID keyId = KeysCommand.parseId(id);
        session.api().callVoid(session.settings(), (api, authorization) -> api.revokeKey(authorization, keyId));
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("revoked", keyId.toString());
        fields.put("ok", true);
        session.output().print(fields);
    }
}
