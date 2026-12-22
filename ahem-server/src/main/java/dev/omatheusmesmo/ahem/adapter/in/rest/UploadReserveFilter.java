package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.HttpHeaders;

import org.jboss.resteasy.reactive.server.ServerRequestFilter;
import org.jboss.resteasy.reactive.server.core.ResteasyReactiveRequestContext;
import org.jboss.resteasy.reactive.server.spi.ResteasyReactiveContainerRequestContext;

import dev.omatheusmesmo.ahem.application.media.DiskReserve;
import dev.omatheusmesmo.ahem.application.media.MediaConfig;

/**
 * Runs before the multipart body is written to the uploads directory. A declared length is checked and claimed
 * before the first byte, and a body without one is checked while it streams. The file is on disk twice until the
 * request ends (the temporary part and the stored copy), so a declared length needs room for both.
 */
@ApplicationScoped
class UploadReserveFilter {

    private static final int COPIES_DURING_UPLOAD = 2;

    private final DiskReserve reserve;
    private final MediaConfig config;

    UploadReserveFilter(DiskReserve reserve, MediaConfig config) {
        this.reserve = reserve;
        this.config = config;
    }

    @ServerRequestFilter
    @DiskGuarded
    void claimSpace(ResteasyReactiveContainerRequestContext request) {
        DiskReserve.Claim claim = reserve.claim(Path.of(config.uploadsDir()), declaredLength(request),
                COPIES_DURING_UPLOAD);
        ResteasyReactiveRequestContext context = (ResteasyReactiveRequestContext) request.getServerRequestContext();
        context.registerCompletionCallback(failure -> claim.close());
        request.setEntityStream(new ClaimingInputStream(request.getEntityStream(), claim));
    }

    private static long declaredLength(ResteasyReactiveContainerRequestContext request) {
        String header = request.getHeaderString(HttpHeaders.CONTENT_LENGTH);
        if (header == null) {
            return 0;
        }
        try {
            return Math.max(Long.parseLong(header.strip()), 0);
        } catch (NumberFormatException malformed) {
            return 0;
        }
    }

    /** Claims what it reads and counts it as written when the reader asks for more. */
    private static final class ClaimingInputStream extends FilterInputStream {

        private final DiskReserve.Claim claim;
        private int pending;

        private ClaimingInputStream(InputStream body, DiskReserve.Claim claim) {
            super(body);
            this.claim = claim;
        }

        @Override
        public int read() throws IOException {
            byte[] single = new byte[1];
            return read(single, 0, 1) < 0 ? -1 : single[0] & 0xff;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            claim.written(pending);
            pending = 0;
            int read = super.read(buffer, offset, length);
            if (read > 0) {
                claim.ensure(read);
                pending = read;
            }
            return read;
        }
    }
}
