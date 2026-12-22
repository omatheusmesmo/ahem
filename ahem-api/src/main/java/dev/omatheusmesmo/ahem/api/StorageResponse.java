package dev.omatheusmesmo.ahem.api;

/** The media volume, for the instance administrator. */
public record StorageResponse(long totalBytes, long freeBytes, long mediaBytes, long reserveBytes) {
}
