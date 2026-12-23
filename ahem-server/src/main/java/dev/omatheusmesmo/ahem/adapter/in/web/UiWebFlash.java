package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;

import jakarta.ws.rs.core.Response;

import org.jboss.logging.Logger;

final class UiWebFlash {

    private static final Logger LOG = Logger.getLogger(UiWebFlash.class);

    private UiWebFlash() {
    }

    static Response redirect(String path, UiNotice notice, int... counts) {
        String target = path;
        if (notice != null) {
            StringBuilder query = new StringBuilder(path.contains("?") ? "&" : "?").append("flash=")
                    .append(notice.code());
            for (int index = 0; index < counts.length; index++) {
                query.append('&').append(index == 0 ? "n" : "m").append('=').append(counts[index]);
            }
            target = path + query;
        }
        String location = UiRedirectTargets.localTarget(target);
        if (!location.equals(target)) {
            LOG.warnf("Refused a web UI redirect built by Ahem to %s, which points outside the UI: this is a bug in the caller",
                    UiRedirectTargets.describeRefused(target));
        }
        return Response.seeOther(URI.create(location)).build();
    }
}
