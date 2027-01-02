package dev.omatheusmesmo.ahem.application.content;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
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

    @Test
    void anAngleBracketInAYouTubeDescriptionNamesTheText() {
        for (PublicationFormat format : List.of(PublicationFormat.YOUTUBE_SHORT, PublicationFormat.YOUTUBE_VIDEO)) {
            for (String text : List.of("Inject Instance<T>", "quantity >= :one", "a < b")) {
                List<PublicationItem> items = List
                        .of(new PublicationItem(UUID.randomUUID(), 0, "Title", text, List.of(), null));

                RejectedFieldException refused = assertThrows(RejectedFieldException.class,
                        () -> validator.validateContent(UUID.randomUUID(), format, items));
                assertEquals("text-0", refused.field());
            }
        }
    }

    @Test
    void anAngleBracketInAYouTubeTitleNamesTheTitle() {
        List<PublicationItem> items = List
                .of(new PublicationItem(UUID.randomUUID(), 0, "List<T>", "Text", List.of(), null));

        RejectedFieldException refused = assertThrows(RejectedFieldException.class,
                () -> validator.validateContent(UUID.randomUUID(), PublicationFormat.YOUTUBE_SHORT, items));
        assertEquals("title-0", refused.field());
    }

    @Test
    void theMediaLimitOfAThreadIsPerPost() {
        assertDoesNotThrow(() -> validateThread(20, 20));

        DomainException refused = assertThrows(DomainException.class, () -> validateThread(1, 21));
        assertEquals("X item at position 1 allows at most 20 media items", refused.getMessage());
    }

    private static void validateThread(int... imagesPerPost) {
        UUID owner = UUID.randomUUID();
        MediaAsset image = new MediaAsset(UUID.randomUUID(), owner, "0".repeat(64), "slide.png", "image/png", 1000,
                1080, 1350, null, "path", Instant.EPOCH, null, null, null, null, null, null, null);
        MediaAssetRepository assets = mock(MediaAssetRepository.class);
        when(assets.findById(owner, image.id())).thenReturn(Optional.of(image));
        List<PublicationItem> items = new ArrayList<>();
        for (int images : imagesPerPost) {
            List<PublicationItemMedia> media = IntStream.range(0, images)
                    .mapToObj(position -> new PublicationItemMedia(image.id(), position, MediaRole.PRIMARY)).toList();
            items.add(new PublicationItem(UUID.randomUUID(), items.size(), null, "Text", media));
        }
        new PublicationValidator(null, null, assets, null).validateContent(owner, PublicationFormat.X_THREAD, items);
    }

    private String refusedField(PublicationFormat format, String text) {
        List<PublicationItem> items = List.of(new PublicationItem(UUID.randomUUID(), 0, null, text, List.of(), null));

        return assertThrows(RejectedFieldException.class,
                () -> validator.validateContent(UUID.randomUUID(), format, items)).field();
    }
}
