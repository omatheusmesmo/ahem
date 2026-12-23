package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "auth", description = "Sign in with OAuth 2.1, store an API key, verify or remove credentials", groupCommands = {
        AuthLoginCommand.class, AuthLogoutCommand.class, AuthSetCommand.class, AuthCheckCommand.class,
        AuthClearCommand.class })
public class AuthCommand extends GroupCommand {
}
