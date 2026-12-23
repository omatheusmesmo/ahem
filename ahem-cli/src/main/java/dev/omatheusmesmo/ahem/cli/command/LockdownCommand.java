package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.LockdownRequest;
import dev.omatheusmesmo.ahem.api.LockdownResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "lockdown", description = "Pause publishing and revoke sessions and OAuth grants")
public class LockdownCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "revoke-keys", hasValue = false, description = "Also revoke every API key except this one, which cannot be undone")
    boolean revokeKeys;

    @Option(name = "status", hasValue = false, description = "Only show whether a lock down is active")
    boolean status;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        LockdownResponse state = status
                ? session.api().call(session.settings(), (api, authorization) -> api.lockdown(authorization))
                : session.api().call(session.settings(), (api, authorization) -> api.enterLockdown(authorization,
                        new LockdownRequest(revokeKeys)));
        session.output().print(fields(state));
    }

    private static Map<String, Object> fields(LockdownResponse state) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("active", state.active());
        fields.put("enteredAt", state.enteredAt() == null ? null : state.enteredAt().toString());
        fields.put("enteredBy", state.enteredBy());
        fields.put("liftedAt", state.liftedAt() == null ? null : state.liftedAt().toString());
        return fields;
    }
}
