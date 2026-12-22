package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.InvitationCreateRequest;
import dev.omatheusmesmo.ahem.api.InvitationCreatedResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "create", generateHelp = true, description = "Invite a person; the link is shown only once")
public class InvitationsCreateCommand extends AhemCommand {

    private static final Set<String> ROLES = Set.of("reader", "editor", "approver");

    @Mixin
    GlobalOptions options;

    @Option(name = "email", description = "Email address of the invited person", required = true)
    String email;

    @Option(name = "role", description = "Role ceiling of the new account: reader, editor or approver", required = true)
    String role;

    @Option(name = "totp", description = "Current authenticator code; asked for on a terminal when left out")
    String totp;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        if (!ROLES.contains(role)) {
            throw CliException.usage("--role must be reader, editor or approver");
        }
        InvitationCreatedResponse created = StepUp.send(totp, code -> session.api().call(session.settings(),
                (api, authorization) -> api.createInvitation(authorization, code,
                        new InvitationCreateRequest(email, role))));
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", created.id().toString());
        fields.put("email", created.email());
        fields.put("role", created.role());
        fields.put("createdAt", created.createdAt() == null ? null : created.createdAt().toString());
        fields.put("expiresAt", created.expiresAt() == null ? null : created.expiresAt().toString());
        fields.put("link", created.link());
        session.output().print(fields);
    }
}
