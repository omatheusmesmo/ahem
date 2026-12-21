package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import jakarta.ws.rs.core.Response;

import org.jboss.logging.Logger;

final class UiWebFlash {

    private static final Logger LOG = Logger.getLogger(UiWebFlash.class);

    private UiWebFlash() {
    }

    static Response redirect(String path, String flash) {
        String target = path;
        if (flash != null && !flash.isBlank()) {
            target = path + (path.contains("?") ? "&" : "?") + "flash="
                    + URLEncoder.encode(flash, StandardCharsets.UTF_8);
        }
        String location = UiRedirectTargets.localTarget(target);
        if (!location.equals(target)) {
            LOG.warnf("Refused a web UI redirect built by Ahem to %s, which points outside the UI: this is a bug in the caller",
                    UiRedirectTargets.describeRefused(target));
        }
        return Response.seeOther(URI.create(location)).build();
    }
}
