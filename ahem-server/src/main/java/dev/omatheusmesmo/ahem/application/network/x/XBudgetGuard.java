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
import dev.omatheusmesmo.ahem.application.settings.UserSettingsService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;

@ApplicationScoped
public class XBudgetGuard {

    private final PublicationRepository publications;
    private final XReadCostRepository readCosts;
    private final XNetworkPricingConfig pricing;
    private final UserSettingsService settings;
    private final Clock clock;
    private final XCostEstimator estimator;

    XBudgetGuard(
            PublicationRepository publications,
            XReadCostRepository readCosts,
            XNetworkPricingConfig pricing,
            UserSettingsService settings,
            Clock clock,
            XCostEstimator estimator) {
        this.estimator = estimator;
        this.publications = publications;
        this.readCosts = readCosts;
        this.pricing = pricing;
        this.settings = settings;
        this.clock = clock;
    }

    public Optional<String> budgetExceededReason(Publication publication) {
        if (publication.network() != Network.X) {
            return Optional.empty();
        }
        Optional<BigDecimal> budget = budgetOf(publication.ownerId());
        if (budget.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal cost = estimator.pricedWhenMissing(publication, clock.instant()).estimatedCostUsd();
        BigDecimal spent = monthlySpend(publication.ownerId(), clock.instant(), publication.id());
        BigDecimal projected = spent.add(cost);
        if (projected.compareTo(budget.get()) > 0) {
            return Optional.of("X monthly budget (" + budget.get() + " USD) would be exceeded (projected "
                    + projected + " USD)");
        }
        return Optional.empty();
    }

    /**
     * The publication as it is stored when it goes out: with its price, so that the month's spend counts it.
     */
    public Publication priced(Publication publication, Instant now) {
        return estimator.pricedWhenMissing(publication, now);
    }

    public Optional<String> budgetExceededReasonForRead(UUID ownerId, BigDecimal readCost) {
        Optional<BigDecimal> budget = budgetOf(ownerId);
        if (budget.isEmpty() || readCost == null) {
            return Optional.empty();
        }
        BigDecimal spent = monthlySpend(ownerId, clock.instant(), null);
        BigDecimal projected = spent.add(readCost);
        if (projected.compareTo(budget.get()) > 0) {
            return Optional.of("X budget exhausted");
        }
        return Optional.empty();
    }

    /** The budget the user set, or else the one of the instance, which then applies to each user on their own. */
    private Optional<BigDecimal> budgetOf(UUID ownerId) {
        return settings.xMonthlyBudget(ownerId).or(pricing::monthlyBudget);
    }

    private BigDecimal monthlySpend(UUID ownerId, Instant now, UUID excludePublicationId) {
        YearMonth month = YearMonth.from(now.atZone(ZoneOffset.UTC));
        Instant monthStart = month.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant monthEnd = month.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        BigDecimal publicationSpend = publications.sumEstimatedCostUsdForNetworkMonth(
                ownerId, Network.X, monthStart, monthEnd, excludePublicationId);
        BigDecimal readSpend = readCosts.sumCostUsd(ownerId, monthStart, monthEnd);
        return publicationSpend.add(readSpend);
    }
}
