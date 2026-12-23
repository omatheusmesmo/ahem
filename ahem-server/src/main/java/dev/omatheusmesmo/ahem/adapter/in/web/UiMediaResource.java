package dev.omatheusmesmo.ahem.adapter.in.web;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.StreamingOutput;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.application.media.MediaContent;
import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.domain.Roles;

@RolesAllowed(Roles.READER)
@Path("/ui/media")
public class UiMediaResource {

    private static final int STREAM_CHUNK_SIZE = 8192;

    private final MediaService mediaService;

    private final CurrentActor currentActor;

    UiMediaResource(MediaService mediaService, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.mediaService = mediaService;
    }

    @GET
    @Path("/{id}/content")
    public RestResponse<StreamingOutput> content(@PathParam("id") UUID id) throws IOException {
        MediaContent resolved = mediaService.resolveContent(currentActor.userId(), id)
                .orElseThrow(() -> new NotFoundException("There is no media asset " + id));
        java.nio.file.Path file = resolved.file();
        long totalSize = Files.size(file);
        StreamingOutput output = streamRange(file, 0, totalSize);
        return RestResponse.ResponseBuilder.ok(output)
                .header(HttpHeaders.CONTENT_TYPE, resolved.asset().contentType())
                .header(HttpHeaders.CONTENT_LENGTH, totalSize)
                .build();
    }

    private static StreamingOutput streamRange(java.nio.file.Path file, long start, long length) {
        return (OutputStream output) -> {
            byte[] buffer = new byte[STREAM_CHUNK_SIZE];
            ByteBuffer byteBuffer = ByteBuffer.wrap(buffer);
            long remaining = length;
            long position = start;
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
                while (remaining > 0) {
                    byteBuffer.clear();
                    int limit = (int) Math.min(buffer.length, remaining);
                    byteBuffer.limit(limit);
                    int read = channel.read(byteBuffer, position);
                    if (read < 0) {
                        break;
                    }
                    output.write(buffer, 0, read);
                    remaining -= read;
                    position += read;
                }
            }
        };
    }
}
