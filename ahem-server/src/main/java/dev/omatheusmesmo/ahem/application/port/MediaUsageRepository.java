package dev.omatheusmesmo.ahem.application.port;

public interface MediaUsageRepository {

    /** The bytes of all stored media and variants of every user, counting a shared file once. */
    long storedBytesAcrossOwners();
}
