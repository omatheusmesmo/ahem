package dev.omatheusmesmo.ahem.mcp;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.api.CompositionApplyRequest;
import dev.omatheusmesmo.ahem.api.CompositionApplyResponse;
import dev.omatheusmesmo.ahem.api.CompositionOverride;
import dev.omatheusmesmo.ahem.api.CompositionPreviewResponse;
import dev.omatheusmesmo.ahem.api.CompositionRequest;
import dev.omatheusmesmo.ahem.api.CompositionResponse;
import dev.omatheusmesmo.ahem.api.CompositionTargetRequest;
import dev.omatheusmesmo.ahem.api.PostResponse;
import dev.omatheusmesmo.ahem.mcp.McpModels.CompositionInput;
import dev.omatheusmesmo.ahem.mcp.McpModels.CompositionOverrideInput;
import dev.omatheusmesmo.ahem.mcp.McpModels.CompositionRefusal;
import dev.omatheusmesmo.ahem.mcp.McpModels.CompositionTargetInput;
import dev.omatheusmesmo.ahem.mcp.McpModels.ItemInput;
import io.quarkiverse.mcp.server.TextContent;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolResponse;

@ApplicationScoped
public class McpCompositionTools {

    private static final int PAGE_SIZE = 100;
    private static final String POST_ARGUMENT = "The post: its UUID, or <series slug>/<post slug>.";
    private static final String COMPOSITION_ARGUMENT = "The whole composition: base title, body and media, and one "
            + "target per connected account, each with optional overrides. It replaces the stored one. Omit it to use "
            + "the stored composition.";

    private final AhemServerClient serverClient;
    private final McpSupport support;

    McpCompositionTools(@RestClient AhemServerClient serverClient, McpSupport support) {
        this.serverClient = serverClient;
        this.support = support;
    }

    @Tool(name = "preview_composition", description = "Show what composing a post once for several networks would "
            + "produce: the publications per account and the findings, with severity ERROR, WARNING or INFO and, for "
            + "counts, the limit, the length found and the excess. It writes nothing. An ERROR means compose_post "
            + "would not write that account. Text is never cut to fit: shorten it or override it for that account. "
            + "Requires an editor key.", annotations = @Tool.Annotations(readOnlyHint = true))
    public ToolResponse previewComposition(
            @ToolArg(description = POST_ARGUMENT) String post,
            @ToolArg(description = COMPOSITION_ARGUMENT, required = false) CompositionInput composition) {
        return support.execute(() -> {
            CompositionRequest given = composition == null ? null : toRequest(composition);
            String auth = support.authorizationHeader();
            UUID postId = postId(auth, post);
            CompositionRequest request = given != null ? given : stored(auth, postId);
            CompositionPreviewResponse preview = support
                    .call(() -> serverClient.previewComposition(auth, postId, request));
            return structured(false, preview);
        });
    }

    @Tool(name = "compose_post", description = "Compose a post once for several networks: save the composition, then "
            + "create or update one DRAFT publication per target account. It only ever writes drafts. It cannot "
            + "approve, schedule or publish anything, whatever the approval setting: a person reviews, schedules and "
            + "approves each draft afterwards, and a scheduledAt on a target is only stored on the draft. When a "
            + "target has a finding of severity ERROR nothing is written and the findings are returned as an error, "
            + "unless onlyValid is true. Publications that are no longer drafts, or that a person edited, are left "
            + "alone and reported with the reason. Requires an editor key.", annotations = @Tool.Annotations(destructiveHint = false, idempotentHint = true))
    public ToolResponse composePost(
            @ToolArg(description = POST_ARGUMENT) String post,
            @ToolArg(description = COMPOSITION_ARGUMENT, required = false) CompositionInput composition,
            @ToolArg(description = "Write the targets without errors instead of writing nothing (default false).", required = false, defaultValue = "false") boolean onlyValid) {
        return support.execute(() -> {
            CompositionRequest request = composition == null ? null : toRequest(composition);
            String auth = support.authorizationHeader();
            UUID postId = postId(auth, post);
            if (request != null) {
                support.call(() -> serverClient.saveComposition(auth, postId, request));
            }
            return apply(auth, postId, onlyValid);
        });
    }

    private ToolResponse apply(String auth, UUID postId, boolean onlyValid) {
        try {
            CompositionApplyResponse applied = support.call(
                    () -> serverClient.applyComposition(auth, postId, new CompositionApplyRequest(onlyValid)));
            return structured(false, applied);
        } catch (WebApplicationException failure) {
            CompositionRefusal refusal = refusal(failure);
            if (refusal == null) {
                throw failure;
            }
            return structured(true, refusal);
        }
    }

    private static CompositionRefusal refusal(WebApplicationException failure) {
        Response response = failure.getResponse();
        if (response == null || !response.bufferEntity()) {
            return null;
        }
        try {
            CompositionRefusal refusal = response.readEntity(CompositionRefusal.class);
            return refusal == null || refusal.findings() == null ? null : refusal;
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private ToolResponse structured(boolean error, Object payload) {
        return new ToolResponse(error, List.of(new TextContent(support.toJson(payload))), payload, null);
    }

    private CompositionRequest stored(String auth, UUID postId) {
        CompositionResponse stored = support.call(() -> serverClient.getComposition(auth, postId));
        return new CompositionRequest(stored.title(), stored.body(), stored.aiGenerated(), stored.media(),
                stored.targets());
    }

    private UUID postId(String auth, String post) {
        String value = support.requireNonBlank(post, "post");
        int slash = value.indexOf('/');
        if (slash < 0) {
            return support.parseRequiredUuid(value, "post");
        }
        String series = value.substring(0, slash);
        String slug = value.substring(slash + 1);
        int page = 0;
        List<PostResponse> found;
        do {
            int current = page++;
            found = support.call(() -> serverClient.listPosts(auth, series, current, PAGE_SIZE));
            for (PostResponse candidate : found) {
                if (candidate.slug().equals(slug)) {
                    return candidate.id();
                }
            }
        } while (!found.isEmpty());
        throw new IllegalArgumentException("Series " + series + " has no post " + slug);
    }

    private CompositionRequest toRequest(CompositionInput input) {
        List<CompositionTargetRequest> targets = new ArrayList<>();
        if (input.targets() != null) {
            for (CompositionTargetInput target : input.targets()) {
                support.validate(target);
                targets.add(toTarget(target));
            }
        }
        CompositionRequest request = new CompositionRequest(input.title(), input.body(), input.aiGenerated(),
                uuids(input.media(), "media"), targets);
        support.validate(request);
        return request;
    }

    private CompositionTargetRequest toTarget(CompositionTargetInput target) {
        return new CompositionTargetRequest(
                support.parseRequiredUuid(target.accountId(), "accountId"),
                support.blankToNull(target.format()),
                support.parseOptionalOffsetDateTime(target.scheduledAt(), "scheduledAt"),
                target.single(),
                target.madeForKids(),
                toOverride(target.override()));
    }

    private CompositionOverride toOverride(CompositionOverrideInput override) {
        if (override == null) {
            return null;
        }
        if (override.items() != null) {
            for (ItemInput item : override.items()) {
                support.validate(item);
            }
        }
        return new CompositionOverride(override.title(), override.text(),
                override.media() == null ? null : uuids(override.media(), "override.media"),
                override.items() == null ? null : McpWriteTools.toItemRequests(override.items()));
    }

    private List<UUID> uuids(List<String> ids, String field) {
        return ids == null ? null : ids.stream().map(id -> support.parseRequiredUuid(id, field)).toList();
    }
}
