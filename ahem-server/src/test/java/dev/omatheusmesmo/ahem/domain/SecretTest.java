package dev.omatheusmesmo.ahem.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.Test;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

class SecretTest {

    private static final String TOKEN = "ya29.a-token-that-must-never-be-printed";
    private static final Logger LOG = Logger.getLogger(SecretTest.class);

    @Test
    void revealGivesTheValueBack() {
        assertEquals(TOKEN, Secret.of(TOKEN).reveal());
    }

    @Test
    void emptySecretIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> Secret.of(null));
        assertThrows(IllegalArgumentException.class, () -> Secret.of("  "));
    }

    @Test
    void printingASecretShowsTheMask() {
        Secret secret = Secret.of(TOKEN);

        assertEquals(Secret.MASK, secret.toString());
        assertEquals("token=" + Secret.MASK, "token=" + secret);
        assertEquals("token=" + Secret.MASK, String.format("token=%s", secret));
        assertFalse(new Credential(secret, null).toString().contains(TOKEN));
    }

    @Test
    void loggingASecretNeverPrintsTheValue() {
        Secret secret = Secret.of(TOKEN);
        List<String> logged = new ArrayList<>();
        Handler capture = new Handler() {
            @Override
            public void publish(LogRecord entry) {
                logged.add(entry.getMessage() + " " + Arrays.toString(entry.getParameters()) + " " + entry.getThrown());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        java.util.logging.Logger root = java.util.logging.Logger.getLogger("");
        root.addHandler(capture);
        try {
            LOG.infof("Stored the token %s", secret);
            LOG.infov("Stored the token {0}", secret);
            LOG.info("Stored the token " + secret);
            LOG.error("Could not store " + secret, new IllegalStateException("for " + secret));
        } finally {
            root.removeHandler(capture);
        }

        assertFalse(logged.isEmpty(), "the log statements are expected to reach the handler");
        assertTrue(logged.stream().anyMatch(line -> line.contains(Secret.MASK)));
        assertTrue(logged.stream().noneMatch(line -> line.contains(TOKEN)));
    }

    @Test
    void jsonSerializerThatReceivesASecretDoesNotWriteTheValue() {
        record Holder(String name, Secret token) {
        }

        String written;
        try {
            written = JsonMapper.builder().build().writeValueAsString(new Holder("access", Secret.of(TOKEN)));
        } catch (JacksonException refused) {
            written = String.valueOf(refused.getMessage());
        }

        assertFalse(written.contains(TOKEN));
    }
}
