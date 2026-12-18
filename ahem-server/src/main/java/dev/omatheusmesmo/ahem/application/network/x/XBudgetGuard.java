package dev.omatheusmesmo.ahem.application.network.x;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;

@ApplicationScoped
public class XBudgetGuard {

    private final PublicationRepository publications;
    private final XNetworkPricingConfig pricing;
    private final Clock clock;

    XBudgetGuard(PublicationRepository publications, XNetworkPricingConfig pricing, Clock clock) {
        this.publications = publications;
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
        Instant now = clock.instant();
        YearMonth month = YearMonth.from(now.atZone(ZoneOffset.UTC));
        Instant monthStart = month.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant monthEnd = month.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        BigDecimal spent = publications.sumEstimatedCostUsdForNetworkMonth(Network.X, monthStart, monthEnd,
                publication.id());
        BigDecimal projected = spent.add(publication.estimatedCostUsd());
        if (projected.compareTo(budget.get()) > 0) {
            return Optional.of("X monthly budget (" + budget.get() + " USD) would be exceeded (projected "
                    + projected + " USD)");
        }
        return Optional.empty();
    }
}
