package dev.omatheusmesmo.ahem.cli.command;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.CalendarRulesResponse;
import dev.omatheusmesmo.ahem.api.FormatRulesResponse;
import dev.omatheusmesmo.ahem.api.NetworkRulesResponse;
import dev.omatheusmesmo.ahem.api.PublishingRulesResponse;
import dev.omatheusmesmo.ahem.cli.AhemApi;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "rules", description = "Show the calendar rules and publishing limits the server enforces")
public class RulesCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        PublishingRulesResponse rules = session.api().call(session.settings(), AhemApi::publishingRules);
        if (!options.table()) {
            session.output().printRaw(rules);
            return;
        }
        session.output().print(calendarFields(rules.calendar()));
        session.output().printList(formatRows(rules.networks()));
    }

    private static Map<String, Object> calendarFields(CalendarRulesResponse calendar) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("minLeadTime", calendar.minLeadTime());
        fields.put("maxPerNetworkPerDay", calendar.maxPublicationsPerNetworkPerDay());
        calendar.defaultSlots().forEach(slot -> fields.put("slot " + slot.network(), slot.localTime()));
        calendar.rules().forEach(rule -> fields.put(rule.rule(), rule.severity()));
        return fields;
    }

    private static List<Map<String, Object>> formatRows(List<NetworkRulesResponse> networks) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (NetworkRulesResponse network : networks) {
            for (FormatRulesResponse format : network.formats()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("format", format.format());
                row.put("dailyCap", network.dailyPublishingCapPerAccount());
                row.put("maxCharacters", format.text().maxCharacters());
                row.put("maxAttachments", format.media().maxAttachments());
                row.put("maxAttachmentsPerItem", format.media().maxAttachmentsPerItem());
                row.put("maxSizeBytes", format.media().maxSizeBytes());
                row.put("maxDurationMs", format.media().maxDurationMs());
                rows.add(row);
            }
        }
        return rows;
    }
}
