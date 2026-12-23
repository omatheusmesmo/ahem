package dev.omatheusmesmo.ahem.application.limits;

/** Counts and bytes only: nothing about the content of the user. */
public record Usage(long mediaBytes, long accounts, long publicationsToday) {
}
