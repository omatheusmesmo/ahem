package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.ProfileStore;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.StoredProfile;
import io.quarkus.arc.Arc;

@CommandDefinition(name = "list", generateHelp = true, description = "List the profiles; no key is read or printed")
public class ProfileListCommand extends LocalCommand {

    @Mixin
    GlobalOptions options;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        session.output().printList(Arc.container().instance(ProfileStore.class).get().list().stream()
                .map(ProfileListCommand::fields)
                .toList());
    }

    static Map<String, Object> fields(StoredProfile profile) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("name", profile.name());
        fields.put("server", profile.server());
        fields.put("apiKeyEnv", profile.apiKeyEnv());
        fields.put("apiKeyFile", profile.apiKeyFile());
        return fields;
    }
}
