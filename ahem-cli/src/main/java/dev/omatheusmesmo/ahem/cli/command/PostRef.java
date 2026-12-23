package dev.omatheusmesmo.ahem.cli.command;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.omatheusmesmo.ahem.api.PostResponse;
import dev.omatheusmesmo.ahem.cli.ApiGateway;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.Settings;

/** A post as the command line names it: {@code <series>/<post>}. */
record PostRef(String series, String post) {

    private static final int PAGE_SIZE = 100;

    static PostRef parse(String value) throws CliException {
        int slash = value == null ? -1 : value.indexOf('/');
        if (slash <= 0 || slash == value.length() - 1) {
            throw CliException.usage("Pass the post as <series>/<post>");
        }
        return new PostRef(value.substring(0, slash).strip(), value.substring(slash + 1).strip());
    }

    UUID id(Session session) throws CliException {
        return posts(session.api(), session.settings(), series).stream()
                .filter(candidate -> candidate.slug().equals(post))
                .map(PostResponse::id)
                .findFirst()
                .orElseThrow(() -> CliException.usage("Series " + series + " has no post " + post));
    }

    static List<PostResponse> posts(ApiGateway gateway, Settings settings, String series) throws CliException {
        List<PostResponse> all = new ArrayList<>();
        int page = 0;
        List<PostResponse> found;
        do {
            int current = page++;
            found = gateway.call(settings, (api, auth) -> api.posts(auth, series, current, PAGE_SIZE));
            all.addAll(found);
        } while (!found.isEmpty());
        return all;
    }
}
