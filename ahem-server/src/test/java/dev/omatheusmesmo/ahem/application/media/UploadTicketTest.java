package dev.omatheusmesmo.ahem.application.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class UploadTicketTest {

    private static final byte[] KEY = "upload-ticket-test-key-0123456789".getBytes(StandardCharsets.UTF_8);
    private static final byte[] OTHER_KEY = "another-upload-ticket-key-012345".getBytes(StandardCharsets.UTF_8);
    private static final Instant EXPIRY = Instant.parse("2030-01-01T00:00:00Z");
    private static final String SHA256 = "a".repeat(64);

    @Test
    void theClaimsSurviveTheRoundTrip() {
        UploadTicket ticket = new UploadTicket(UUID.randomUUID(), SHA256, 42, EXPIRY, "vídeo\nfinal ".repeat(20) + ".mp4");

        assertEquals(Optional.of(ticket), UploadTicket.verify(KEY, ticket.sign(KEY)));
    }

    @Test
    void itExpiresAtItsExpiry() {
        UploadTicket ticket = ticket();

        assertFalse(ticket.expiredAt(EXPIRY.minusMillis(1)));
        assertTrue(ticket.expiredAt(EXPIRY));
    }

    @Test
    void aTamperedForeignOrMalformedTicketDoesNotVerify() {
        String signed = ticket().sign(KEY);
        int mac = signed.indexOf('.') + 1;
        String tampered = signed.substring(0, mac) + (signed.charAt(mac) == 'A' ? 'B' : 'A')
                + signed.substring(mac + 1);

        for (String token : new String[] { tampered, signed + ".x", "abc", "a.b", "!.!", "x".repeat(5000), "", null }) {
            assertTrue(UploadTicket.verify(KEY, token).isEmpty(), token);
        }
        assertTrue(UploadTicket.verify(OTHER_KEY, signed).isEmpty());
    }

    @Test
    void aPublicMediaTokenIsNeverATicketAndATicketNeverAMediaToken() {
        String media = PublicMediaToken.sign(KEY, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), EXPIRY, null);

        assertTrue(UploadTicket.verify(KEY, media).isEmpty());
        assertTrue(PublicMediaToken.verify(KEY, ticket().sign(KEY)).isEmpty());
    }

    @Test
    void aSignedPayloadWithBadFieldsDoesNotVerify() {
        String owner = UUID.randomUUID().toString();
        for (String payload : new String[] {
                "upload-1\n" + owner + "\nnot-a-hash\n1\n1\nYQ",
                "upload-1\n" + owner + "\n" + SHA256 + "\n0\n1\nYQ",
                "upload-1\nnot-an-owner\n" + SHA256 + "\n1\n1\nYQ" }) {
            assertTrue(UploadTicket.verify(KEY, SignedPayload.sign(KEY, payload)).isEmpty(), payload);
        }
    }

    private static UploadTicket ticket() {
        return new UploadTicket(UUID.randomUUID(), SHA256, 42, EXPIRY, "a.mp4");
    }
}
