package dev.omatheusmesmo.ahem.application.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.RejectedFieldException;

class PublicationValidatorFieldTest {

    private final PublicationValidator validator = new PublicationValidator(null, null, null, null);

    @Test
    void aLinkedInCommentaryOverTheLimitNamesTheText() {
        int tooLong = FormatLimits.of(PublicationFormat.LINKEDIN_POST).maxText() + 1;

        assertEquals("text-0", refusedField(PublicationFormat.LINKEDIN_POST, "a".repeat(tooLong)));
    }

    @Test
    void tooManyInstagramMentionsNameTheText() {
        int tooMany = FormatLimits.of(PublicationFormat.INSTAGRAM_IMAGE).maxMentions() + 1;

        assertEquals("text-0", refusedField(PublicationFormat.INSTAGRAM_IMAGE, "@someone ".repeat(tooMany)));
    }

    @Test
    void aVideoTextOverTheLimitNamesTheText() {
        int tooLong = FormatLimits.of(PublicationFormat.LINKEDIN_VIDEO).maxText() + 1;

        assertEquals("text-0", refusedField(PublicationFormat.LINKEDIN_VIDEO, "a".repeat(tooLong)));
    }

    private String refusedField(PublicationFormat format, String text) {
        List<PublicationItem> items = List.of(new PublicationItem(UUID.randomUUID(), 0, null, text, List.of(), null));

        return assertThrows(RejectedFieldException.class,
                () -> validator.validateContent(UUID.randomUUID(), format, items)).field();
    }
}
