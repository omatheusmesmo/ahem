package dev.omatheusmesmo.ahem.cli.command;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Settings;
import dev.omatheusmesmo.ahem.cli.SettingsResolver;

/**
 * A command that changes the credential stored in the configuration file. A profile holds a reference to a key that
 * the user manages, so these refuse to run while one is selected.
 */
abstract class DefaultAccountCommand extends LocalCommand {

    @Override
    protected Settings settings(SettingsResolver resolver, GlobalOptions options) throws CliException {
        String environment = System.getenv("AHEM_PROFILE");
        if (options.profile() != null || environment != null && !environment.isBlank()) {
            throw CliException.usage("This command changes the default account: run it without --profile and "
                    + "AHEM_PROFILE, and use config profile to change a profile");
        }
        return super.settings(resolver, options);
    }
}
