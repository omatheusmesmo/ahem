package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;
import java.util.Locale;

import org.aesh.command.completer.CompleterInvocation;
import org.aesh.command.completer.OptionCompleter;

import dev.omatheusmesmo.ahem.cli.ApiGateway;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.SettingsResolver;
import io.quarkus.arc.Arc;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
public class TargetCompleter implements OptionCompleter<CompleterInvocation> {

    @Override
    public void complete(CompleterInvocation invocation) {
        String given = invocation.getGivenCompleteValue();
        String prefix = given == null ? "" : given.toLowerCase(Locale.ROOT);
        for (String value : connectedTargets()) {
            if (value.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                invocation.addCompleterValue(value);
            }
        }
    }

    private static List<String> connectedTargets() {
        if (Arc.container() == null) {
            return List.of();
        }
        try {
            SettingsResolver resolver = Arc.container().instance(SettingsResolver.class).get();
            ApiGateway gateway = Arc.container().instance(ApiGateway.class).get();
            AccountDirectory directory = AccountDirectory.load(gateway, resolver.resolve(null, null, null));
            return directory.accounts().stream()
                    .map(account -> directory.describe(account.id()))
                    .toList();
        } catch (CliException | RuntimeException ignored) {
            return List.of();
        }
    }
}
