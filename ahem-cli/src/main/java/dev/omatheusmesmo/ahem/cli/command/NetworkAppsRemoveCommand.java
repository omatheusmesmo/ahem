package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "remove", generateHelp = true, description = "Remove your developer app for a network")
public class NetworkAppsRemoveCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Network: x, linkedin, instagram or youtube", completer = NetworkCompleter.class)
    String network;

    @Option(name = "totp", description = "Current authenticator code; asked for on a terminal when left out")
    String totp;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        if (network == null || network.isBlank()) {
            throw CliException.usage("Pass the network");
        }
        StepUp.send(totp, code -> {
            session.api().callVoid(session.settings(),
                    (api, authorization) -> api.removeNetworkApp(authorization, code, network));
            return null;
        });
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("removed", network);
        fields.put("ok", true);
        session.output().print(fields);
    }
}
