package dev.omatheusmesmo.ahem.application.port;

public interface PasswordHasher {

    String hash(char[] secret);

    boolean verify(char[] secret, String encodedHash);

    boolean isValidPhcHash(String encodedHash);
}
