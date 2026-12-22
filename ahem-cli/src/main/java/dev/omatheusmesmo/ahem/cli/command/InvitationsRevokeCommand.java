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

@CommandDefinition(name = "revoke", generateHelp = true, description = "Revoke a pending invitation")
public class InvitationsRevokeCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Invitation id, as shown by admin invitations list")
    String id;

    @Option(name = "totp", description = "Current authenticator code; asked for on a terminal when left out")
    String totp;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID invitationId = KeysCommand.parseId(id);
        StepUp.send(totp, code -> {
            session.api().callVoid(session.settings(),
                    (api, authorization) -> api.revokeInvitation(authorization, code, invitationId));
            return null;
        });
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("revoked", invitationId.toString());
        fields.put("ok", true);
        session.output().print(fields);
    }
}
