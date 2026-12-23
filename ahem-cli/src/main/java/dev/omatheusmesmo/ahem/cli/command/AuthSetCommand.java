package dev.omatheusmesmo.ahem.cli.command;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.StoredSettings;

@CommandDefinition(generateHelp = true, name = "set", description = "Store the server and API key in the configuration file")
public class AuthSetCommand extends DefaultAccountCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "API key, read from standard input when omitted")
    String key;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        String apiKey = key != null ? key : readKeyFromStandardInput();
        StoredSettings existing = session.store().read().orElse(StoredSettings.empty());
        session.store().write(existing.withServer(session.settings().server()).withApiKey(apiKey));
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("stored", true);
        fields.put("server", session.settings().server());
        fields.put("file", session.store().configFile().toString());
        session.output().print(fields);
    }

    private static String readKeyFromStandardInput() throws CliException {
        try {
            String line = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
            if (line == null || line.isBlank()) {
                throw CliException.usage("Pass the API key as an argument or on standard input");
            }
            return line.strip();
        } catch (IOException e) {
            throw CliException.usage("Cannot read the API key from standard input");
        }
    }
}
