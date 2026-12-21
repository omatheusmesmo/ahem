package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInAnalyticsApiClient.AnalyticsElement;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInAnalyticsApiClient.AnalyticsResponse;

class LinkedInMetricsUrlTest {

    @Test
    void buildsExactRestliFinderUriForShareUrn() {
        String entity = LinkedInMetrics.buildEntityParam("urn:li:share:7284910234567890123").orElseThrow();
        assertEquals("(share:urn%3Ali%3Ashare%3A7284910234567890123)", entity);

        URI uri = LinkedInMetrics.buildAnalyticsUri("https://api.linkedin.com/", entity, "IMPRESSION");
        assertEquals(
                "https://api.linkedin.com/rest/memberCreatorPostAnalytics?q=entity&entity=(share:urn%3Ali%3Ashare%3A7284910234567890123)&queryType=IMPRESSION&aggregation=TOTAL",
                uri.toString());
        assertEquals(
                "q=entity&entity=(share:urn%3Ali%3Ashare%3A7284910234567890123)&queryType=IMPRESSION&aggregation=TOTAL",
                uri.getRawQuery());
    }

    @Test
    void buildsExactRestliFinderUriForUgcPostUrn() {
        String entity = LinkedInMetrics.buildEntityParam("urn:li:ugcPost:9876543210").orElseThrow();
        assertEquals("(ugc:urn%3Ali%3AugcPost%3A9876543210)", entity);

        URI uri = LinkedInMetrics.buildAnalyticsUri("https://api.linkedin.com", entity, "POST_SAVE");
        assertEquals(
                "https://api.linkedin.com/rest/memberCreatorPostAnalytics?q=entity&entity=(ugc:urn%3Ali%3AugcPost%3A9876543210)&queryType=POST_SAVE&aggregation=TOTAL",
                uri.toString());
        assertEquals(
                "q=entity&entity=(ugc:urn%3Ali%3AugcPost%3A9876543210)&queryType=POST_SAVE&aggregation=TOTAL",
                uri.getRawQuery());
    }

    @Test
    void rejectsUnsupportedUrnPrefixes() {
        assertTrue(LinkedInMetrics.buildEntityParam("urn:li:activity:12345").isEmpty());
        assertTrue(LinkedInMetrics.buildEntityParam(" ").isEmpty());
        assertTrue(LinkedInMetrics.buildEntityParam(null).isEmpty());
    }

    @Test
    void extractsAndSumsNonNegativeCounts() {
        assertNull(LinkedInMetrics.extractCount(null));
        assertNull(LinkedInMetrics.extractCount(new AnalyticsResponse(List.of())));
        assertEquals(42L, LinkedInMetrics.extractCount(new AnalyticsResponse(List.of(new AnalyticsElement(42L)))));
        assertEquals(55L, LinkedInMetrics.extractCount(new AnalyticsResponse(
                List.of(new AnalyticsElement(30L), new AnalyticsElement(25L)))));
    }
}
