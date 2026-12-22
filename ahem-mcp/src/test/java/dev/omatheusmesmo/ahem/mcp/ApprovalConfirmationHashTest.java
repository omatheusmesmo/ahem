package dev.omatheusmesmo.ahem.mcp;

import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.api.PublicationItemResponse;
import dev.omatheusmesmo.ahem.api.PublicationMediaResponse;
import dev.omatheusmesmo.ahem.api.PublicationResponse;

class ApprovalConfirmationHashTest {

    private static final UUID ID = UUID.randomUUID();
    private static final UUID MEDIA = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");

    @Test
    void altTextOfAnImageIsPartOfWhatTheHumanConfirms() {
        assertNotEquals(ApprovalConfirmationHash.compute(publication("A honey square")),
                ApprovalConfirmationHash.compute(publication("Something else")));
    }

    private static PublicationResponse publication(String altText) {
        PublicationItemResponse item = new PublicationItemResponse(ID, 0, null, "Commentary",
                List.of(new PublicationMediaResponse(MEDIA, 0, "PRIMARY", altText)), null);
        return new PublicationResponse(ID, null, ID, "LINKEDIN", "LINKEDIN_POST", "SCHEDULED", NOW, null, null, null,
                null, null, false, null, null, 1L, NOW, NOW, List.of(item), List.of(), List.of());
    }
}
