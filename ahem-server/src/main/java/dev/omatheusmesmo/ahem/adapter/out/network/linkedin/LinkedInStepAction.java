package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.util.Optional;

final class LinkedInStepAction {

    static final String INIT = "init-doc";
    static final String UPLOAD = "upload-doc";
    static final String CREATE_POST = "create-post";

    private LinkedInStepAction() {
    }

    static Optional<String> parse(String action) {
        if (INIT.equals(action) || UPLOAD.equals(action) || CREATE_POST.equals(action)) {
            return Optional.of(action);
        }
        return Optional.empty();
    }
}
