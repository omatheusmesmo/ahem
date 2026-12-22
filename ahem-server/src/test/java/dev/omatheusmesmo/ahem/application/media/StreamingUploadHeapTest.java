package dev.omatheusmesmo.ahem.application.media;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.adapter.out.media.FilesystemMediaStore;
import dev.omatheusmesmo.ahem.support.MediaFixtures;

class StreamingUploadHeapTest {

    private static final long THREE_HUNDRED_MEGABYTES = 300L * 1024L * 1024L;

    @TempDir
    Path tempDir;

    @Test
    void storingAndProbingThreeHundredMegabytesSucceedsInsideSixtyFourMegabyteHeap() throws Exception {
        String javaExe = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("java.class.path");

        Process process = new ProcessBuilder(List.of(
                javaExe,
                "-Xmx64m",
                "-cp",
                classpath,
                StreamingUploadHeapTest.class.getName(),
                tempDir.toString()))
                .inheritIO()
                .start();

        int exit = process.waitFor();
        assertEquals(0, exit, "300 MB streaming store + probe failed inside 64 MB heap");
    }

    public static void main(String[] args) {
        Path root = Path.of(args[0]);
        byte[] header = MediaFixtures.mp4Header(1080, 1920, 1000, 10_000);
        FilesystemMediaStore store = new FilesystemMediaStore(root);
        StoredMedia stored = store.store(UUID.randomUUID(), new SyntheticMp4Stream(header, THREE_HUNDRED_MEGABYTES));
        if (stored.sizeBytes() != THREE_HUNDRED_MEGABYTES) {
            throw new AssertionError("Unexpected size " + stored.sizeBytes());
        }
        MediaProbeResult probed = MediaProbe.probe(stored.absolutePath());
        if (!"video/mp4".equals(probed.contentType())
                || !Integer.valueOf(1080).equals(probed.width())
                || !Integer.valueOf(1920).equals(probed.height())
                || !Long.valueOf(10_000L).equals(probed.durationMs())) {
            throw new AssertionError("Unexpected probe result " + probed);
        }
        store.delete(stored.storagePath());
    }

    private static final class SyntheticMp4Stream extends InputStream {

        private final byte[] prefix;
        private final long totalBytes;
        private long position;

        SyntheticMp4Stream(byte[] mp4Header, long totalBytes) {
            long mdatSize = totalBytes - mp4Header.length;
            ByteBuffer fullPrefix = ByteBuffer.allocate(mp4Header.length + 16);
            fullPrefix.put(mp4Header);
            fullPrefix.putInt(1);
            fullPrefix.put("mdat".getBytes(StandardCharsets.US_ASCII));
            fullPrefix.putLong(mdatSize);
            this.prefix = fullPrefix.array();
            this.totalBytes = totalBytes;
        }

        @Override
        public int read() {
            byte[] single = new byte[1];
            int n = read(single, 0, 1);
            return n < 0 ? -1 : single[0] & 0xFF;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            if (position >= totalBytes) {
                return -1;
            }
            int remaining = (int) Math.min(len, totalBytes - position);
            if (position < prefix.length) {
                int copy = (int) Math.min(remaining, prefix.length - position);
                System.arraycopy(prefix, (int) position, b, off, copy);
                position += copy;
                return copy;
            }
            for (int i = 0; i < remaining; i++) {
                b[off + i] = 0;
            }
            position += remaining;
            return remaining;
        }
    }
}
