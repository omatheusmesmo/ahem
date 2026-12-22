package dev.omatheusmesmo.ahem.domain;

public enum UserStatus {
    ACTIVE,
    DISABLED,
    /** Cut off like a disabled user, while what they own is being removed. There is no way back. */
    DELETING
}
