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

/** Completes the series before the slash and its posts after it. */
@RegisterForReflection
public class PostRefCompleter implements OptionCompleter<CompleterInvocation> {

    @Override
    public void complete(CompleterInvocation invocation) {
        String given = invocation.getGivenCompleteValue();
        String prefix = given == null ? "" : given;
        String lower = prefix.toLowerCase(Locale.ROOT);
        for (String value : candidates(prefix)) {
            if (value.toLowerCase(Locale.ROOT).startsWith(lower)) {
                invocation.addCompleterValue(value);
            }
        }
        if (!prefix.contains("/")) {
            invocation.setAppendSpace(false);
        }
    }

    private static List<String> candidates(String prefix) {
        if (Arc.container() == null) {
            return List.of();
        }
        try {
            SettingsResolver resolver = Arc.container().instance(SettingsResolver.class).get();
            ApiGateway gateway = Arc.container().instance(ApiGateway.class).get();
            Settings settings = resolver.resolve(null, null, null);
            int slash = prefix.indexOf('/');
            if (slash < 0) {
                return gateway.call(settings, (api, auth) -> api.series(auth, 0, 100)).stream()
                        .map(SeriesResponse::slug)
                        .map(slug -> slug + "/")
                        .toList();
            }
            String series = prefix.substring(0, slash);
            return PostRef.posts(gateway, settings, series).stream()
                    .map(post -> series + "/" + post.slug())
                    .toList();
        } catch (CliException | RuntimeException ignored) {
            return List.of();
        }
    }
}
