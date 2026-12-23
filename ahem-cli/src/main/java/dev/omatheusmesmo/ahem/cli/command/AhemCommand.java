package dev.omatheusmesmo.ahem.cli.command;

import java.util.function.UnaryOperator;

import org.aesh.command.Command;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;

import dev.omatheusmesmo.ahem.cli.ApiGateway;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.CliFailures;
import dev.omatheusmesmo.ahem.cli.CliOutput;
import dev.omatheusmesmo.ahem.cli.Connections;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.Settings;
import dev.omatheusmesmo.ahem.cli.SettingsResolver;
import dev.omatheusmesmo.ahem.cli.SettingsStore;
import dev.omatheusmesmo.ahem.client.Secret;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.arc.Arc;

abstract class AhemCommand implements Command<CommandInvocation> {

    protected abstract GlobalOptions options();

    protected abstract void run(Session session) throws CliException;

    protected Settings settings(SettingsResolver resolver, GlobalOptions options) throws CliException {
        return resolver.resolve(options.server(), options.apiKey(), options.profile());
    }

    @Override
    public CommandResult execute(CommandInvocation invocation) {
        GlobalOptions options = options();
        return CliFailures.guard(() -> execute(options), failure -> {
            CliOutput output = new CliOutput(bean(JqMapper.class), false, false);
            return CommandResult.valueOf(
                    CliFailures.report(output, failure, options.verbose(), redactor(options.apiKey())));
        });
    }

    private CommandResult execute(GlobalOptions options) {
        JqMapper mapper = bean(JqMapper.class);
        SettingsResolver resolver = bean(SettingsResolver.class);
        CliOutput output;
        try {
            boolean table = options.table(resolver.resolveOutput(options.rawOutput()));
            options.setResolvedTable(table);
            boolean pretty = resolver.resolvePretty(options.pretty());
            output = new CliOutput(mapper, table, pretty);
        } catch (CliException e) {
            new CliOutput(mapper, false, false).error(e);
            return CommandResult.valueOf(e.exitCode());
        }
        Settings settings;
        try {
            settings = settings(resolver, options).withVerbose(options.verbose());
        } catch (CliException e) {
            output.error(e);
            return CommandResult.valueOf(e.exitCode());
        }
        return CliFailures.guard(() -> run(settings, output), failure -> CommandResult.valueOf(
                CliFailures.report(output, failure, options.verbose(), redactor(settings))));
    }

    private CommandResult run(Settings settings, CliOutput output) {
        try {
            run(new Session(settings, bean(ApiGateway.class), output, bean(SettingsStore.class)));
            return CommandResult.SUCCESS;
        } catch (CliException e) {
            output.error(e);
            return CommandResult.valueOf(e.exitCode());
        }
    }

    private static UnaryOperator<String> redactor(String secret) {
        return text -> secret == null || secret.isBlank() ? text : text.replace(secret, Secret.MASK);
    }

    private static UnaryOperator<String> redactor(Settings settings) {
        String refresh = settings.oauth() == null ? null : settings.oauth().refreshToken();
        return text -> {
            String masked = redactor(refresh).apply(redactor(settings.apiKey()).apply(text));
            try {
                return bean(Connections.class).open(settings).proxy().redact(masked);
            } catch (CliException | RuntimeException unreadable) {
                return masked;
            }
        };
    }

    private static <T> T bean(Class<T> type) {
        return Arc.container().instance(type).get();
    }
}
