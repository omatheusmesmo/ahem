package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import jakarta.ws.rs.core.Response;

final class UiWebFlash {

    private UiWebFlash() {
    }

    static Response redirect(String path, String flash) {
        String target = path;
        if (flash != null && !flash.isBlank()) {
            target = path + (path.contains("?") ? "&" : "?") + "flash="
                    + URLEncoder.encode(flash, StandardCharsets.UTF_8);
        }
        return Response.seeOther(URI.create(UiRedirectTargets.localTarget(target))).build();
    }
}
