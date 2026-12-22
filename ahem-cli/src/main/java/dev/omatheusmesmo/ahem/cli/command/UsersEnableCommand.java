package dev.omatheusmesmo.ahem.cli.command;

import java.util.UUID;

import org.aesh.command.CommandDefinition;

import dev.omatheusmesmo.ahem.api.UserResponse;
import dev.omatheusmesmo.ahem.cli.AhemApi;

@CommandDefinition(name = "enable", generateHelp = true, description = "Enable a disabled user again")
public class UsersEnableCommand extends UserStatusCommand {

    @Override
    protected UserResponse change(AhemApi api, String authorization, String code, UUID userId) {
        return api.enableUser(authorization, code, userId);
    }
}
