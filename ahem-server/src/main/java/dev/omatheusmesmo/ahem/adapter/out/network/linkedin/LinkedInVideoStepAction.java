package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.util.OptionalInt;

final class LinkedInVideoStepAction {

    static final String INIT = "init-video";
    static final String FINALIZE = "finalize-video";
    static final String POLL = "poll-video";
    static final String CREATE_POST = "create-post";
    static final String UPLOAD_PART_PREFIX = "upload-part:";

    private LinkedInVideoStepAction() {
    }

    static boolean isUploadPart(String action) {
        return action != null && action.startsWith(UPLOAD_PART_PREFIX);
    }

    static OptionalInt uploadPartIndex(String action) {
        if (!isUploadPart(action)) {
            return OptionalInt.empty();
        }
        try {
            return OptionalInt.of(Integer.parseInt(action.substring(UPLOAD_PART_PREFIX.length())));
        } catch (NumberFormatException failure) {
            return OptionalInt.empty();
        }
    }

    static String uploadPart(int index) {
        return UPLOAD_PART_PREFIX + index;
    }
}
