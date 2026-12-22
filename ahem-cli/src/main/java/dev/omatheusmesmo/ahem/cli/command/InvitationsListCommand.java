package dev.omatheusmesmo.ahem.cli.command;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.InvitationResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "list", generateHelp = true, description = "List invitations and their state")
public class InvitationsListCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "page", description = "Page number", defaultValue = "0")
    int page;

    @Option(name = "size", description = "Page size", defaultValue = "20")
    int size;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        List<InvitationResponse> invitations = session.api().call(session.settings(),
                (api, authorization) -> api.invitations(authorization, page, size));
        session.output().printList(invitations.stream().map(InvitationsListCommand::fields).toList());
    }

    private static Map<String, Object> fields(InvitationResponse invitation) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", invitation.id().toString());
        fields.put("email", invitation.email());
        fields.put("role", invitation.role());
        fields.put("state", invitation.state());
        fields.put("createdAt", instant(invitation.createdAt()));
        fields.put("expiresAt", instant(invitation.expiresAt()));
        fields.put("acceptedAt", instant(invitation.acceptedAt()));
        fields.put("revokedAt", instant(invitation.revokedAt()));
        return fields;
    }

    private static String instant(Instant value) {
        return value == null ? null : value.toString();
    }
}
