package dev.omatheusmesmo.ahem.application.network.x;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.XReadCostRepository;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;

@ApplicationScoped
public class XBudgetGuard {

    private final PublicationRepository publications;
    private final XReadCostRepository readCosts;
    private final XNetworkPricingConfig pricing;
    private final Clock clock;

    XBudgetGuard(
            PublicationRepository publications,
            XReadCostRepository readCosts,
            XNetworkPricingConfig pricing,
            Clock clock) {
        this.publications = publications;
        this.readCosts = readCosts;
        this.pricing = pricing;
        this.clock = clock;
    }

    public Optional<String> budgetExceededReason(Publication publication) {
        if (publication.network() != Network.X) {
            return Optional.empty();
        }
        Optional<BigDecimal> budget = pricing.monthlyBudget();
        if (budget.isEmpty() || publication.estimatedCostUsd() == null) {
            return Optional.empty();
        }
        BigDecimal spent = monthlySpend(clock.instant(), publication.id());
        BigDecimal projected = spent.add(publication.estimatedCostUsd());
        if (projected.compareTo(budget.get()) > 0) {
            return Optional.of("X monthly budget (" + budget.get() + " USD) would be exceeded (projected "
                    + projected + " USD)");
        }
        return Optional.empty();
    }

    public Optional<String> budgetExceededReasonForRead(BigDecimal readCost) {
        Optional<BigDecimal> budget = pricing.monthlyBudget();
        if (budget.isEmpty() || readCost == null) {
            return Optional.empty();
        }
        BigDecimal spent = monthlySpend(clock.instant(), null);
        BigDecimal projected = spent.add(readCost);
        if (projected.compareTo(budget.get()) > 0) {
            return Optional.of("X budget exhausted");
        }
        return Optional.empty();
    }

    private BigDecimal monthlySpend(Instant now, UUID excludePublicationId) {
        YearMonth month = YearMonth.from(now.atZone(ZoneOffset.UTC));
        Instant monthStart = month.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant monthEnd = month.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        BigDecimal publicationSpend = publications.sumEstimatedCostUsdForNetworkMonthAcrossOwners(
                Network.X, monthStart, monthEnd, excludePublicationId);
        BigDecimal readSpend = readCosts.sumCostUsd(monthStart, monthEnd);
        return publicationSpend.add(readSpend);
    }
}
