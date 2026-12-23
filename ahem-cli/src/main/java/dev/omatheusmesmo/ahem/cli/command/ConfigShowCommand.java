package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.StoredProxy;
import dev.omatheusmesmo.ahem.cli.StoredProxy.StoredHeader;
import dev.omatheusmesmo.ahem.cli.StoredSettings;

@CommandDefinition(generateHelp = true, name = "show", description = "Show settings from the global CLI configuration file without revealing secrets")
public class ConfigShowCommand extends LocalCommand {

    @Mixin
    GlobalOptions options;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        session.store().requireReadable();
        StoredSettings stored = session.store().read().orElse(StoredSettings.empty());
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("file", session.store().configFile().toString());
        fields.put("server", stored.server());
        fields.put("output", stored.output());
        fields.put("pretty", stored.pretty());
        fields.put("noColor", stored.noColor());
        fields.put("defaultSeries", stored.defaultSeries());
        fields.put("apiKeySet", stored.apiKey() != null && !stored.apiKey().isBlank());
        StoredProxy proxy = stored.proxy();
        if (proxy != null && proxy.headers() != null) {
            fields.put("proxyHeaders", proxy.headers().stream()
                    .filter(Objects::nonNull)
                    .map(StoredHeader::name)
                    .toList());
        }
        if (proxy != null && proxy.tokenCommand() != null) {
            fields.put("proxyTokenHeader", proxy.tokenCommand().header());
        }
        session.output().print(fields);
    }
}
