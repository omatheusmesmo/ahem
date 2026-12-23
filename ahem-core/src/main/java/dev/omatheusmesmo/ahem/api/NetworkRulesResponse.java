package dev.omatheusmesmo.ahem.api;

import java.util.List;

/**
 * Limits of one social network.
 *
 * @param dailyPublishingCapPerAccount publications an account may publish in any 24 hours
 */
public record NetworkRulesResponse(
        String network,
        int dailyPublishingCapPerAccount,
        List<FormatRulesResponse> formats) {
}
