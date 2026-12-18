package dev.omatheusmesmo.ahem.adapter.out.network.x;

import java.util.Optional;

record XStepAction(Kind kind, int itemPosition, int mediaPosition) {

    enum Kind {
        UPLOAD_MEDIA,
        CREATE_POST
    }

    static String uploadMedia(int itemPosition, int mediaPosition) {
        return "upload-media:" + itemPosition + ":" + mediaPosition;
    }

    static String createPost(int itemPosition) {
        return "create-post:" + itemPosition;
    }

    static Optional<XStepAction> parse(String action) {
        if (action == null) {
            return Optional.empty();
        }
        if (action.startsWith("upload-media:")) {
            String[] parts = action.split(":");
            if (parts.length != 3) {
                return Optional.empty();
            }
            return Optional.of(new XStepAction(Kind.UPLOAD_MEDIA, Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2])));
        }
        if (action.startsWith("create-post:")) {
            String[] parts = action.split(":");
            if (parts.length != 2) {
                return Optional.empty();
            }
            return Optional.of(new XStepAction(Kind.CREATE_POST, Integer.parseInt(parts[1]), -1));
        }
        return Optional.empty();
    }
}
