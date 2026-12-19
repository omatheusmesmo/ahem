package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.util.Optional;

record InstagramCarouselStepAction(Kind kind, int cycle, int slidePosition) {

    InstagramCarouselStepAction {
        if (cycle < 0 || kind.needsSlidePosition() != (slidePosition >= 0)) {
            throw new IllegalArgumentException("Invalid Instagram carousel step action");
        }
    }

    static InstagramCarouselStepAction of(Kind kind, int cycle) {
        return new InstagramCarouselStepAction(kind, cycle, -1);
    }

    static InstagramCarouselStepAction of(Kind kind, int cycle, int slidePosition) {
        return new InstagramCarouselStepAction(kind, cycle, slidePosition);
    }

    static Optional<InstagramCarouselStepAction> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split(":", -1);
        if (parts.length < 2 || parts.length > 3) {
            return Optional.empty();
        }
        Kind kind = Kind.fromValue(parts[0]).orElse(null);
        if (kind == null || kind.needsSlidePosition() != (parts.length == 3)) {
            return Optional.empty();
        }
        try {
            int cycle = Integer.parseInt(parts[1]);
            int slidePosition = parts.length == 3 ? Integer.parseInt(parts[2]) : -1;
            if (cycle < 0 || slidePosition < -1) {
                return Optional.empty();
            }
            return Optional.of(new InstagramCarouselStepAction(kind, cycle, slidePosition));
        } catch (NumberFormatException failure) {
            return Optional.empty();
        }
    }

    String value() {
        return kind.value() + ":" + cycle + (kind.needsSlidePosition() ? ":" + slidePosition : "");
    }

    enum Kind {
        CHECK_QUOTA("check-quota", false),
        CREATE_CHILD("create-child", true),
        POLL_CHILD("poll-child", true),
        CREATE_SINGLE("create-single", false),
        POLL_SINGLE("poll-single", false),
        CREATE_CAROUSEL("create-carousel", false),
        POLL_CAROUSEL("poll-carousel", false),
        PUBLISH_SINGLE("publish-single", false),
        PUBLISH_CAROUSEL("publish-carousel", false),
        PERMALINK("permalink", false);

        private final String value;
        private final boolean slidePosition;

        Kind(String value, boolean slidePosition) {
            this.value = value;
            this.slidePosition = slidePosition;
        }

        String value() {
            return value;
        }

        boolean needsSlidePosition() {
            return slidePosition;
        }

        static Optional<Kind> fromValue(String value) {
            for (Kind kind : values()) {
                if (kind.value.equals(value)) {
                    return Optional.of(kind);
                }
            }
            return Optional.empty();
        }
    }
}
