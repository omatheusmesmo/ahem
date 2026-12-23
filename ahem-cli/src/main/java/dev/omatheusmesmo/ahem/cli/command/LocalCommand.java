package dev.omatheusmesmo.ahem.cli.command;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Settings;
import dev.omatheusmesmo.ahem.cli.SettingsResolver;

/**
 * A command about this computer. It needs no profile, so a broken one never stops it, and it refuses
 * {@code --profile} instead of seeming to act on it.
 */
abstract class LocalCommand extends AhemCommand {

    @Override
    protected Settings settings(SettingsResolver resolver, GlobalOptions options) throws CliException {
        if (options.profile() != null) {
            throw CliException.usage("This command does not take --profile");
        }
        return resolver.resolveDefault(options.server(), options.apiKey());
    }
}
