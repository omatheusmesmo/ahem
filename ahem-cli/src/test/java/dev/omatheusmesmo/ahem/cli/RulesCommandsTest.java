package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import dev.omatheusmesmo.ahem.api.PublishingRulesResponse;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class RulesCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();
    private static final String RULES = """
            {"calendar":{"minLeadTime":"PT42M","maxPublicationsPerNetworkPerDay":1,\\
            "defaultSlots":[{"network":"X","localTime":"07:45"}],\\
            "rules":[{"rule":"FORMAT_MIX","severity":"OFF"}]},\\
            "networks":[{"network":"X","dailyPublishingCapPerAccount":7,"formats":[\\
            {"format":"X_THREAD","singleItem":false,\\
            "text":{"maxCharacters":280,"urlWeight":23,"titleRequired":false,"maxTitleCharacters":null,\\
            "maxHashtags":null,"maxMentions":null,"maxAltTextCharacters":null},\\
            "media":{"maxAttachments":4,"maxAttachmentsPerItem":4,"maxSizeBytes":1024,"maxJpegSizeBytes":null,\\
            "contentTypes":["image/png"],"minAspectRatio":null,"maxAspectRatio":null,"minImageWidth":null,\\
            "maxVideoWidth":null,"minDurationMs":null,"maxDurationMs":null,"videoCodecs":[],"audioCodecs":[],\\
            "minFrameRate":null,"maxFrameRate":null,"maxAudioSampleRate":null,"audioChannels":[],\\
            "maxThumbnailBytes":null,"maxThumbnailPixels":null}}]}]}
            """;

    private static WireMockServer wiremock;
    private static String server;

    @BeforeAll
    static void startServer() {
        wiremock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wiremock.start();
        server = "http://localhost:" + wiremock.port();
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/rules"))
                .withHeader("Authorization", equalTo("Bearer ahm_reader"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(RULES)));
    }

    @AfterAll
    static void stopServer() {
        wiremock.stop();
    }

    @Test
    void printsTheRulesTheServerAnswers(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("rules", "--server", server, "--api-key", "ahm_reader");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        PublishingRulesResponse rules = MAPPER.fromJson(result.getOutput(), PublishingRulesResponse.class);
        assertEquals("PT42M", rules.calendar().minLeadTime());
        assertEquals(7, rules.networks().getFirst().dailyPublishingCapPerAccount());
        assertEquals(280, rules.networks().getFirst().formats().getFirst().text().maxCharacters());
    }

    @Test
    void theTableListsOneRowPerFormat(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("rules", "--output", "table", "--server", server, "--api-key",
                "ahm_reader");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("PT42M"), result.getOutput());
        assertTrue(result.getOutput().contains("X_THREAD  7  280  4  1024  null"), result.getOutput());
    }
}
