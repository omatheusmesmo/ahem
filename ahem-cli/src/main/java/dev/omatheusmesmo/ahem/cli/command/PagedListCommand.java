package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;
import java.util.Map;

import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.AhemApi;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

/**
 * A listing that takes {@code --page} and {@code --size} and prints one row per item.
 */
abstract class PagedListCommand<T> extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "page", description = "Page number", defaultValue = "0")
    int page;

    @Option(name = "size", description = "Page size", defaultValue = "20")
    int size;

    protected abstract List<T> fetch(AhemApi api, String authorization, int page, int size);

    protected abstract Map<String, Object> row(T item);

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        List<T> items = session.api().call(session.settings(),
                (api, authorization) -> fetch(api, authorization, page, size));
        session.output().printList(items.stream().map(this::row).toList());
    }
}
