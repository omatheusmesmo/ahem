package dev.omatheusmesmo.ahem.application.port;

public interface PasswordHasher {

    /**
     * @throws PasswordHashBusyException when too many hashes are already queued, before anything is computed
     */
    String hash(char[] secret);

    /**
     * @throws PasswordHashBusyException when too many checks are already queued, which is not a wrong secret
     */
    boolean verify(char[] secret, String encodedHash);

    boolean isValidPhcHash(String encodedHash);
}
