package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.CompositionResponse;
import dev.omatheusmesmo.ahem.api.CompositionTargetRequest;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "get", description = "Show the stored composition of a post")
public class PostCompositionGetCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "The post, as <series>/<post>", completer = PostRefCompleter.class)
    String post;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID postId = PostRef.parse(post).id(session);
        CompositionResponse composition = session.api().call(session.settings(),
                (api, auth) -> api.composition(auth, postId));
        if (!options.table()) {
            session.output().printRaw(composition);
            return;
        }
        AccountDirectory accounts = AccountDirectory.load(session.api(), session.settings());
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("title", composition.title());
        fields.put("body", composition.body());
        fields.put("aiGenerated", composition.aiGenerated() ? "yes" : "no");
        fields.put("media", composition.media().size());
        fields.put("revision", composition.revision());
        session.output().print(fields);
        session.output().printList(composition.targets().stream().map(target -> row(accounts, target)).toList());
    }

    private static Map<String, Object> row(AccountDirectory accounts, CompositionTargetRequest target) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("account", accounts.describe(target.accountId()));
        row.put("format", target.format() == null ? "-" : target.format());
        row.put("scheduledAt", target.scheduledAt() == null ? "-" : target.scheduledAt().toString());
        row.put("overrides", overrides(target));
        return row;
    }

    private static String overrides(CompositionTargetRequest target) {
        if (target.override() == null) {
            return "-";
        }
        return String.join(",", List.of(
                target.override().title() == null ? "" : "title",
                target.override().text() == null ? "" : "text",
                target.override().media() == null ? "" : "media",
                target.override().items() == null ? "" : "items")
                .stream().filter(name -> !name.isEmpty()).toList());
    }
}
