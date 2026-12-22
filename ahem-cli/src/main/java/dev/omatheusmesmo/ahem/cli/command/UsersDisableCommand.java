package dev.omatheusmesmo.ahem.cli.command;

import java.util.UUID;

import org.aesh.command.CommandDefinition;

import dev.omatheusmesmo.ahem.api.UserResponse;
import dev.omatheusmesmo.ahem.cli.AhemApi;

@CommandDefinition(name = "disable", generateHelp = true, description = "Disable a user: their sessions, keys and grants stop working")
public class UsersDisableCommand extends UserStatusCommand {

    @Override
    protected UserResponse change(AhemApi api, String authorization, String code, UUID userId) {
        return api.disableUser(authorization, code, userId);
    }
}
