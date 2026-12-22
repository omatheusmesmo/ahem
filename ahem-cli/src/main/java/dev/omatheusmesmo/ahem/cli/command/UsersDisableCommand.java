package dev.omatheusmesmo.ahem.cli.command;

import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.UserResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "disable", generateHelp = true, description = "Disable a user: their sessions, keys and grants stop working")
public class UsersDisableCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "User id, as shown by admin users list")
    String id;

    @Option(name = "totp", description = "Current authenticator code; asked for on a terminal when left out")
    String totp;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID userId = KeysCommand.parseId(id);
        UserResponse user = StepUp.send(totp, code -> session.api().call(session.settings(),
                (api, authorization) -> api.disableUser(authorization, code, userId)));
        session.output().print(UsersListCommand.fields(user));
    }
}
