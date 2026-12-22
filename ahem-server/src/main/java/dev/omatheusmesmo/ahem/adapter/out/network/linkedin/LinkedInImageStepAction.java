package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.util.OptionalInt;

final class LinkedInImageStepAction {

    static final String CREATE_POST = "create-post";

    private static final String UPLOAD_PREFIX = "upload-image:";

    private LinkedInImageStepAction() {
    }

    static String upload(int index) {
        return UPLOAD_PREFIX + index;
    }

    static OptionalInt uploadIndex(String action) {
        if (action == null || !action.startsWith(UPLOAD_PREFIX)) {
            return OptionalInt.empty();
        }
        try {
            int index = Integer.parseInt(action.substring(UPLOAD_PREFIX.length()));
            return index < 0 ? OptionalInt.empty() : OptionalInt.of(index);
        } catch (NumberFormatException failure) {
            return OptionalInt.empty();
        }
    }
}
