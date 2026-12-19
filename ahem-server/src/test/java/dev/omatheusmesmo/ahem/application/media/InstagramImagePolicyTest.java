package dev.omatheusmesmo.ahem.application.media;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.DomainException;

class InstagramImagePolicyTest {

    @Test
    void acceptsFeedImageAtAspectAndSizeLimits() {
        assertDoesNotThrow(() -> InstagramImagePolicy.validateDimensions(1080, 1350));
        assertDoesNotThrow(() -> InstagramImagePolicy.validateJpeg(
                1080, 1350, InstagramImagePolicy.MAX_FILE_SIZE_BYTES));
    }

    @Test
    void rejectsAspectRatioOutsideFeedRangeWithClearMessage() {
        DomainException failure = assertThrows(DomainException.class,
                () -> InstagramImagePolicy.validateDimensions(1080, 2000));

        assertEquals("Instagram feed image aspect ratio must be between 4:5 and 1.91:1", failure.getMessage());
    }

    @Test
    void rejectsImagesNarrowerThanThePlatformMinimum() {
        DomainException failure = assertThrows(DomainException.class,
                () -> InstagramImagePolicy.validateDimensions(319, 400));

        assertEquals("Instagram feed images must be at least 320 pixels wide", failure.getMessage());
    }

    @Test
    void rejectsJpegLargerThanThePlatformLimit() {
        DomainException failure = assertThrows(DomainException.class,
                () -> InstagramImagePolicy.validateJpeg(
                        1080, 1350, InstagramImagePolicy.MAX_FILE_SIZE_BYTES + 1));

        assertEquals("Instagram feed JPEG images must be no larger than 8 MiB", failure.getMessage());
    }
}
