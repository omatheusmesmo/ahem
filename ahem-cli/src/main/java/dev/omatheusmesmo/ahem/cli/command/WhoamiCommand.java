package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.MeResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "whoami", generateHelp = true, description = "Show the user the configured credential belongs to and what it may do")
public class WhoamiCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        MeResponse me = session.api().call(session.settings(), (api, authorization) -> api.me(authorization));
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", me.id().toString());
        fields.put("username", me.username());
        fields.put("displayName", me.displayName());
        fields.put("email", me.email());
        fields.put("instanceRole", me.instanceRole());
        fields.put("roleCeiling", me.roleCeiling());
        fields.put("roles", me.roles() == null ? null : me.roles().stream().sorted().toList());
        fields.put("server", session.settings().server());
        fields.put("profile", session.settings().profile());
        session.output().print(fields);
    }
}
