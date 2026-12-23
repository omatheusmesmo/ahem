package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;
import java.util.Locale;

import org.aesh.command.completer.CompleterInvocation;
import org.aesh.command.completer.OptionCompleter;

import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.cli.ApiGateway;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Settings;
import dev.omatheusmesmo.ahem.cli.SettingsResolver;
import io.quarkus.arc.Arc;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
public class SeriesSlugCompleter implements OptionCompleter<CompleterInvocation> {

    @Override
    public void complete(CompleterInvocation invocation) {
        String given = invocation.getGivenCompleteValue();
        String prefix = given == null ? "" : given.toLowerCase(Locale.ROOT);
        for (String slug : fetchSlugs()) {
            if (slug.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                invocation.addCompleterValue(slug);
            }
        }
    }

    private static List<String> fetchSlugs() {
        if (Arc.container() == null) {
            return List.of();
        }
        try {
            SettingsResolver resolver = Arc.container().instance(SettingsResolver.class).get();
            ApiGateway gateway = Arc.container().instance(ApiGateway.class).get();
            Settings settings = resolver.resolve(null, null, null);
            return gateway.call(settings, (api, auth) -> api.series(auth, 0, 100)).stream()
                    .map(SeriesResponse::slug)
                    .toList();
        } catch (CliException | RuntimeException ignored) {
            return List.of();
        }
    }
}
