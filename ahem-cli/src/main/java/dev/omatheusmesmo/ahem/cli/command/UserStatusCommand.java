package dev.omatheusmesmo.ahem.cli.command;

import java.util.UUID;

import org.aesh.command.option.Argument;

import dev.omatheusmesmo.ahem.api.UserResponse;
import dev.omatheusmesmo.ahem.cli.AhemApi;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

abstract class UserStatusCommand extends SteppedUpCommand {

    @Argument(description = "User id, as shown by admin users list")
    String id;

    protected abstract UserResponse change(AhemApi api, String authorization, String code, UUID userId);

    @Override
    protected void run(Session session) throws CliException {
        UUID userId = KeysCommand.parseId(id);
        UserResponse user = StepUp.send(totp, code -> session.api().call(session.settings(),
                (api, authorization) -> change(api, authorization, code, userId)));
        session.output().print(UsersListCommand.fields(user));
    }
}
