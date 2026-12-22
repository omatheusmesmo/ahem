package dev.omatheusmesmo.ahem.application.content.composition;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.CompositionFinding;
import dev.omatheusmesmo.ahem.domain.FindingSeverity;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;

/**
 * What composing would produce: one publication per target and everything worth saying about them.
 */
public record CompositionPlan(List<Planned> publications, List<CompositionFinding> findings) {

    public CompositionPlan {
        publications = List.copyOf(publications);
        findings = List.copyOf(findings);
    }

    public boolean blocked(UUID accountId) {
        return findings.stream().anyMatch(finding -> finding.severity() == FindingSeverity.ERROR
                && accountId.equals(finding.accountId()));
    }

    /**
     * @param network {@code null} when the account is unknown, {@code format} when none fits
     */
    public record Planned(UUID accountId, Network network, PublicationFormat format, Instant scheduledAt,
            Boolean madeForKids, List<PublicationItem> items) {

        public Planned {
            items = List.copyOf(items);
        }
    }
}
