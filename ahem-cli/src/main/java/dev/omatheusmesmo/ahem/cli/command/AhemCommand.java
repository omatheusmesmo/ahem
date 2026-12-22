package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.Command;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;

import dev.omatheusmesmo.ahem.cli.ApiGateway;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.CliOutput;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.Settings;
import dev.omatheusmesmo.ahem.cli.SettingsResolver;
import dev.omatheusmesmo.ahem.cli.SettingsStore;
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
        try {
            run(new Session(settings(resolver, options).withVerbose(options.verbose()),
                    bean(ApiGateway.class), output, bean(SettingsStore.class)));
            return CommandResult.SUCCESS;
        } catch (CliException e) {
            output.error(e);
            return CommandResult.valueOf(e.exitCode());
        } catch (RuntimeException e) {
            output.error(new CliException(CliException.FAILURE, 0, "Unexpected CLI error", describe(e), null));
            return CommandResult.valueOf(CliException.FAILURE);
        }
    }

    private static String describe(RuntimeException e) {
        return e.getMessage() == null ? e.getClass().getName() : e.getClass().getName() + ": " + e.getMessage();
    }

    private static <T> T bean(Class<T> type) {
        return Arc.container().instance(type).get();
    }
}
