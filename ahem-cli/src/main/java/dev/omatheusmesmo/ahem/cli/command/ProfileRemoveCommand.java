package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.ProfileStore;
import dev.omatheusmesmo.ahem.cli.Session;
import io.quarkus.arc.Arc;

@CommandDefinition(name = "remove", generateHelp = true, description = "Remove a profile; its API key file or variable is left alone")
public class ProfileRemoveCommand extends LocalCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Profile name")
    String name;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        ProfileStore.requireName(name);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("name", name);
        fields.put("removed", Arc.container().instance(ProfileStore.class).get().remove(name));
        session.output().print(fields);
    }
}
