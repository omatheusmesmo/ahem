package dev.omatheusmesmo.ahem.application.network.x;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.content.XTextLength;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationItem;

@ApplicationScoped
public class XCostEstimator {

    private final XNetworkPricingConfig pricing;

    XCostEstimator(XNetworkPricingConfig pricing) {
        this.pricing = pricing;
    }

    public Publication priced(Publication publication, Instant now) {
        if (publication.network() != Network.X) {
            return publication;
        }
        return publication.withEstimatedCost(estimateThread(publication.items()), now);
    }

    /**
     * The publication with a price when it has none, which is how one stored before every path priced it arrives.
     */
    public Publication pricedWhenMissing(Publication publication, Instant now) {
        return publication.estimatedCostUsd() == null ? priced(publication, now) : publication;
    }

    public BigDecimal estimateThread(List<PublicationItem> items) {
        BigDecimal total = BigDecimal.ZERO;
        for (PublicationItem item : items) {
            total = total.add(priceForItem(item.text()));
        }
        return total.setScale(6, RoundingMode.HALF_UP);
    }

    public BigDecimal postReadPrice() {
        return pricing.price().postRead();
    }

    public BigDecimal readPrice() {
        return pricing.price().read();
    }

    public BigDecimal estimateRead(int tweetCount) {
        if (tweetCount <= 0) {
            return BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP);
        }
        return pricing.price().read()
                .multiply(BigDecimal.valueOf(tweetCount))
                .setScale(6, RoundingMode.HALF_UP);
    }

    private BigDecimal priceForItem(String text) {
        return XTextLength.containsUrl(text) ? pricing.price().postWithUrl() : pricing.price().post();
    }
}
