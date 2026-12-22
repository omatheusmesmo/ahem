package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Recent media pages as the Graph API answers them, with timestamps in the documented
 * {@code 2019-09-26T22:36:43+0000} form.
 */
final class InstagramMediaPages {

    static final int PAGE_SIZE = 100;

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")
            .withZone(ZoneOffset.UTC);

    private InstagramMediaPages() {
    }

    static String timestamp(Instant instant) {
        return TIMESTAMP.format(instant);
    }

    static String entry(String id, String caption, Instant instant) {
        return "{\"id\":\"" + id + "\",\"caption\":\"" + caption + "\",\"timestamp\":\"" + timestamp(instant)
                + "\"}";
    }

    /** {@code count} unrelated posts, newest first, the first at {@code newest} and then every {@code step}. */
    static List<String> entries(int count, Instant newest, Duration step) {
        return IntStream.range(0, count)
                .mapToObj(index -> entry("other-" + index, "Another post " + index,
                        newest.minus(step.multipliedBy(index))))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    static String page(List<String> entries) {
        return "{\"data\":[" + String.join(",", entries) + "]}";
    }
}
