package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.util.Optional;

record InstagramReelStepAction(Kind kind, int cycle) {

    InstagramReelStepAction {
        if (cycle < 0) {
            throw new IllegalArgumentException("Invalid Instagram Reel step action");
        }
    }

    static InstagramReelStepAction of(Kind kind, int cycle) {
        return new InstagramReelStepAction(kind, cycle);
    }

    static Optional<InstagramReelStepAction> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split(":", -1);
        if (parts.length != 2) {
            return Optional.empty();
        }
        Kind kind = Kind.fromValue(parts[0]).orElse(null);
        if (kind == null) {
            return Optional.empty();
        }
        try {
            int cycle = Integer.parseInt(parts[1]);
            return cycle < 0 ? Optional.empty() : Optional.of(new InstagramReelStepAction(kind, cycle));
        } catch (NumberFormatException failure) {
            return Optional.empty();
        }
    }

    String value() {
        return kind.value() + ":" + cycle;
    }

    enum Kind {
        CHECK_QUOTA("check-quota"),
        CREATE_REEL("create-reel"),
        POLL_REEL("poll-reel"),
        PUBLISH_REEL("publish-reel"),
        PERMALINK("permalink");

        private final String value;

        Kind(String value) {
            this.value = value;
        }

        String value() {
            return value;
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
