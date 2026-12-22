package dev.omatheusmesmo.ahem.application.media;

/**
 * The media volume. {@code mediaBytes} counts what the database knows about, not temporary or orphaned files.
 */
public record StorageStatus(long totalBytes, long freeBytes, long mediaBytes, long reserveBytes) {
}
