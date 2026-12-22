package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.omatheusmesmo.ahem.api.CompositionFindingResponse;
import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;
import dev.omatheusmesmo.ahem.api.CompositionPlannedItemResponse;
import dev.omatheusmesmo.ahem.api.CompositionPlannedResponse;
import dev.omatheusmesmo.ahem.cli.CliOutput;

/** The table output of the composition commands. */
final class CompositionTables {

    private static final int TEXT_PREVIEW = 60;

    private final CliOutput output;
    private final AccountDirectory accounts;

    CompositionTables(CliOutput output, AccountDirectory accounts) {
        this.output = output;
        this.accounts = accounts;
    }

    void planned(List<CompositionPlannedResponse> publications) {
        output.printList(publications.stream()
                .flatMap(publication -> publication.items().stream().map(item -> plannedRow(publication, item)))
                .toList());
    }

    void outcomes(Map<String, List<CompositionOutcomeResponse>> byAction) {
        output.printList(byAction.entrySet().stream()
                .flatMap(entry -> entry.getValue().stream().map(outcome -> outcomeRow(entry.getKey(), outcome)))
                .toList());
    }

    void findings(List<CompositionFindingResponse> findings) {
        output.printList(findings.stream().map(this::findingRow).toList());
    }

    private Map<String, Object> plannedRow(CompositionPlannedResponse publication,
            CompositionPlannedItemResponse item) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("account", accounts.describe(publication.accountId()));
        row.put("format", publication.format());
        row.put("scheduledAt", publication.scheduledAt() == null ? "-" : publication.scheduledAt().toString());
        row.put("post", item.position() + 1);
        row.put("length", item.length());
        row.put("media", item.media() == null ? 0 : item.media().size());
        row.put("text", oneLine(item.text()));
        return row;
    }

    private Map<String, Object> outcomeRow(String action, CompositionOutcomeResponse outcome) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("action", action);
        row.put("account", accounts.describe(outcome.accountId()));
        row.put("publicationId", outcome.publicationId() == null ? "-" : outcome.publicationId().toString());
        row.put("reason", outcome.reason() == null ? "-" : outcome.reason());
        return row;
    }

    private Map<String, Object> findingRow(CompositionFindingResponse finding) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("severity", finding.severity());
        row.put("account", accounts.describe(finding.accountId()));
        row.put("field", finding.field());
        row.put("limit", finding.limit() == null ? "-" : finding.limit());
        row.put("found", finding.found() == null ? "-" : finding.found());
        row.put("excess", finding.excess() == null ? "-" : finding.excess());
        row.put("message", finding.message());
        return row;
    }

    private static String oneLine(String text) {
        if (text == null) {
            return "";
        }
        String collapsed = text.lines().map(String::strip).filter(line -> !line.isEmpty())
                .reduce((first, second) -> first + " " + second)
                .orElse("");
        return collapsed.length() <= TEXT_PREVIEW ? collapsed
                : collapsed.substring(0, collapsed.offsetByCodePoints(0,
                        Math.min(collapsed.codePointCount(0, collapsed.length()), TEXT_PREVIEW))) + "...";
    }
}
