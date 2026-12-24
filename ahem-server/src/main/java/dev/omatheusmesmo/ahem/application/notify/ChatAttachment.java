package dev.omatheusmesmo.ahem.application.notify;

import java.util.List;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * A card in the Slack attachment format, which Discord also accepts on its Slack-compatible endpoint. Only the field
 * values can hold text that Ahem did not write. {@code markdownIn} asks Slack to format them, so that their code
 * spans are code spans.
 */
@JqMapped
@RegisterForReflection
public record ChatAttachment(
        String color,
        String title,
        @JqName("title_link") String titleLink,
        String text,
        List<ChatField> fields,
        String footer,
        long ts,
        @JqName("mrkdwn_in") List<String> markdownIn) {
}
